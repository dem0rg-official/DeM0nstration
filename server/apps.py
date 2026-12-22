"""Desktop application discovery, icon lookup, running window list, launch & close for Arch Linux."""
from __future__ import annotations

import asyncio
import configparser
import io
import json
import os
import re
import shlex
import shutil
import signal
from functools import lru_cache
from pathlib import Path
from typing import Any

from PIL import Image

DESKTOP_DIRS = [
    Path.home() / ".local/share/applications",
    Path("/usr/local/share/applications"),
    Path("/usr/share/applications"),
]

ICON_SEARCH_ROOTS = [
    Path.home() / ".local/share/icons",
    Path("/usr/share/icons/hicolor"),
    Path("/usr/share/icons/Papirus"),
    Path("/usr/share/icons/Adwaita"),
    Path("/usr/share/icons"),
    Path("/usr/share/pixmaps"),
]

FIELD_CODE_RE = re.compile(r"%[fFuUdDnNickvm]")


def _parse_desktop_file(path: Path) -> dict[str, Any] | None:
    cp = configparser.ConfigParser(interpolation=None)
    cp.optionxform = str  # type: ignore[assignment]
    try:
        with path.open("r", encoding="utf-8", errors="ignore") as f:
            cp.read_file(f)
    except Exception:
        return None

    if not cp.has_section("Desktop Entry"):
        return None
    sec = cp["Desktop Entry"]
    if sec.get("Type", "").strip() != "Application":
        return None
    if sec.get("NoDisplay", "").strip().lower() == "true":
        return None
    if sec.get("Hidden", "").strip().lower() == "true":
        return None
    if sec.get("Terminal", "").strip().lower() == "true":
        # Still allow terminal apps if they have a valid name & exec
        pass

    name = sec.get("Name[ru]") or sec.get("Name") or ""
    exec_cmd = sec.get("Exec", "").strip()
    if not name or not exec_cmd:
        return None

    icon = sec.get("Icon", "").strip()
    wm_class = sec.get("StartupWMClass", "").strip().lower()
    return {
        "id": path.stem,
        "desktop_file": str(path),
        "name": name.strip(),
        "exec": exec_cmd,
        "icon": icon,
        "wm_class": wm_class,
    }


def list_installed_apps() -> list[dict[str, Any]]:
    seen_ids: set[str] = set()
    apps: list[dict[str, Any]] = []
    for d in DESKTOP_DIRS:
        if not d.exists():
            continue
        for entry in sorted(d.glob("*.desktop")):
            if entry.stem in seen_ids:
                continue
            parsed = _parse_desktop_file(entry)
            if parsed:
                seen_ids.add(entry.stem)
                apps.append(parsed)
    apps.sort(key=lambda a: a["name"].lower())
    return apps


@lru_cache(maxsize=256)
def resolve_icon_png(icon_name: str) -> bytes | None:
    if not icon_name:
        return None

    candidate: Path | None = None
    p = Path(icon_name)
    if p.is_absolute() and p.is_file():
        candidate = p
    else:
        # Prefer 64x64 / 48x48 / 128x128 PNGs for speed and sharpness
        preferred_sizes = ("64x64", "48x48", "128x128", "96x96", "256x256", "32x32")
        for root in ICON_SEARCH_ROOTS:
            if not root.exists():
                continue
            # Direct match in pixmaps
            for ext in (".png", ".webp", ".jpg", ".xpm"):
                direct = root / f"{icon_name}{ext}"
                if direct.is_file():
                    candidate = direct
                    break
            if candidate:
                break
            # Sized hicolor/theme dirs
            for sz in preferred_sizes:
                for cat in ("apps", "categories", "places", "devices"):
                    f = root / sz / cat / f"{icon_name}.png"
                    if f.is_file():
                        candidate = f
                        break
                if candidate:
                    break
            if candidate:
                break

    if candidate is None:
        return None

    try:
        with Image.open(candidate) as img:
            rgba = img.convert("RGBA")
            rgba.thumbnail((64, 64), Image.Resampling.LANCZOS)
            buf = io.BytesIO()
            rgba.save(buf, format="PNG", optimize=True)
            return buf.getvalue()
    except Exception:
        return None


async def list_running_apps(installed: list[dict[str, Any]]) -> list[dict[str, Any]]:
    by_class: dict[str, dict[str, Any]] = {}
    by_id: dict[str, dict[str, Any]] = {}
    for app in installed:
        by_id[app["id"].lower()] = app
        if app.get("wm_class"):
            by_class[app["wm_class"]] = app

    running: list[dict[str, Any]] = []
    if shutil.which("hyprctl"):
        proc = await asyncio.create_subprocess_exec(
            "hyprctl", "clients", "-j",
            stdout=asyncio.subprocess.PIPE,
            stderr=asyncio.subprocess.DEVNULL,
        )
        stdout, _ = await proc.communicate()
        if proc.returncode == 0 and stdout:
            try:
                clients = json.loads(stdout.decode("utf-8", errors="replace"))
                for c in clients:
                    cls = str(c.get("class") or c.get("initialClass") or "").strip()
                    title = str(c.get("title") or cls or "Window").strip()
                    addr = str(c.get("address") or "")
                    pid = int(c.get("pid") or 0)
                    if not addr and pid <= 0:
                        continue
                    key = cls.lower()
                    matched = by_class.get(key) or by_id.get(key)
                    if not matched and key:
                        matched = next((a for a in installed if key in a["id"].lower()), None)
                    running.append({
                        "address": addr,
                        "pid": pid,
                        "app_class": cls,
                        "name": matched["name"] if matched else (cls or title),
                        "title": title,
                        "icon": matched["icon"] if matched else key,
                        "workspace": str(c.get("workspace", {}).get("name", "")),
                    })
                return running
            except Exception:
                pass

    # Fallback for X11 via wmctrl
    if shutil.which("wmctrl"):
        proc = await asyncio.create_subprocess_exec(
            "wmctrl", "-lp",
            stdout=asyncio.subprocess.PIPE,
            stderr=asyncio.subprocess.DEVNULL,
        )
        stdout, _ = await proc.communicate()
        if proc.returncode == 0 and stdout:
            for line in stdout.decode("utf-8", errors="replace").splitlines():
                parts = line.split(None, 4)
                if len(parts) >= 5:
                    win_id, ws, pid_s, _, title = parts
                    running.append({
                        "address": win_id,
                        "pid": int(pid_s) if pid_s.isdigit() else 0,
                        "app_class": "",
                        "name": title,
                        "title": title,
                        "icon": "",
                        "workspace": ws,
                    })
    return running


async def launch_app(app_id: str) -> dict[str, Any]:
    installed = list_installed_apps()
    target = next((a for a in installed if a["id"] == app_id), None)
    if not target:
        return {"ok": False, "detail": "Приложение не найдено"}

    if shutil.which("gtk-launch"):
        await asyncio.create_subprocess_exec(
            "gtk-launch",
            target["id"],
            stdout=asyncio.subprocess.DEVNULL,
            stderr=asyncio.subprocess.DEVNULL,
            start_new_session=True,
        )
        # Don't block waiting for GUI app to exit
        await asyncio.sleep(0.05)
        return {"ok": True, "detail": f"Запущено: {target['name']}"}

    cleaned = FIELD_CODE_RE.sub("", target["exec"]).strip()
    try:
        args = shlex.split(cleaned)
    except ValueError:
        return {"ok": False, "detail": "Не удалось разобрать команду запуска"}
    if not args:
        return {"ok": False, "detail": "Пустая команда запуска"}

    await asyncio.create_subprocess_exec(
        *args,
        stdout=asyncio.subprocess.DEVNULL,
        stderr=asyncio.subprocess.DEVNULL,
        start_new_session=True,
    )
    return {"ok": True, "detail": f"Запущено: {target['name']}"}


async def close_running_app(address: str = "", pid: int = 0) -> dict[str, Any]:
    if address and shutil.which("hyprctl"):
        proc = await asyncio.create_subprocess_exec(
            "hyprctl", "dispatch", "closewindow", f"address:{address}",
            stdout=asyncio.subprocess.DEVNULL,
            stderr=asyncio.subprocess.PIPE,
        )
        _, stderr = await proc.communicate()
        if proc.returncode == 0:
            return {"ok": True, "detail": "Окно закрыто"}
        err = stderr.decode("utf-8", errors="replace").strip()
        if err:
            return {"ok": False, "detail": err}

    if address and shutil.which("wmctrl"):
        proc = await asyncio.create_subprocess_exec(
            "wmctrl", "-ic", address,
            stdout=asyncio.subprocess.DEVNULL,
            stderr=asyncio.subprocess.DEVNULL,
        )
        await proc.wait()
        if proc.returncode == 0:
            return {"ok": True, "detail": "Окно закрыто"}

    if pid > 1:
        try:
            os.kill(pid, signal.SIGTERM)
            return {"ok": True, "detail": f"Отправлен SIGTERM процессу {pid}"}
        except ProcessLookupError:
            return {"ok": True, "detail": "Процесс уже завершён"}
        except PermissionError:
            return {"ok": False, "detail": "Нет прав для завершения процесса"}

    return {"ok": False, "detail": "Не удалось определить окно или PID"}
