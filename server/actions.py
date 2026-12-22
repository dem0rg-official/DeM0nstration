"""Quick action executor (with secure sudo -S stdin piping) and journalctl streamer."""
from __future__ import annotations

import asyncio
import re
from typing import Any, AsyncIterator

UNIT_PATTERN = re.compile(r"^[a-zA-Z0-9@_.:-]{1,128}$")
VALID_PRIORITIES = {"0", "1", "2", "3", "4", "5", "6", "7"}


async def run_action_command(
    command: str,
    requires_sudo: bool = False,
    sudo_password: str | None = None,
    timeout: int = 30,
) -> dict[str, Any]:
    """Run a configured quick action safely without ever logging the sudo password."""
    if requires_sudo:
        # First check if passwordless sudo (sudoers NOPASSWD) works when no password supplied
        if sudo_password is None:
            proc = await asyncio.create_subprocess_exec(
                "sudo",
                "-n",
                "bash",
                "-lc",
                command,
                stdout=asyncio.subprocess.PIPE,
                stderr=asyncio.subprocess.PIPE,
            )
            try:
                stdout, stderr = await asyncio.wait_for(proc.communicate(), timeout=timeout)
            except asyncio.TimeoutError:
                proc.kill()
                return {"ok": False, "returncode": -1, "output": "Превышен таймаут выполнения."}

            if proc.returncode == 0:
                return {
                    "ok": True,
                    "returncode": 0,
                    "output": (stdout + stderr).decode("utf-8", errors="replace").strip(),
                }
            return {
                "ok": False,
                "needs_sudo_password": True,
                "returncode": proc.returncode,
                "output": "Требуется пароль sudo.",
            }

        # Execute with sudo -S -k reading password strictly from stdin pipe
        proc = await asyncio.create_subprocess_exec(
            "sudo",
            "-S",
            "-k",
            "-p",
            "",
            "bash",
            "-lc",
            command,
            stdin=asyncio.subprocess.PIPE,
            stdout=asyncio.subprocess.PIPE,
            stderr=asyncio.subprocess.PIPE,
        )
        pwd_bytes = (sudo_password + "\n").encode("utf-8")
        try:
            stdout, stderr = await asyncio.wait_for(
                proc.communicate(input=pwd_bytes), timeout=timeout
            )
        except asyncio.TimeoutError:
            proc.kill()
            return {"ok": False, "returncode": -1, "output": "Превышен таймаут выполнения."}
        finally:
            # Wipe reference
            pwd_bytes = b""

        err_text = stderr.decode("utf-8", errors="replace").strip()
        out_text = stdout.decode("utf-8", errors="replace").strip()
        combined = "\n".join(p for p in (out_text, err_text) if p)
        return {
            "ok": proc.returncode == 0,
            "returncode": proc.returncode,
            "output": combined or ("Выполнено успешно" if proc.returncode == 0 else "Ошибка sudo"),
        }

    proc = await asyncio.create_subprocess_exec(
        "bash",
        "-lc",
        command,
        stdout=asyncio.subprocess.PIPE,
        stderr=asyncio.subprocess.PIPE,
    )
    try:
        stdout, stderr = await asyncio.wait_for(proc.communicate(), timeout=timeout)
    except asyncio.TimeoutError:
        proc.kill()
        return {"ok": False, "returncode": -1, "output": "Превышен таймаут выполнения."}

    combined = (stdout + stderr).decode("utf-8", errors="replace").strip()
    return {
        "ok": proc.returncode == 0,
        "returncode": proc.returncode,
        "output": combined or ("Выполнено успешно" if proc.returncode == 0 else "Ошибка выполнения"),
    }


async def stream_journalctl(
    scope: str = "system",
    unit: str = "",
    priority: str = "",
    lines: int = 80,
    kernel_only: bool = False,
) -> AsyncIterator[str]:
    cmd = ["journalctl", "-f", "-n", str(max(10, min(500, lines))), "--no-pager", "-o", "short-iso"]
    if kernel_only:
        cmd.append("-k")
    elif scope == "user":
        cmd.append("--user")
    if unit and UNIT_PATTERN.match(unit):
        cmd.extend(["-u", unit])
    if priority and priority in VALID_PRIORITIES:
        cmd.extend(["-p", priority])

    proc = await asyncio.create_subprocess_exec(
        *cmd,
        stdout=asyncio.subprocess.PIPE,
        stderr=asyncio.subprocess.STDOUT,
    )
    try:
        assert proc.stdout is not None
        while True:
            line = await proc.stdout.readline()
            if not line:
                break
            text = line.decode("utf-8", errors="replace").rstrip("\n")
            # Filter out our own server's HTTP/Python noise unless explicitly inspecting dem0nstration
            if unit != "dem0nstration.service" and (
                "GET /api/device/info" in text
                or "GET /api/media/status" in text
                or "dem0nstration.service" in text
            ):
                continue
            yield text
    finally:
        if proc.returncode is None:
            proc.terminate()
            try:
                await asyncio.wait_for(proc.wait(), timeout=2.0)
            except asyncio.TimeoutError:
                proc.kill()
