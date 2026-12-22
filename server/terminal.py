"""Interactive PTY terminal session inheriting the user's shell and environment."""
from __future__ import annotations

import asyncio
import fcntl
import os
import pty
import pwd
import signal
import struct
import subprocess
import termios
from typing import Callable


class PtySession:
    def __init__(self, cols: int = 80, rows: int = 24) -> None:
        self.master_fd: int | None = None
        self.proc: subprocess.Popen[bytes] | None = None
        self._cols = cols
        self._rows = rows

    def start(self) -> None:
        master_fd, slave_fd = pty.openpty()
        self.master_fd = master_fd
        self._set_winsize(slave_fd, self._rows, self._cols)

        env = os.environ.copy()
        pw = pwd.getpwuid(os.getuid())
        shell = env.get("SHELL") or pw.pw_shell or "/bin/bash"
        home = env.get("HOME") or pw.pw_dir or "/"

        env["TERM"] = "xterm-256color"
        env["COLORTERM"] = "truecolor"
        env["SHELL"] = shell
        env["HOME"] = home

        def _preexec() -> None:
            os.setsid()
            fcntl.ioctl(slave_fd, termios.TIOCSCTTY, 0)

        self.proc = subprocess.Popen(
            [shell, "-l"],
            stdin=slave_fd,
            stdout=slave_fd,
            stderr=slave_fd,
            cwd=home,
            env=env,
            preexec_fn=_preexec,
            close_fds=True,
        )
        os.close(slave_fd)
        os.set_blocking(master_fd, False)

    @staticmethod
    def _set_winsize(fd: int, rows: int, cols: int) -> None:
        winsize = struct.pack("HHHH", max(1, rows), max(1, cols), 0, 0)
        fcntl.ioctl(fd, termios.TIOCSWINSZ, winsize)

    def resize(self, cols: int, rows: int) -> None:
        self._cols = cols
        self._rows = rows
        if self.master_fd is not None:
            try:
                self._set_winsize(self.master_fd, rows, cols)
            except OSError:
                pass

    def write(self, data: bytes) -> None:
        if self.master_fd is not None:
            try:
                os.write(self.master_fd, data)
            except OSError:
                pass

    def add_reader(self, loop: asyncio.AbstractEventLoop, callback: Callable[[bytes], None]) -> None:
        if self.master_fd is None:
            return

        def _on_readable() -> None:
            if self.master_fd is None:
                return
            try:
                chunk = os.read(self.master_fd, 4096)
                if chunk:
                    callback(chunk)
                else:
                    callback(b"")
            except BlockingIOError:
                return
            except OSError:
                callback(b"")

        loop.add_reader(self.master_fd, _on_readable)

    def close(self, loop: asyncio.AbstractEventLoop | None = None) -> None:
        if self.master_fd is not None:
            if loop is not None:
                try:
                    loop.remove_reader(self.master_fd)
                except Exception:
                    pass
            try:
                os.close(self.master_fd)
            except OSError:
                pass
            self.master_fd = None

        if self.proc is not None:
            if self.proc.poll() is None:
                try:
                    os.killpg(os.getpgid(self.proc.pid), signal.SIGHUP)
                except ProcessLookupError:
                    pass
                try:
                    self.proc.wait(timeout=1.5)
                except subprocess.TimeoutExpired:
                    try:
                        os.killpg(os.getpgid(self.proc.pid), signal.SIGKILL)
                    except ProcessLookupError:
                        pass
            self.proc = None
