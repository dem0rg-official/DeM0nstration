"""Entrypoint for starting the DeM0nstration uvicorn server."""
from __future__ import annotations

import uvicorn

from .config import load_config


def main() -> None:
    cfg = load_config()
    srv = cfg.get("server", {})
    host = srv.get("host", "127.0.0.1")
    port = int(srv.get("port", 8765))
    tls_cert = srv.get("tls_cert") or None
    tls_key = srv.get("tls_key") or None

    kwargs = {
        "host": host,
        "port": port,
        "log_level": "warning",
        "access_log": False,
        "ws_ping_interval": 20,
        "ws_ping_timeout": 20,
    }
    if tls_cert and tls_key:
        kwargs["ssl_certfile"] = tls_cert
        kwargs["ssl_keyfile"] = tls_key

    uvicorn.run("server.main:app", **kwargs)


if __name__ == "__main__":
    main()
