#!/usr/bin/env python3
"""
Respalda (o restaura) el volumen de datos de SeaweedFS en backups/seaweedfs-<fecha>.tgz.

Detiene el contenedor de SeaweedFS unos segundos para copiar un estado consistente y lo vuelve a arrancar.
Usa la propia imagen chrislusf/seaweedfs (incluye tar), sin descargar imágenes adicionales.

Uso:
    python scripts/backup-seaweedfs.py
    python scripts/backup-seaweedfs.py --project blocktics --volume blocktics-seaweedfs_data --container blocktics-seaweedfs
    python scripts/backup-seaweedfs.py --restore backups/seaweedfs-2026-12-16.tgz
"""

from __future__ import annotations

import argparse
import datetime as dt
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
IMAGE = "chrislusf/seaweedfs:4.58"


def run(cmd: list[str]) -> None:
    print("+", " ".join(cmd))
    subprocess.run(cmd, check=True, cwd=ROOT)


def main() -> int:
    ap = argparse.ArgumentParser(description="Respalda o restaura el volumen de SeaweedFS de BlockTics.")
    ap.add_argument("--project", default="blocktics", help="nombre del proyecto docker compose")
    ap.add_argument("--volume", help="nombre explícito del volumen Docker (por defecto <project>_media_s3_data)")
    ap.add_argument("--container", help="nombre explícito del contenedor SeaweedFS (por defecto <project>-seaweedfs-1)")
    ap.add_argument("--restore", help="archivo .tgz a restaurar (reemplaza el contenido actual)")
    args = ap.parse_args()

    volume = args.volume or f"{args.project}_media_s3_data"
    container = args.container or f"{args.project}-seaweedfs-1"
    backups = ROOT / "backups"
    backups.mkdir(exist_ok=True)

    run(["docker", "stop", container])
    try:
        if args.restore:
            src = Path(args.restore).resolve()
            if not src.is_file():
                print(f"No existe {src}", file=sys.stderr)
                return 1
            run([
                "docker", "run", "--rm", "--entrypoint", "sh",
                "-v", f"{volume}:/data",
                "-v", f"{src.parent}:/b:ro",
                IMAGE, "-c", f"rm -rf /data/* && tar xzf /b/{src.name} -C /data",
            ])
            print(f"Volumen SeaweedFS restaurado desde {src}")
        else:
            name = f"seaweedfs-{dt.date.today().isoformat()}.tgz"
            run([
                "docker", "run", "--rm", "--entrypoint", "tar",
                "-v", f"{volume}:/data:ro",
                "-v", f"{backups}:/b",
                IMAGE, "czf", f"/b/{name}", "-C", "/data", ".",
            ])
            print(f"Respaldo creado: backups/{name} ({(backups / name).stat().st_size // 1024} KB)")
    finally:
        run(["docker", "start", container])
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
