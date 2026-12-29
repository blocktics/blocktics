#!/usr/bin/env python3
"""
Utilitario offline para verificar y descifrar paquetes de respaldo BlockTics (.btbak.enc)
según ADR-0060 (AES-256-GCM + PBKDF2-HMAC-SHA256 600,000 iteraciones + AAD).

Requiere el paquete 'cryptography' (pip install cryptography).

Uso:
    python scripts/decrypt-backup.py respaldo.btbak.enc
    python scripts/decrypt-backup.py respaldo.btbak.enc --output respaldo.btbak --verify-sha256 <hash>
    python scripts/decrypt-backup.py respaldo.btbak.enc --key-file secrets/backup-key --inspect
"""

from __future__ import annotations

import argparse
import getpass
import hashlib
import json
import sys
import zipfile
from io import BytesIO
from pathlib import Path

MAGIC = b"BTBK"
VERSION = 0x01
KDF_PBKDF2_SHA256 = 0x01
PBKDF2_ITERATIONS = 600_000
SALT_LEN = 16
IV_LEN = 12
HEADER_LEN = 4 + 1 + 1 + 1 + SALT_LEN + IV_LEN  # 35 bytes


def decrypt_btbak(data: bytes, secret: str) -> bytes:
    try:
        from cryptography.hazmat.primitives.ciphers.aead import AESGCM
    except ImportError:
        print("Error: instala 'cryptography' (pip install cryptography) para descifrar AES-256-GCM.", file=sys.stderr)
        sys.exit(2)

    if len(data) <= HEADER_LEN + 16:
        raise ValueError("Archivo .btbak.enc truncado o inválido.")
    if data[:4] != MAGIC:
        raise ValueError("Cabecera mágica inválida: no es un respaldo BlockTics (.btbak.enc).")
    if data[4] != VERSION:
        raise ValueError(f"Versión de formato no soportada: {data[4]}")
    if data[5] != KDF_PBKDF2_SHA256:
        raise ValueError(f"KDF no soportado: {data[5]}")

    header = data[:HEADER_LEN]
    salt = data[7:7 + SALT_LEN]
    iv = data[7 + SALT_LEN:HEADER_LEN]
    ciphertext = data[HEADER_LEN:]

    key = hashlib.pbkdf2_hmac("sha256", secret.encode("utf-8"), salt, PBKDF2_ITERATIONS, dklen=32)
    return AESGCM(key).decrypt(iv, ciphertext, header)


def verify_internal_checksums(zip_bytes: bytes) -> dict:
    with zipfile.ZipFile(BytesIO(zip_bytes), "r") as zf:
        manifest = json.loads(zf.read("manifest.json").decode("utf-8"))
        for entry in manifest.get("files", []):
            path = entry["path"]
            expected = entry["sha256"]
            actual = hashlib.sha256(zf.read(path)).hexdigest()
            if actual != expected:
                raise ValueError(f"Checksum interno inválido para {path}: esperado={expected}, actual={actual}")
    return manifest


def main() -> int:
    ap = argparse.ArgumentParser(description="Verifica y descifra respaldos BlockTics (.btbak.enc).")
    ap.add_argument("input", help="Ruta al archivo .btbak.enc")
    ap.add_argument("--output", "-o", help="Ruta destino para el ZIP descifrado (.btbak)")
    ap.add_argument("--key-file", help="Archivo con la llave maestra de instancia (opcional)")
    ap.add_argument("--verify-sha256", help="SHA-256 esperado del archivo .btbak.enc")
    ap.add_argument("--inspect", action="store_true", help="Mostrar manifest.json y verificar checksums sin escribir .btbak")
    args = ap.parse_args()

    src = Path(args.input)
    if not src.is_file():
        print(f"No existe el archivo: {src}", file=sys.stderr)
        return 1

    raw = src.read_bytes()
    actual_sha = hashlib.sha256(raw).hexdigest()
    print(f"SHA-256 (.btbak.enc): {actual_sha}")
    if args.verify_sha256 and actual_sha.lower() != args.verify_sha256.strip().lower():
        print("ERROR: El SHA-256 no coincide con el valor esperado.", file=sys.stderr)
        return 1

    if args.key_file:
        secret = Path(args.key_file).read_text(encoding="utf-8").strip()
    else:
        secret = getpass.getpass("Passphrase de descifrado: ")

    try:
        zip_bytes = decrypt_btbak(raw, secret)
        manifest = verify_internal_checksums(zip_bytes)
    except Exception as exc:
        print(f"ERROR al descifrar o verificar respaldo: {exc}", file=sys.stderr)
        return 1

    print(f"Integridad verificada: {len(manifest.get('files', []))} archivo(s), {manifest.get('totalRecords', 0)} registro(s).")
    if args.inspect:
        print(json.dumps(manifest, indent=2, ensure_ascii=False))
        return 0

    out = Path(args.output) if args.output else src.with_suffix("")
    if out == src:
        out = src.with_name(src.stem + ".btbak")
    out.write_bytes(zip_bytes)
    print(f"Respaldo descifrado guardado en: {out}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
