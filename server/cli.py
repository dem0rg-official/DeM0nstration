"""CLI utilities for DeM0nstration (password setup, self-signed TLS cert generation)."""
from __future__ import annotations

import getpass
import subprocess
import sys

from .auth import hash_password
from .config import PROJECT_ROOT, load_config, save_config


def cmd_set_password() -> None:
    p1 = getpass.getpass("Новый пароль для DeM0nstration: ")
    if len(p1) < 6:
        print("Ошибка: пароль должен быть не короче 6 символов.", file=sys.stderr)
        sys.exit(1)
    p2 = getpass.getpass("Повторите пароль: ")
    if p1 != p2:
        print("Ошибка: пароли не совпадают.", file=sys.stderr)
        sys.exit(1)

    cfg = load_config()
    cfg.setdefault("auth", {})["password_hash"] = hash_password(p1)
    save_config(cfg)
    print("Пароль успешно сохранён (PBKDF2-SHA256 хэш в config.yaml).")


def cmd_gen_cert() -> None:
    cert_dir = PROJECT_ROOT / "certs"
    cert_dir.mkdir(mode=0o700, exist_ok=True)
    cert_path = cert_dir / "cert.pem"
    key_path = cert_dir / "key.pem"

    subprocess.run(
        [
            "openssl",
            "req",
            "-x509",
            "-newkey",
            "rsa:2048",
            "-sha256",
            "-days",
            "825",
            "-nodes",
            "-keyout",
            str(key_path),
            "-out",
            str(cert_path),
            "-subj",
            "/CN=dem0nstration.local",
        ],
        check=True,
    )
    key_path.chmod(0o600)

    cfg = load_config()
    cfg.setdefault("server", {})["tls_cert"] = str(cert_path)
    cfg["server"]["tls_key"] = str(key_path)
    cfg["server"]["host"] = "0.0.0.0"
    save_config(cfg)
    print(f"Самоподписанный TLS-сертификат создан: {cert_path}")
    print("server.host установлен в 0.0.0.0 для прямого HTTPS-доступа по LAN.")


def main() -> None:
    if len(sys.argv) < 2:
        print("Использование: python -m server.cli [set-password|gen-cert]")
        sys.exit(1)

    cmd = sys.argv[1]
    if cmd == "set-password":
        cmd_set_password()
    elif cmd == "gen-cert":
        cmd_gen_cert()
    else:
        print(f"Неизвестная команда: {cmd}", file=sys.stderr)
        sys.exit(1)


if __name__ == "__main__":
    main()
