"""Configuration loader and saver for DeM0nstration."""
from __future__ import annotations

import os
import secrets
from pathlib import Path
from typing import Any

import yaml

PROJECT_ROOT = Path(__file__).resolve().parent.parent
DEFAULT_CONFIG_PATH = Path(
    os.environ.get("ARCHREMOTE_CONFIG", str(PROJECT_ROOT / "config.yaml"))
)


def _expand(obj: Any) -> Any:
    """Подставляет {PROJECT_ROOT} во все строки конфига."""
    if isinstance(obj, str):
        return obj.replace("{PROJECT_ROOT}", str(PROJECT_ROOT))
    if isinstance(obj, list):
        return [_expand(x) for x in obj]
    if isinstance(obj, dict):
        return {k: _expand(v) for k, v in obj.items()}
    return obj


def load_config(path: Path | None = None) -> dict[str, Any]:
    cfg_path = path or DEFAULT_CONFIG_PATH
    if not cfg_path.exists():
        example = PROJECT_ROOT / "config.example.yaml"
        if not example.exists():
            raise FileNotFoundError(f"Config file not found: {cfg_path}")
        cfg_path.write_text(example.read_text(encoding="utf-8"), encoding="utf-8")
        os.chmod(cfg_path, 0o600)

    with cfg_path.open("r", encoding="utf-8") as f:
        data = _expand(yaml.safe_load(f) or {})

    auth = data.setdefault("auth", {})
    if not auth.get("jwt_secret"):
        auth["jwt_secret"] = secrets.token_hex(32)
        save_config(data, cfg_path)

    return data


def save_config(data: dict[str, Any], path: Path | None = None) -> None:
    cfg_path = path or DEFAULT_CONFIG_PATH
    tmp_path = cfg_path.with_suffix(".yaml.tmp")
    with tmp_path.open("w", encoding="utf-8") as f:
        yaml.safe_dump(data, f, allow_unicode=True, sort_keys=False)
    os.chmod(tmp_path, 0o600)
    tmp_path.replace(cfg_path)
