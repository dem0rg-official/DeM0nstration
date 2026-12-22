"""Screen capture backends for Wayland (grim/spectacle) and X11 (maim/ffmpeg)."""
from __future__ import annotations

import asyncio
import io
import os
import shutil
import tempfile
from pathlib import Path
from typing import Literal

from PIL import Image

BackendName = Literal["grim", "spectacle", "maim", "ffmpeg_x11", "none"]


def detect_screen_backend(preferred: str = "auto") -> BackendName:
    is_wayland = bool(os.environ.get("WAYLAND_DISPLAY")) or (
        os.environ.get("XDG_SESSION_TYPE", "").lower() == "wayland"
    )
    is_x11 = bool(os.environ.get("DISPLAY"))

    if preferred != "auto":
        if preferred in ("grim", "spectacle", "maim", "ffmpeg_x11"):
            cmd = "ffmpeg" if preferred == "ffmpeg_x11" else preferred
            if shutil.which(cmd):
                return preferred  # type: ignore[return-value]

    if is_wayland:
        if shutil.which("grim"):
            return "grim"
        if shutil.which("spectacle"):
            return "spectacle"

    if is_x11:
        if shutil.which("maim"):
            return "maim"
        if shutil.which("ffmpeg"):
            return "ffmpeg_x11"

    # Last-resort checks even if env vars weren't set yet
    for candidate, binary in (
        ("grim", "grim"),
        ("maim", "maim"),
        ("ffmpeg_x11", "ffmpeg"),
        ("spectacle", "spectacle"),
    ):
        if shutil.which(binary):
            return candidate  # type: ignore[return-value]

    return "none"


class ScreenCapturer:
    def __init__(self, preferred_backend: str = "auto") -> None:
        self.backend: BackendName = detect_screen_backend(preferred_backend)

    async def capture_jpeg(self, scale: float = 1.0, quality: int = 80) -> bytes:
        scale = max(0.2, min(1.0, float(scale)))
        quality = max(15, min(95, int(quality)))

        if self.backend == "grim":
            return await self._capture_grim(scale, quality)
        if self.backend == "spectacle":
            return await self._capture_spectacle(scale, quality)
        if self.backend == "maim":
            return await self._capture_maim(scale, quality)
        if self.backend == "ffmpeg_x11":
            return await self._capture_ffmpeg_x11(scale, quality)

        raise RuntimeError(
            "Не найден инструмент захвата экрана. Установите grim (Wayland) или maim/ffmpeg (X11)."
        )

    async def _capture_grim(self, scale: float, quality: int) -> bytes:
        proc = await asyncio.create_subprocess_exec(
            "grim",
            "-c",
            "-t",
            "jpeg",
            "-q",
            str(quality),
            "-s",
            f"{scale:.2f}",
            "-",
            stdout=asyncio.subprocess.PIPE,
            stderr=asyncio.subprocess.PIPE,
        )
        stdout, stderr = await proc.communicate()
        if proc.returncode != 0 or not stdout:
            err = stderr.decode("utf-8", errors="replace").strip()
            raise RuntimeError(f"grim failed: {err or proc.returncode}")
        return stdout

    async def _capture_spectacle(self, scale: float, quality: int) -> bytes:
        with tempfile.NamedTemporaryFile(suffix=".png", delete=False) as tmp:
            tmp_path = Path(tmp.name)
        try:
            proc = await asyncio.create_subprocess_exec(
                "spectacle",
                "-b",
                "-n",
                "-f",
                "-o",
                str(tmp_path),
                stdout=asyncio.subprocess.DEVNULL,
                stderr=asyncio.subprocess.PIPE,
            )
            _, stderr = await proc.communicate()
            if proc.returncode != 0 or not tmp_path.exists():
                err = stderr.decode("utf-8", errors="replace").strip()
                raise RuntimeError(f"spectacle failed: {err or proc.returncode}")
            raw = tmp_path.read_bytes()
        finally:
            tmp_path.unlink(missing_ok=True)
        return await asyncio.to_thread(self._reencode_jpeg, raw, scale, quality)

    async def _capture_maim(self, scale: float, quality: int) -> bytes:
        proc = await asyncio.create_subprocess_exec(
            "maim",
            "-f",
            "png",
            "/dev/stdout",
            stdout=asyncio.subprocess.PIPE,
            stderr=asyncio.subprocess.PIPE,
        )
        stdout, stderr = await proc.communicate()
        if proc.returncode != 0 or not stdout:
            err = stderr.decode("utf-8", errors="replace").strip()
            raise RuntimeError(f"maim failed: {err or proc.returncode}")
        return await asyncio.to_thread(self._reencode_jpeg, stdout, scale, quality)

    async def _capture_ffmpeg_x11(self, scale: float, quality: int) -> bytes:
        display = os.environ.get("DISPLAY", ":0")
        # Map JPEG quality 15..95 -> ffmpeg q:v 22..2
        qv = max(2, min(25, int(28 - (quality / 100.0) * 26)))
        vf = f"scale=trunc(iw*{scale:.2f}/2)*2:trunc(ih*{scale:.2f}/2)*2"
        proc = await asyncio.create_subprocess_exec(
            "ffmpeg",
            "-loglevel",
            "error",
            "-f",
            "x11grab",
            "-draw_mouse",
            "1",
            "-i",
            display,
            "-frames:v",
            "1",
            "-vf",
            vf,
            "-f",
            "image2pipe",
            "-vcodec",
            "mjpeg",
            "-q:v",
            str(qv),
            "pipe:1",
            stdout=asyncio.subprocess.PIPE,
            stderr=asyncio.subprocess.PIPE,
        )
        stdout, stderr = await proc.communicate()
        if proc.returncode != 0 or not stdout:
            err = stderr.decode("utf-8", errors="replace").strip()
            raise RuntimeError(f"ffmpeg x11grab failed: {err or proc.returncode}")
        return stdout

    @staticmethod
    def _reencode_jpeg(raw_image: bytes, scale: float, quality: int) -> bytes:
        with Image.open(io.BytesIO(raw_image)) as img:
            rgb = img.convert("RGB")
            if scale < 0.99:
                new_w = max(1, int(rgb.width * scale))
                new_h = max(1, int(rgb.height * scale))
                rgb = rgb.resize((new_w, new_h), Image.Resampling.BILINEAR)
            buf = io.BytesIO()
            rgb.save(buf, format="JPEG", quality=quality, optimize=False)
            return buf.getvalue()
