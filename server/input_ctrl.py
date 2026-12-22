"""Virtual mouse & keyboard emulation via /dev/uinput (evdev) with ydotool/xdotool fallback.

Using kernel uinput works natively on both Wayland (Hyprland, Sway, GNOME, KDE) and X11.
"""
from __future__ import annotations

import asyncio
import json
import logging
import os
import shutil
import time
from typing import Iterable

logger = logging.getLogger("dem0nstration.input")

try:
    from evdev import UInput, ecodes
except ImportError:  # pragma: no cover
    UInput = None  # type: ignore[assignment]
    ecodes = None  # type: ignore[assignment]


# Logical key names sent from the PWA -> Linux evdev key names
SPECIAL_KEY_MAP: dict[str, str] = {
    "Esc": "KEY_ESC",
    "Tab": "KEY_TAB",
    "Enter": "KEY_ENTER",
    "Backspace": "KEY_BACKSPACE",
    "Delete": "KEY_DELETE",
    "Space": "KEY_SPACE",
    "ArrowUp": "KEY_UP",
    "ArrowDown": "KEY_DOWN",
    "ArrowLeft": "KEY_LEFT",
    "ArrowRight": "KEY_RIGHT",
    "Home": "KEY_HOME",
    "End": "KEY_END",
    "PageUp": "KEY_PAGEUP",
    "PageDown": "KEY_PAGEDOWN",
    "Insert": "KEY_INSERT",
    "Ctrl": "KEY_LEFTCTRL",
    "Alt": "KEY_LEFTALT",
    "Super": "KEY_LEFTMETA",
    "Shift": "KEY_LEFTSHIFT",
    "CapsLock": "KEY_CAPSLOCK",
    "NumLock": "KEY_NUMLOCK",
    "ScrollLock": "KEY_SCROLLLOCK",
    "Pause": "KEY_PAUSE",
    "Menu": "KEY_COMPOSE",
    "PrintScreen": "KEY_SYSRQ",
    "VolumeUp": "KEY_VOLUMEUP",
    "VolumeDown": "KEY_VOLUMEDOWN",
    "VolumeMute": "KEY_MUTE",
    "BrightnessUp": "KEY_BRIGHTNESSUP",
    "BrightnessDown": "KEY_BRIGHTNESSDOWN",
    "MediaPlayPause": "KEY_PLAYPAUSE",
    "MediaNext": "KEY_NEXTSONG",
    "MediaPrev": "KEY_PREVIOUSSONG",
    "MediaStop": "KEY_STOPCD",
    "F1": "KEY_F1",
    "F2": "KEY_F2",
    "F3": "KEY_F3",
    "F4": "KEY_F4",
    "F5": "KEY_F5",
    "F6": "KEY_F6",
    "F7": "KEY_F7",
    "F8": "KEY_F8",
    "F9": "KEY_F9",
    "F10": "KEY_F10",
    "F11": "KEY_F11",
    "F12": "KEY_F12",
}

# Printable US-ASCII chars -> (evdev key name, needs_shift)
CHAR_KEY_MAP: dict[str, tuple[str, bool]] = {
    "a": ("KEY_A", False), "b": ("KEY_B", False), "c": ("KEY_C", False),
    "d": ("KEY_D", False), "e": ("KEY_E", False), "f": ("KEY_F", False),
    "g": ("KEY_G", False), "h": ("KEY_H", False), "i": ("KEY_I", False),
    "j": ("KEY_J", False), "k": ("KEY_K", False), "l": ("KEY_L", False),
    "m": ("KEY_M", False), "n": ("KEY_N", False), "o": ("KEY_O", False),
    "p": ("KEY_P", False), "q": ("KEY_Q", False), "r": ("KEY_R", False),
    "s": ("KEY_S", False), "t": ("KEY_T", False), "u": ("KEY_U", False),
    "v": ("KEY_V", False), "w": ("KEY_W", False), "x": ("KEY_X", False),
    "y": ("KEY_Y", False), "z": ("KEY_Z", False),
    "0": ("KEY_0", False), "1": ("KEY_1", False), "2": ("KEY_2", False),
    "3": ("KEY_3", False), "4": ("KEY_4", False), "5": ("KEY_5", False),
    "6": ("KEY_6", False), "7": ("KEY_7", False), "8": ("KEY_8", False),
    "9": ("KEY_9", False),
    " ": ("KEY_SPACE", False), "\n": ("KEY_ENTER", False), "\t": ("KEY_TAB", False),
    "-": ("KEY_MINUS", False), "_": ("KEY_MINUS", True),
    "=": ("KEY_EQUAL", False), "+": ("KEY_EQUAL", True),
    "[": ("KEY_LEFTBRACE", False), "{": ("KEY_LEFTBRACE", True),
    "]": ("KEY_RIGHTBRACE", False), "}": ("KEY_RIGHTBRACE", True),
    "\\": ("KEY_BACKSLASH", False), "|": ("KEY_BACKSLASH", True),
    ";": ("KEY_SEMICOLON", False), ":": ("KEY_SEMICOLON", True),
    "'": ("KEY_APOSTROPHE", False), '"': ("KEY_APOSTROPHE", True),
    "`": ("KEY_GRAVE", False), "~": ("KEY_GRAVE", True),
    ",": ("KEY_COMMA", False), "<": ("KEY_COMMA", True),
    ".": ("KEY_DOT", False), ">": ("KEY_DOT", True),
    "/": ("KEY_SLASH", False), "?": ("KEY_SLASH", True),
    "!": ("KEY_1", True), "@": ("KEY_2", True), "#": ("KEY_3", True),
    "$": ("KEY_4", True), "%": ("KEY_5", True), "^": ("KEY_6", True),
    "&": ("KEY_7", True), "*": ("KEY_8", True), "(": ("KEY_9", True),
    ")": ("KEY_0", True),
}
for _ch in "abcdefghijklmnopqrstuvwxyz":
    CHAR_KEY_MAP[_ch.upper()] = (CHAR_KEY_MAP[_ch][0], True)


class InputController:
    def __init__(self, preferred_backend: str = "auto") -> None:
        self.backend: str = "none"
        self._mouse: UInput | None = None
        self._kbd: UInput | None = None
        self._bounds_cache: tuple[float, tuple[int, int, int, int]] = (0.0, (0, 0, 1920, 1080))
        self._init_backend(preferred_backend)

    def _init_backend(self, preferred: str) -> None:
        if preferred in ("auto", "uinput") and UInput is not None and ecodes is not None:
            try:
                mouse_cap = {
                    ecodes.EV_KEY: [
                        ecodes.BTN_LEFT,
                        ecodes.BTN_RIGHT,
                        ecodes.BTN_MIDDLE,
                    ],
                    ecodes.EV_REL: [
                        ecodes.REL_X,
                        ecodes.REL_Y,
                        ecodes.REL_WHEEL,
                        ecodes.REL_HWHEEL,
                    ],
                }
                kbd_keys = [
                    getattr(ecodes, name)
                    for name in set(SPECIAL_KEY_MAP.values())
                    | {k for k, _ in CHAR_KEY_MAP.values()}
                    if hasattr(ecodes, name)
                ]
                kbd_cap = {ecodes.EV_KEY: kbd_keys}

                # Separate virtual mouse and keyboard so libinput/Wayland always treats the mouse as a pointer
                self._mouse = UInput(mouse_cap, name="DeM0nstration Virtual Mouse")
                self._kbd = UInput(kbd_cap, name="DeM0nstration Virtual Keyboard")
                self.backend = "uinput"
                logger.info("Initialized dedicated /dev/uinput mouse and keyboard")
                return
            except Exception as exc:
                logger.warning("Cannot open /dev/uinput (%s); trying fallback", exc)
                self.close()

        if preferred in ("auto", "ydotool") and shutil.which("ydotool"):
            self.backend = "ydotool"
            logger.info("Initialized virtual input via ydotool")
            return

        if preferred in ("auto", "xdotool") and shutil.which("xdotool") and os.environ.get("DISPLAY"):
            self.backend = "xdotool"
            logger.info("Initialized virtual input via xdotool")
            return

        logger.warning("No input backend available (configure /dev/uinput permissions or install ydotool)")

    def close(self) -> None:
        for dev in (self._mouse, self._kbd):
            if dev is not None:
                try:
                    dev.close()
                except Exception:
                    pass
        self._mouse = None
        self._kbd = None

    def _resolve_keycode(self, key_name: str) -> int | None:
        if ecodes is None:
            return None
        ev_name = SPECIAL_KEY_MAP.get(key_name)
        if not ev_name and len(key_name) == 1:
            mapped = CHAR_KEY_MAP.get(key_name.lower())
            if mapped:
                ev_name = mapped[0]
        if not ev_name:
            return None
        return getattr(ecodes, ev_name, None)

    async def move_mouse(self, dx: int, dy: int) -> None:
        if dx == 0 and dy == 0:
            return
        if self.backend == "uinput" and self._mouse is not None and ecodes is not None:
            if dx:
                self._mouse.write(ecodes.EV_REL, ecodes.REL_X, int(dx))
            if dy:
                self._mouse.write(ecodes.EV_REL, ecodes.REL_Y, int(dy))
            self._mouse.syn()
        elif self.backend == "ydotool":
            await self._run("ydotool", "mousemove", "--", str(int(dx)), str(int(dy)))
        elif self.backend == "xdotool":
            await self._run("xdotool", "mousemove_relative", "--", str(int(dx)), str(int(dy)))

    async def _get_screen_bounds(self) -> tuple[int, int, int, int]:
        """Return (min_x, min_y, width, height) of the composite desktop in logical coords."""
        now = time.monotonic()
        ts, cached = self._bounds_cache
        if now - ts < 5.0:
            return cached

        bounds = cached
        if shutil.which("hyprctl"):
            try:
                proc = await asyncio.create_subprocess_exec(
                    "hyprctl", "monitors", "-j",
                    stdout=asyncio.subprocess.PIPE,
                    stderr=asyncio.subprocess.DEVNULL,
                )
                out, _ = await proc.communicate()
                if proc.returncode == 0 and out:
                    mons = json.loads(out.decode("utf-8", errors="replace"))
                    active = [m for m in mons if not m.get("disabled")]
                    if active:
                        min_x = min(int(m.get("x", 0)) for m in active)
                        min_y = min(int(m.get("y", 0)) for m in active)
                        max_x = max(
                            int(m.get("x", 0)) + int(round(float(m.get("width", 1920)) / max(0.1, float(m.get("scale", 1.0)))))
                            for m in active
                        )
                        max_y = max(
                            int(m.get("y", 0)) + int(round(float(m.get("height", 1080)) / max(0.1, float(m.get("scale", 1.0)))))
                            for m in active
                        )
                        if max_x > min_x and max_y > min_y:
                            bounds = (min_x, min_y, max_x - min_x, max_y - min_y)
            except Exception as exc:
                logger.debug("hyprctl monitors failed: %s", exc)

        self._bounds_cache = (now, bounds)
        return bounds

    async def move_mouse_abs(self, nx: float, ny: float) -> None:
        """Move cursor to normalized desktop coordinates (0..1, 0..1)."""
        nx = max(0.0, min(1.0, float(nx)))
        ny = max(0.0, min(1.0, float(ny)))
        min_x, min_y, width, height = await self._get_screen_bounds()
        tx = int(round(min_x + nx * width))
        ty = int(round(min_y + ny * height))

        if shutil.which("hyprctl") and os.environ.get("HYPRLAND_INSTANCE_SIGNATURE"):
            await self._run("hyprctl", "dispatch", "movecursor", str(tx), str(ty))
            return
        if shutil.which("hyprctl") and os.environ.get("WAYLAND_DISPLAY"):
            await self._run("hyprctl", "dispatch", "movecursor", str(tx), str(ty))
            return
        if shutil.which("xdotool") and os.environ.get("DISPLAY"):
            await self._run("xdotool", "mousemove", "--sync", str(tx), str(ty))
            return
        if shutil.which("ydotool"):
            await self._run("ydotool", "mousemove", "-a", "-x", str(tx), "-y", str(ty))

    async def mouse_button(self, button: str, action: str = "click") -> None:
        if self.backend == "uinput" and self._mouse is not None and ecodes is not None:
            btn_map = {
                "left": ecodes.BTN_LEFT,
                "right": ecodes.BTN_RIGHT,
                "middle": ecodes.BTN_MIDDLE,
            }
            code = btn_map.get(button, ecodes.BTN_LEFT)
            if action in ("down", "click"):
                self._mouse.write(ecodes.EV_KEY, code, 1)
                self._mouse.syn()
            if action == "click":
                await asyncio.sleep(0.015)
            if action in ("up", "click"):
                self._mouse.write(ecodes.EV_KEY, code, 0)
                self._mouse.syn()
        elif self.backend == "ydotool":
            # ydotool click hex codes: 0xC0=left click, 0xC1=right click, 0xC2=middle click
            base = {"left": 0, "right": 1, "middle": 2}.get(button, 0)
            if action == "click":
                await self._run("ydotool", "click", hex(0xC0 | base))
            elif action == "down":
                await self._run("ydotool", "click", hex(0x40 | base))
            elif action == "up":
                await self._run("ydotool", "click", hex(0x80 | base))
        elif self.backend == "xdotool":
            btn_num = {"left": "1", "middle": "2", "right": "3"}.get(button, "1")
            verb = {"click": "click", "down": "mousedown", "up": "mouseup"}.get(action, "click")
            await self._run("xdotool", verb, btn_num)

    async def scroll(self, dy: int = 0, dx: int = 0) -> None:
        if self.backend == "uinput" and self._mouse is not None and ecodes is not None:
            if dy:
                self._mouse.write(ecodes.EV_REL, ecodes.REL_WHEEL, int(dy))
            if dx:
                self._mouse.write(ecodes.EV_REL, ecodes.REL_HWHEEL, int(dx))
            self._mouse.syn()
        elif self.backend == "ydotool":
            if dy:
                await self._run("ydotool", "mousemove", "-w", "--", "0", str(int(dy)))
        elif self.backend == "xdotool":
            if dy > 0:
                await self._run("xdotool", "click", "--repeat", str(abs(dy)), "4")
            elif dy < 0:
                await self._run("xdotool", "click", "--repeat", str(abs(dy)), "5")

    async def key_action(self, key: str, action: str = "tap") -> None:
        """Press ('down'), release ('up'), or tap ('tap') a single key."""
        if action == "tap":
            await self.send_key(key)
            return
        value = 1 if action == "down" else 0
        if self.backend == "uinput" and self._kbd is not None and ecodes is not None:
            code = self._resolve_keycode(key)
            if code is None:
                return
            self._kbd.write(ecodes.EV_KEY, code, value)
            self._kbd.syn()
        elif self.backend == "ydotool" and ecodes is not None:
            code = self._resolve_keycode(key)
            if code is None:
                return
            await self._run("ydotool", "key", f"{code}:{value}")
        elif self.backend == "xdotool":
            x_map = {
                "Esc": "Escape", "Enter": "Return", "Backspace": "BackSpace",
                "ArrowUp": "Up", "ArrowDown": "Down", "ArrowLeft": "Left", "ArrowRight": "Right",
                "Ctrl": "Control_L", "Alt": "Alt_L", "Super": "Super_L", "Shift": "Shift_L", "Space": "space",
            }
            verb = "keydown" if action == "down" else "keyup"
            await self._run("xdotool", verb, x_map.get(key, key))

    async def send_key(self, key: str, modifiers: Iterable[str] = ()) -> None:
        mods = [m for m in modifiers if m in ("Ctrl", "Alt", "Super", "Shift")]

        if self.backend == "uinput" and self._kbd is not None and ecodes is not None:
            main_code = self._resolve_keycode(key)
            if main_code is None:
                return
            mod_codes = [c for m in mods if (c := self._resolve_keycode(m)) is not None]
            for mc in mod_codes:
                self._kbd.write(ecodes.EV_KEY, mc, 1)
            self._kbd.write(ecodes.EV_KEY, main_code, 1)
            self._kbd.syn()
            await asyncio.sleep(0.015)
            self._kbd.write(ecodes.EV_KEY, main_code, 0)
            for mc in reversed(mod_codes):
                self._kbd.write(ecodes.EV_KEY, mc, 0)
            self._kbd.syn()
        elif self.backend == "ydotool" and ecodes is not None:
            main_code = self._resolve_keycode(key)
            if main_code is None:
                return
            mod_codes = [c for m in mods if (c := self._resolve_keycode(m)) is not None]
            args = [f"{c}:1" for c in mod_codes] + [f"{main_code}:1", f"{main_code}:0"] + [f"{c}:0" for c in reversed(mod_codes)]
            await self._run("ydotool", "key", *args)
        elif self.backend == "xdotool":
            x_map = {
                "Esc": "Escape", "Enter": "Return", "Backspace": "BackSpace",
                "ArrowUp": "Up", "ArrowDown": "Down", "ArrowLeft": "Left", "ArrowRight": "Right",
                "Ctrl": "ctrl", "Alt": "alt", "Super": "super", "Shift": "shift", "Space": "space",
            }
            combo = "+".join([x_map.get(m, m) for m in mods] + [x_map.get(key, key)])
            await self._run("xdotool", "key", combo)

    async def type_text(self, text: str) -> None:
        if not text:
            return

        # For non-ASCII (e.g. Cyrillic), prefer wtype on Wayland or xdotool on X11
        is_ascii = all(ord(c) < 128 and c in CHAR_KEY_MAP for c in text)
        if not is_ascii:
            if os.environ.get("WAYLAND_DISPLAY") and shutil.which("wtype"):
                await self._run("wtype", "--", text)
                return
            if os.environ.get("DISPLAY") and shutil.which("xdotool"):
                await self._run("xdotool", "type", "--clearmodifiers", "--", text)
                return

        if self.backend == "uinput" and self._kbd is not None and ecodes is not None:
            for ch in text:
                mapped = CHAR_KEY_MAP.get(ch)
                if not mapped:
                    continue
                ev_name, need_shift = mapped
                code = getattr(ecodes, ev_name, None)
                if code is None:
                    continue
                if need_shift:
                    self._kbd.write(ecodes.EV_KEY, ecodes.KEY_LEFTSHIFT, 1)
                self._kbd.write(ecodes.EV_KEY, code, 1)
                self._kbd.syn()
                self._kbd.write(ecodes.EV_KEY, code, 0)
                if need_shift:
                    self._kbd.write(ecodes.EV_KEY, ecodes.KEY_LEFTSHIFT, 0)
                self._kbd.syn()
                await asyncio.sleep(0.005)
        elif self.backend == "ydotool":
            await self._run("ydotool", "type", "--", text)
        elif self.backend == "xdotool":
            await self._run("xdotool", "type", "--clearmodifiers", "--", text)

    @staticmethod
    async def _run(*cmd: str) -> None:
        proc = await asyncio.create_subprocess_exec(
            *cmd,
            stdout=asyncio.subprocess.DEVNULL,
            stderr=asyncio.subprocess.DEVNULL,
        )
        await proc.wait()
