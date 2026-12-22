"""Main FastAPI application for DeM0nstration."""
from __future__ import annotations

import asyncio
import json
import logging
import os
import platform
import time
from contextlib import asynccontextmanager
from typing import Any

from fastapi import Depends, FastAPI, File, HTTPException, Request, Response, UploadFile, WebSocket, WebSocketDisconnect, status
from fastapi.responses import FileResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel

from .actions import run_action_command, stream_journalctl
from .apps import close_running_app, launch_app, list_installed_apps, list_running_apps, resolve_icon_png
from .auth import create_token, verify_password, verify_token
from .config import PROJECT_ROOT, load_config, save_config
from .input_ctrl import InputController
from .kde_features import (
    control_media,
    get_clipboard,
    get_device_info,
    get_media_status,
    sanitize_upload_path,
    send_desktop_ping,
    set_clipboard,
    set_volume,
)
from .screen import ScreenCapturer
from .terminal import PtySession

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [%(levelname)s] %(name)s: %(message)s",
)
logger = logging.getLogger("dem0nstration")

WEB_DIR = PROJECT_ROOT / "web"
COOKIE_NAME = "dem0_token"

config: dict[str, Any] = load_config()
screen_capturer: ScreenCapturer | None = None
input_ctrl: InputController | None = None


@asynccontextmanager
async def lifespan(app: FastAPI):
    global screen_capturer, input_ctrl
    stream_cfg = config.get("stream", {})
    input_cfg = config.get("input", {})
    screen_capturer = ScreenCapturer(stream_cfg.get("backend", "auto"))
    input_ctrl = InputController(input_cfg.get("backend", "auto"))
    logger.info(
        "DeM0nstration started | screen=%s | input=%s | display=%s/%s",
        screen_capturer.backend,
        input_ctrl.backend,
        os.environ.get("WAYLAND_DISPLAY", "-"),
        os.environ.get("DISPLAY", "-"),
    )
    yield
    if input_ctrl is not None:
        input_ctrl.close()


app = FastAPI(title="DeM0nstration", version="1.0.0", lifespan=lifespan)
app.mount("/static", StaticFiles(directory=str(WEB_DIR / "static")), name="static")


# --- Auth helpers ---

def _extract_token(request: Request) -> str | None:
    auth_header = request.headers.get("Authorization", "")
    if auth_header.startswith("Bearer "):
        return auth_header[7:].strip()
    return request.cookies.get(COOKIE_NAME)


def _extract_ws_token(ws: WebSocket) -> str | None:
    token = ws.query_params.get("token")
    if token:
        return token
    return ws.cookies.get(COOKIE_NAME)


def require_auth(request: Request) -> dict[str, Any]:
    token = _extract_token(request)
    secret = config.get("auth", {}).get("jwt_secret", "")
    payload = verify_token(token or "", secret)
    if not payload:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Требуется авторизация",
        )
    return payload


async def require_ws_auth(ws: WebSocket) -> dict[str, Any] | None:
    token = _extract_ws_token(ws)
    secret = config.get("auth", {}).get("jwt_secret", "")
    payload = verify_token(token or "", secret)
    if not payload:
        await ws.close(code=4401, reason="Unauthorized")
        return None
    return payload


# --- Pydantic models ---

class LoginRequest(BaseModel):
    password: str


class ActionRunRequest(BaseModel):
    sudo_password: str | None = None


class CustomExecRequest(BaseModel):
    command: str
    requires_sudo: bool = False
    sudo_password: str | None = None


class ActionCreateRequest(BaseModel):
    name: str
    command: str
    icon: str = "terminal"
    requires_sudo: bool = False
    confirm: bool = False


class PingRequest(BaseModel):
    message: str = "Пинг со смартфона (DeM0nstration)"


class MediaControlRequest(BaseModel):
    action: str


class VolumeRequest(BaseModel):
    level: int | None = None
    toggle_mute: bool = False


class ClipboardRequest(BaseModel):
    text: str


class AppLaunchRequest(BaseModel):
    id: str


class AppCloseRequest(BaseModel):
    address: str = ""
    pid: int = 0


# --- PWA / Static routes ---

@app.get("/")
async def index() -> FileResponse:
    return FileResponse(WEB_DIR / "index.html")


@app.get("/manifest.json")
async def manifest() -> FileResponse:
    return FileResponse(WEB_DIR / "manifest.json", media_type="application/manifest+json")


@app.get("/sw.js")
async def service_worker() -> FileResponse:
    return FileResponse(WEB_DIR / "sw.js", media_type="application/javascript")


# --- Auth & System Info API ---

@app.get("/api/auth/status")
async def auth_status(request: Request) -> dict[str, Any]:
    token = _extract_token(request)
    secret = config.get("auth", {}).get("jwt_secret", "")
    authenticated = verify_token(token or "", secret) is not None
    password_configured = bool(config.get("auth", {}).get("password_hash"))
    return {
        "authenticated": authenticated,
        "password_configured": password_configured,
        "hostname": platform.node(),
        "screen_backend": screen_capturer.backend if screen_capturer else "none",
        "input_backend": input_ctrl.backend if input_ctrl else "none",
        "session_type": os.environ.get("XDG_SESSION_TYPE", "wayland" if os.environ.get("WAYLAND_DISPLAY") else "x11"),
    }


@app.post("/api/auth/login")
async def login(body: LoginRequest, response: Response) -> dict[str, Any]:
    auth_cfg = config.get("auth", {})
    stored_hash = auth_cfg.get("password_hash", "")
    if not stored_hash:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Пароль сервера не задан. Выполните: ./dem0 password",
        )
    if not verify_password(body.password, stored_hash):
        await asyncio.sleep(0.4)  # Basic brute-force slowdown
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Неверный пароль",
        )

    ttl_hours = int(auth_cfg.get("token_ttl_hours", 168))
    token = create_token(auth_cfg["jwt_secret"], ttl_hours=ttl_hours)
    response.set_cookie(
        key=COOKIE_NAME,
        value=token,
        httponly=True,
        samesite="lax",
        max_age=ttl_hours * 3600,
    )
    return {"ok": True, "token": token}


@app.post("/api/auth/logout")
async def logout(response: Response) -> dict[str, Any]:
    response.delete_cookie(COOKIE_NAME)
    return {"ok": True}


# --- Actions API ---

@app.get("/api/actions")
async def list_actions(_: dict[str, Any] = Depends(require_auth)) -> dict[str, Any]:
    # Reload actions from config so user edits take effect without restarting
    latest = load_config()
    actions = [
        {
            "id": a["id"],
            "name": a.get("name", a["id"]),
            "icon": a.get("icon", "⚡"),
            "requires_sudo": bool(a.get("requires_sudo", False)),
            "confirm": bool(a.get("confirm", False)),
        }
        for a in latest.get("actions", [])
    ]
    return {"actions": actions}


@app.post("/api/actions/{action_id}/run")
async def execute_action(
    action_id: str,
    body: ActionRunRequest,
    _: dict[str, Any] = Depends(require_auth),
) -> dict[str, Any]:
    latest = load_config()
    action = next((a for a in latest.get("actions", []) if a.get("id") == action_id), None)
    if not action:
        raise HTTPException(status_code=404, detail="Действие не найдено")

    logger.info("Executing quick action: %s (sudo=%s)", action_id, bool(action.get("requires_sudo")))
    return await run_action_command(
        command=action["command"],
        requires_sudo=bool(action.get("requires_sudo", False)),
        sudo_password=body.sudo_password,
    )


@app.post("/api/actions/exec")
async def execute_custom_command(
    body: CustomExecRequest,
    _: dict[str, Any] = Depends(require_auth),
) -> dict[str, Any]:
    cmd = body.command.strip()
    if not cmd:
        raise HTTPException(status_code=400, detail="Команда не может быть пустой")
    return await run_action_command(
        command=cmd,
        requires_sudo=body.requires_sudo,
        sudo_password=body.sudo_password,
    )


@app.post("/api/actions")
async def create_action(
    body: ActionCreateRequest,
    _: dict[str, Any] = Depends(require_auth),
) -> dict[str, Any]:
    name = body.name.strip()
    cmd = body.command.strip()
    if not name or not cmd:
        raise HTTPException(status_code=400, detail="Укажите название и команду")

    latest = load_config()
    actions = latest.setdefault("actions", [])
    existing_ids = {a.get("id") for a in actions}
    base_id = f"custom_{int(time.time())}"
    act_id = base_id
    i = 1
    while act_id in existing_ids:
        act_id = f"{base_id}_{i}"
        i += 1

    new_act = {
        "id": act_id,
        "name": name,
        "icon": body.icon.strip() or "terminal",
        "command": cmd,
        "requires_sudo": bool(body.requires_sudo),
        "confirm": bool(body.confirm),
    }
    actions.append(new_act)
    save_config(latest)
    return {"ok": True, "action": new_act}


@app.delete("/api/actions/{action_id}")
async def delete_action(
    action_id: str,
    _: dict[str, Any] = Depends(require_auth),
) -> dict[str, Any]:
    latest = load_config()
    actions = latest.get("actions", [])
    new_actions = [a for a in actions if a.get("id") != action_id]
    if len(new_actions) == len(actions):
        raise HTTPException(status_code=404, detail="Ярлык не найден")
    latest["actions"] = new_actions
    save_config(latest)
    return {"ok": True}


# --- KDE Connect-style API: Device Info, Ping, Media, Volume, Clipboard, Files ---

@app.get("/api/device/info")
async def api_device_info(_: dict[str, Any] = Depends(require_auth)) -> dict[str, Any]:
    return await get_device_info()


@app.post("/api/device/ping")
async def api_device_ping(
    body: PingRequest,
    _: dict[str, Any] = Depends(require_auth),
) -> dict[str, Any]:
    return await send_desktop_ping(body.message)


@app.get("/api/media/status")
async def api_media_status(_: dict[str, Any] = Depends(require_auth)) -> dict[str, Any]:
    return await get_media_status()


@app.post("/api/media/control")
async def api_media_control(
    body: MediaControlRequest,
    _: dict[str, Any] = Depends(require_auth),
) -> dict[str, Any]:
    return await control_media(body.action)


@app.post("/api/media/volume")
async def api_media_volume(
    body: VolumeRequest,
    _: dict[str, Any] = Depends(require_auth),
) -> dict[str, Any]:
    return await set_volume(level=body.level, toggle_mute=body.toggle_mute)


@app.get("/api/clipboard")
async def api_get_clipboard(_: dict[str, Any] = Depends(require_auth)) -> dict[str, Any]:
    return await get_clipboard()


@app.post("/api/clipboard")
async def api_set_clipboard(
    body: ClipboardRequest,
    _: dict[str, Any] = Depends(require_auth),
) -> dict[str, Any]:
    return await set_clipboard(body.text)


@app.post("/api/files/upload")
async def api_upload_file(
    file: UploadFile = File(...),
    _: dict[str, Any] = Depends(require_auth),
) -> dict[str, Any]:
    target = sanitize_upload_path(file.filename or "upload.bin")
    size = 0
    with target.open("wb") as out:
        while chunk := await file.read(1024 * 256):
            out.write(chunk)
            size += len(chunk)
    await send_desktop_ping(f"Получен файл: {target.name} ({round(size / 1024, 1)} KB)")
    return {"ok": True, "path": str(target), "filename": target.name, "bytes": size}


# --- Desktop Applications (Installed, Running, Icons, Launch, Close) ---

@app.get("/api/apps")
async def api_list_apps(_: dict[str, Any] = Depends(require_auth)) -> dict[str, Any]:
    installed = await asyncio.to_thread(list_installed_apps)
    running = await list_running_apps(installed)
    slim_installed = [
        {
            "id": a["id"],
            "name": a["name"],
            "icon": a["icon"],
        }
        for a in installed
    ]
    return {"running": running, "installed": slim_installed}


@app.get("/api/apps/icon")
async def api_app_icon(
    name: str,
    _: dict[str, Any] = Depends(require_auth),
) -> Response:
    png = await asyncio.to_thread(resolve_icon_png, name)
    if not png:
        raise HTTPException(status_code=404, detail="Icon not found")
    return Response(content=png, media_type="image/png", headers={"Cache-Control": "public, max-age=86400"})


@app.post("/api/apps/launch")
async def api_launch_app(
    body: AppLaunchRequest,
    _: dict[str, Any] = Depends(require_auth),
) -> dict[str, Any]:
    return await launch_app(body.id)


@app.post("/api/apps/close")
async def api_close_app(
    body: AppCloseRequest,
    _: dict[str, Any] = Depends(require_auth),
) -> dict[str, Any]:
    return await close_running_app(address=body.address, pid=body.pid)


# --- WebSocket: Screen Stream (LAN / WAN adaptive) ---

@app.websocket("/ws/screen")
async def ws_screen(ws: WebSocket) -> None:
    if not await require_ws_auth(ws):
        return
    await ws.accept()

    presets = config.get("stream", {}).get("presets", {})
    mode = ws.query_params.get("mode", "lan")
    if mode not in presets:
        mode = "lan"

    ack_event = asyncio.Event()
    ack_event.set()
    paused = False
    stop_flag = False

    async def recv_control() -> None:
        nonlocal mode, paused, stop_flag
        try:
            while True:
                raw = await ws.receive_text()
                msg = json.loads(raw)
                msg_type = msg.get("type")
                if msg_type == "ack":
                    ack_event.set()
                elif msg_type == "mode" and msg.get("mode") in presets:
                    mode = msg["mode"]
                    ack_event.set()
                elif msg_type == "pause":
                    paused = bool(msg.get("paused", False))
                    if not paused:
                        ack_event.set()
        except WebSocketDisconnect:
            stop_flag = True
            ack_event.set()
        except Exception:
            stop_flag = True
            ack_event.set()

    recv_task = asyncio.create_task(recv_control())
    try:
        while not stop_flag:
            if paused:
                await asyncio.sleep(0.2)
                continue

            # Backpressure: wait for client to receive previous frame (max 2s)
            try:
                await asyncio.wait_for(ack_event.wait(), timeout=2.0)
            except asyncio.TimeoutError:
                pass
            if stop_flag:
                break
            ack_event.clear()

            preset = presets.get(mode, {"fps": 60, "scale": 0.9, "quality": 78})
            fps = int(preset.get("fps", 60))
            scale = float(preset.get("scale", 0.9))
            quality = int(preset.get("quality", 78))

            t0 = time.monotonic()
            try:
                assert screen_capturer is not None
                jpeg_bytes = await screen_capturer.capture_jpeg(scale=scale, quality=quality)
                await ws.send_bytes(jpeg_bytes)
            except WebSocketDisconnect:
                break
            except Exception as exc:
                await ws.send_text(json.dumps({"type": "error", "message": str(exc)}))
                await asyncio.sleep(1.5)
                ack_event.set()
                continue

            if fps > 0 and fps < 60:
                elapsed = time.monotonic() - t0
                sleep_for = max(0.0, (1.0 / fps) - elapsed)
                if sleep_for > 0:
                    await asyncio.sleep(sleep_for)
    finally:
        stop_flag = True
        recv_task.cancel()


# --- WebSocket: Virtual Mouse & Keyboard ---

@app.websocket("/ws/input")
async def ws_input(ws: WebSocket) -> None:
    if not await require_ws_auth(ws):
        return
    await ws.accept()
    assert input_ctrl is not None

    try:
        while True:
            raw = await ws.receive_text()
            msg = json.loads(raw)
            kind = msg.get("type")

            if kind == "move":
                await input_ctrl.move_mouse(int(msg.get("dx", 0)), int(msg.get("dy", 0)))
            elif kind == "tap_screen":
                nx = float(msg.get("x", 0.5))
                ny = float(msg.get("y", 0.5))
                btn = str(msg.get("button", "left"))
                act = str(msg.get("action", "click"))
                await input_ctrl.move_mouse_abs(nx, ny)
                if act != "move":
                    await asyncio.sleep(0.015)
                    await input_ctrl.mouse_button(btn, act)
            elif kind == "mouse":
                await input_ctrl.mouse_button(
                    str(msg.get("button", "left")),
                    str(msg.get("action", "click")),
                )
            elif kind == "scroll":
                await input_ctrl.scroll(
                    dy=int(msg.get("dy", 0)),
                    dx=int(msg.get("dx", 0)),
                )
            elif kind == "key":
                await input_ctrl.send_key(
                    str(msg.get("key", "")),
                    msg.get("modifiers", []),
                )
            elif kind == "key_action":
                await input_ctrl.key_action(
                    str(msg.get("key", "")),
                    str(msg.get("action", "tap")),
                )
            elif kind == "text":
                await input_ctrl.type_text(str(msg.get("text", "")))
    except WebSocketDisconnect:
        pass
    except Exception as exc:
        logger.debug("ws_input closed: %s", exc)


# --- WebSocket: Interactive PTY Terminal ---

@app.websocket("/ws/terminal")
async def ws_terminal(ws: WebSocket) -> None:
    if not await require_ws_auth(ws):
        return
    await ws.accept()

    cols = int(ws.query_params.get("cols", "80"))
    rows = int(ws.query_params.get("rows", "24"))
    loop = asyncio.get_running_loop()
    out_queue: asyncio.Queue[bytes] = asyncio.Queue()

    pty_session = PtySession(cols=cols, rows=rows)
    pty_session.start()
    pty_session.add_reader(loop, out_queue.put_nowait)

    async def pump_pty_to_ws() -> None:
        try:
            while True:
                chunk = await out_queue.get()
                if not chunk:
                    await ws.close(code=1000)
                    break
                await ws.send_text(chunk.decode("utf-8", errors="replace"))
        except Exception:
            pass

    pump_task = asyncio.create_task(pump_pty_to_ws())
    try:
        while True:
            raw = await ws.receive_text()
            msg = json.loads(raw)
            kind = msg.get("type")
            if kind == "input":
                pty_session.write(str(msg.get("data", "")).encode("utf-8"))
            elif kind == "resize":
                pty_session.resize(int(msg.get("cols", 80)), int(msg.get("rows", 24)))
    except WebSocketDisconnect:
        pass
    finally:
        pump_task.cancel()
        pty_session.close(loop)


# --- WebSocket: Real-time journalctl logs ---

@app.websocket("/ws/logs")
async def ws_logs(ws: WebSocket) -> None:
    if not await require_ws_auth(ws):
        return
    await ws.accept()

    scope = ws.query_params.get("scope", "system")
    unit = ws.query_params.get("unit", "")
    priority = ws.query_params.get("priority", "")
    kernel_only = ws.query_params.get("kernel", "") in ("1", "true")

    try:
        async for line in stream_journalctl(
            scope=scope, unit=unit, priority=priority, kernel_only=kernel_only
        ):
            await ws.send_text(line)
    except WebSocketDisconnect:
        pass
    except Exception as exc:
        try:
            await ws.send_text(f"[DeM0nstration] Ошибка чтения journalctl: {exc}")
        except Exception:
            pass
