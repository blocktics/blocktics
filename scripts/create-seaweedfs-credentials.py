#!/usr/bin/env python3
"""
Genera las credenciales del almacenamiento SeaweedFS (API S3) sin mostrarlas en consola:

  <dir>/seaweedfs-s3.json       identidad S3 que monta el contenedor seaweedfs
  <dir>/media-s3-secret-key     clave secreta para BlockTics (BLOCKTICS_MEDIA_S3_SECRET_KEY_FILE)

No sobrescribe credenciales existentes salvo con --force (requiere reiniciar seaweedfs y app).

Uso:
    python scripts/create-seaweedfs-credentials.py
    python scripts/create-seaweedfs-credentials.py --dir ./secrets --access-key blocktics-media
"""

from __future__ import annotations

import argparse
import json
import os
import secrets
from pathlib import Path


def main() -> int:
    ap = argparse.ArgumentParser(description="Genera credenciales S3 para SeaweedFS en BlockTics.")
    ap.add_argument("--dir", default=str(Path(__file__).resolve().parent.parent / "secrets"))
    ap.add_argument("--access-key", default="blocktics-media")
    ap.add_argument("--name", default="blocktics-app")
    ap.add_argument("--force", action="store_true")
    args = ap.parse_args()

    out = Path(args.dir)
    out.mkdir(parents=True, exist_ok=True)
    cfg = out / "seaweedfs-s3.json"
    key = out / "media-s3-secret-key"

    if (cfg.exists() or key.exists()) and not args.force:
        print(f"Ya existen credenciales en {out}; no se modificaron (usa --force para regenerarlas).")
        return 0

    secret = secrets.token_urlsafe(36)
    identity = {
        "identities": [
            {
                "name": args.name,
                "credentials": [{"accessKey": args.access_key, "secretKey": secret}],
                "actions": ["Admin", "Read", "List", "Write", "Tagging"],
            }
        ]
    }
    cfg.write_text(json.dumps(identity, indent=2) + "\n", encoding="utf-8")
    key.write_text(secret + "\n", encoding="utf-8")
    for f in (cfg, key):
        try:
            os.chmod(f, 0o640)
        except OSError:
            pass
    print(f"Credenciales creadas en {out} (accessKey: {args.access_key}; la secretKey no se muestra).")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
