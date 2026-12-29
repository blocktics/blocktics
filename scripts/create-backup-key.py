#!/usr/bin/env python3
"""
Genera de forma segura el archivo de llave maestra para respaldos programados
de BlockTics (BLOCKTICS_BACKUP_KEY_FILE, ADR-0060) sin imprimir el secreto en consola.

Uso:
    python scripts/create-backup-key.py
    python scripts/create-backup-key.py --output secrets/backup-master-key --force
"""

from __future__ import annotations

import argparse
import os
import secrets
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def main() -> int:
    ap = argparse.ArgumentParser(description="Genera archivo de llave maestra para respaldos BlockTics (ADR-0060).")
    ap.add_argument("--output", default="secrets/backup-master-key", help="Ruta del archivo de llave a crear")
    ap.add_argument("--force", action="store_true", help="Sobrescribir si el archivo ya existe")
    args = ap.parse_args()

    out = Path(args.output)
    if not out.is_absolute():
        out = ROOT / out

    if out.exists() and not args.force:
        print(f"El archivo ya existe: {out} (use --force para rotarlo).", file=sys.stderr)
        return 1

    out.parent.mkdir(parents=True, exist_ok=True)
    # 32 bytes (256 bits) codificados en base64url sin espacios
    key = secrets.token_urlsafe(32)
    out.write_text(key + "\n", encoding="utf-8")

    try:
        os.chmod(out, 0o600)
    except OSError:
        pass

    print(f"Llave de respaldos generada en: {out}")
    print("Configure la variable de entorno: BLOCKTICS_BACKUP_KEY_FILE=" + str(out))
    print("IMPORTANTE: Guarde una copia segura fuera del servidor; sin esta llave no podra descifrar respaldos programados.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
