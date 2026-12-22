"""KDE Connect-inspired backend features for Arch Linux:
- Device status (CPU, RAM, battery, uptime) & Desktop Ping (notify-send)
- Multimedia control (playerctl / MPRIS2) & System Volume (wpctl / pactl)
- Bidirectional Clipboard Sync (wl-copy/wl-paste on Wayland, xclip on X11)
- File upload to ~/Downloads/DeM0nstration
"""
from __future__ import annotations

import asyncio
import os
import platform
import re
import shutil
from pathlib import Path
from typing import Any

SAFE_FILENAME_RE = re.compile(r"[^a-zA-Z0-9а-яА-ЯёЁ._ -]+")
_prev_cpu_sample: tuple[int, int] | None = None


def _read_cpu_percent() -> int:
    global _prev_cpu_sample
    try:
        parts = Path("/proc/stat").read_text().splitlines()[0].split()[1:8]
        vals = [int(x) for x in parts]
        total = sum(vals)
        idle = vals[3] + vals[4]
    except Exception:
        return 0
    if _prev_cpu_sample is None:
        _prev_cpu_sample = (total, idle)
        return 0
    prev_total, prev_idle = _prev_cpu_sample
    _prev_cpu_sample = (total, idle)
    dt = total - prev_total
    did = idle - prev_idle
    if dt <= 0:
        return 0
    return max(0, min(100, int(round(100.0 * (dt - did) / dt))))


def _read_hw_metrics() -> dict[str, Any]:
    cpu_temp: int | None = None
    gpu_temp: int | None = None
    gpu_percent: int | None = None

    hwmon_root = Path("/sys/class/hwmon")
    if hwmon_root.exists():
        for h in sorted(hwmon_root.glob("hwmon*")):
            name_f = h / "name"
            temp_f = h / "temp1_input"
            if not (name_f.exists() and temp_f.exists()):
                continue
            try:
                name = name_f.read_text().strip()
                deg = int(temp_f.read_text().strip()) // 1000
                if name in ("coretemp", "k10temp", "zenpower", "cpu_thermal", "acpitz") and cpu_temp is None:
                    cpu_temp = deg
                elif name in ("amdgpu", "nouveau", "radeon") and gpu_temp is None:
                    gpu_temp = deg
            except Exception:
                pass

    drm_root = Path("/sys/class/drm")
    if drm_root.exists():
        for busy in sorted(drm_root.glob("card*/device/gpu_busy_percent")):
            try:
                gpu_percent = int(busy.read_text().strip())
                break
            except Exception:
                pass

    return {
        "cpu_temp_c": cpu_temp,
        "gpu_temp_c": gpu_temp,
        "gpu_percent": gpu_percent,
    }


async def _run_capture(*cmd: str, stdin_bytes: bytes | None = None, timeout: float = 5.0) -> tuple[int, str, str]:
    proc = await asyncio.create_subprocess_exec(
        *cmd,
        stdin=asyncio.subprocess.PIPE if stdin_bytes is not None else asyncio.subprocess.DEVNULL,
        stdout=asyncio.subprocess.PIPE,
        stderr=asyncio.subprocess.PIPE,
    )
    try:
        stdout, stderr = await asyncio.wait_for(proc.communicate(input=stdin_bytes), timeout=timeout)
    except asyncio.TimeoutError:
        proc.kill()
        return -1, "", "timeout"
    return (
        proc.returncode or 0,
        stdout.decode("utf-8", errors="replace").strip(),
        stderr.decode("utf-8", errors="replace").strip(),
    )


async def get_device_info() -> dict[str, Any]:
    # RAM from /proc/meminfo
    mem_total_kb = 0
    mem_avail_kb = 0
    try:
        for line in Path("/proc/meminfo").read_text().splitlines():
            if line.startswith("MemTotal:"):
                mem_total_kb = int(line.split()[1])
            elif line.startswith("MemAvailable:"):
                mem_avail_kb = int(line.split()[1])
    except OSError:
        pass

    ram_used_gb = round((mem_total_kb - mem_avail_kb) / (1024 * 1024), 1) if mem_total_kb else 0.0
    ram_total_gb = round(mem_total_kb / (1024 * 1024), 1) if mem_total_kb else 0.0

    # Uptime
    uptime_s = 0
    try:
        uptime_s = int(float(Path("/proc/uptime").read_text().split()[0]))
    except OSError:
        pass

    # Battery (if laptop)
    battery_pct: int | None = None
    battery_status: str | None = None
    ps_dir = Path("/sys/class/power_supply")
    if ps_dir.exists():
        for bat in sorted(ps_dir.glob("BAT*")):
            cap_file = bat / "capacity"
            stat_file = bat / "status"
            if cap_file.exists():
                try:
                    battery_pct = int(cap_file.read_text().strip())
                    battery_status = stat_file.read_text().strip() if stat_file.exists() else None
                    break
                except ValueError:
                    pass

    load1 = os.getloadavg()[0] if hasattr(os, "getloadavg") else 0.0
    cpu_percent = _read_cpu_percent()
    hw = _read_hw_metrics()
    ram_percent = int(round(((mem_total_kb - mem_avail_kb) / mem_total_kb) * 100)) if mem_total_kb else 0
    return {
        "hostname": platform.node(),
        "kernel": platform.release(),
        "session_type": os.environ.get("XDG_SESSION_TYPE", "wayland" if os.environ.get("WAYLAND_DISPLAY") else "x11"),
        "cpu_percent": cpu_percent,
        "gpu_percent": hw["gpu_percent"],
        "cpu_temp_c": hw["cpu_temp_c"],
        "gpu_temp_c": hw["gpu_temp_c"],
        "ram_used_gb": ram_used_gb,
        "ram_total_gb": ram_total_gb,
        "ram_percent": ram_percent,
        "load_1m": round(load1, 2),
        "uptime_seconds": uptime_s,
        "battery_percent": battery_pct,
        "battery_status": battery_status,
    }


async def send_desktop_ping(message: str = "Пинг со смартфона (DeM0nstration)") -> dict[str, Any]:
    if shutil.which("notify-send"):
        rc, _, err = await _run_capture(
            "notify-send",
            "-a",
            "DeM0nstration",
            "-u",
            "normal",
            "DeM0nstration — Пинг",
            message,
        )
        return {"ok": rc == 0, "detail": err or "Уведомление отправлено на ПК"}
    return {"ok": False, "detail": "notify-send не установлен (установите libnotify)"}


async def get_media_status() -> dict[str, Any]:
    title = ""
    artist = ""
    player = ""
    playback_status = "Stopped"

    if shutil.which("playerctl"):
        rc, out, _ = await _run_capture(
            "playerctl",
            "metadata",
            "--format",
            "{{playerName}}\t{{status}}\t{{artist}}\t{{title}}",
        )
        if rc == 0 and out:
            parts = out.split("\t")
            if len(parts) >= 4:
                player, playback_status, artist, title = parts[0], parts[1], parts[2], parts[3]

    volume = 50
    muted = False
    if shutil.which("wpctl"):
        rc, out, _ = await _run_capture("wpctl", "get-volume", "@DEFAULT_AUDIO_SINK@")
        if rc == 0 and out:
            # Example: "Volume: 0.65" or "Volume: 0.65 [MUTED]"
            m = re.search(r"Volume:\s*([0-9.]+)", out)
            if m:
                volume = max(0, min(150, int(round(float(m.group(1)) * 100))))
            muted = "[MUTED]" in out
    elif shutil.which("pactl"):
        rc, out, _ = await _run_capture("pactl", "get-sink-volume", "@DEFAULT_SINK@")
        if rc == 0:
            m = re.search(r"(\d+)%", out)
            if m:
                volume = int(m.group(1))
        rc2, out2, _ = await _run_capture("pactl", "get-sink-mute", "@DEFAULT_SINK@")
        if rc2 == 0:
            muted = "yes" in out2.lower()

    return {
        "player": player,
        "status": playback_status,
        "artist": artist,
        "title": title or "Ничего не воспроизводится",
        "volume": volume,
        "muted": muted,
    }


async def control_media(action: str) -> dict[str, Any]:
    allowed = {"play-pause", "next", "previous", "stop", "play", "pause"}
    if action not in allowed:
        return {"ok": False, "detail": "Недопустимая команда медиа"}
    if not shutil.which("playerctl"):
        return {"ok": False, "detail": "playerctl не установлен"}
    rc, _, err = await _run_capture("playerctl", action)
    return {"ok": rc == 0, "detail": err or "OK"}


async def set_volume(level: int | None = None, toggle_mute: bool = False) -> dict[str, Any]:
    if shutil.which("wpctl"):
        if toggle_mute:
            await _run_capture("wpctl", "set-mute", "@DEFAULT_AUDIO_SINK@", "toggle")
        if level is not None:
            clamped = max(0, min(100, int(level)))
            await _run_capture("wpctl", "set-volume", "@DEFAULT_AUDIO_SINK@", f"{clamped}%")
        return await get_media_status()

    if shutil.which("pactl"):
        if toggle_mute:
            await _run_capture("pactl", "set-sink-mute", "@DEFAULT_SINK@", "toggle")
        if level is not None:
            clamped = max(0, min(100, int(level)))
            await _run_capture("pactl", "set-sink-volume", "@DEFAULT_SINK@", f"{clamped}%")
        return await get_media_status()

    return {"ok": False, "detail": "wpctl / pactl не найдены"}


async def get_clipboard() -> dict[str, Any]:
    if os.environ.get("WAYLAND_DISPLAY") and shutil.which("wl-paste"):
        rc, out, _ = await _run_capture("wl-paste", "--no-newline")
        return {"ok": rc == 0, "text": out if rc == 0 else ""}
    if shutil.which("xclip"):
        rc, out, _ = await _run_capture("xclip", "-selection", "clipboard", "-o")
        return {"ok": rc == 0, "text": out if rc == 0 else ""}
    return {"ok": False, "text": "", "detail": "Установите wl-clipboard (Wayland) или xclip (X11)"}


async def set_clipboard(text: str) -> dict[str, Any]:
    data = text.encode("utf-8")
    if os.environ.get("WAYLAND_DISPLAY") and shutil.which("wl-copy"):
        proc = await asyncio.create_subprocess_exec(
            "wl-copy",
            stdin=asyncio.subprocess.PIPE,
            stdout=asyncio.subprocess.DEVNULL,
            stderr=asyncio.subprocess.DEVNULL,
        )
        assert proc.stdin is not None
        proc.stdin.write(data)
        await proc.stdin.drain()
        proc.stdin.close()
        return {"ok": True}
    if shutil.which("xclip"):
        rc, _, err = await _run_capture("xclip", "-selection", "clipboard", stdin_bytes=data)
        return {"ok": rc == 0, "detail": err}
    return {"ok": False, "detail": "Установите wl-clipboard (Wayland) или xclip (X11)"}


def sanitize_upload_path(filename: str) -> Path:
    base = Path(filename).name or "upload.bin"
    clean = SAFE_FILENAME_RE.sub("_", base).strip(" .") or "upload.bin"
    dest_dir = Path.home() / "Downloads" / "DeM0nstration"
    dest_dir.mkdir(parents=True, exist_ok=True)
    target = dest_dir / clean
    if target.exists():
        stem, suffix = target.stem, target.suffix
        i = 1
        while (dest_dir / f"{stem}_{i}{suffix}").exists():
            i += 1
        target = dest_dir / f"{stem}_{i}{suffix}"
    return target
