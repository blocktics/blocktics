#!/usr/bin/env bash
# Arranca un workspace nuevo, copiado de la plantilla de blocktics-sdk, con la imagen indicada. Comprueba que publica su portada
# y que la imagen no contiene claves. Usa un proyecto Docker propio y lo borra al terminar.
#   bash scripts/ci/smoke-image.sh blocktics/core:2.0.0 [puerto]
set -euo pipefail
IMAGE=${1:?Falta la imagen, por ejemplo blocktics/core:2.0.0}
PORT=${2:-18099}
ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
WORK=$(mktemp -d)
NAME="btsmoke$$"
# Copia local de https://github.com/blocktics/blocktics-sdk
TEMPLATE="${BLOCKTICS_SDK_DIR:-$ROOT/../blocktics-sdk}/workspace-template"
[ -d "$TEMPLATE" ] || { echo "Falta la plantilla en $TEMPLATE: clona blocktics-sdk o define BLOCKTICS_SDK_DIR"; exit 1; }
cp -r "$TEMPLATE/." "$WORK/"
cd "$WORK"
C=(docker compose -f docker/docker-compose.yml)
limpiar() {
  local code=$?
  [ "$code" = 0 ] || "${C[@]}" logs --tail 60 app seaweedfs || true
  "${C[@]}" down -v --remove-orphans >/dev/null 2>&1 || true
  # En Linux, las claves y deploy/ pertenecen a usuarios de los contenedores
  rm -rf "$WORK" 2>/dev/null || sudo -n rm -rf "$WORK" 2>/dev/null || echo "Quedó una carpeta temporal: $WORK"
  exit "$code"
}
# El guion cada tres caracteres evita repeticiones que la política de contraseñas rechaza
sed -e "s|^PROJECT_NAME=.*|PROJECT_NAME=$NAME|" -e "s|^APP_PORT=.*|APP_PORT=$PORT|" \
    -e "s|^BLOCKTICS_CORE_IMAGE=.*|BLOCKTICS_CORE_IMAGE=$IMAGE|" \
    -e "s|^POSTGRES_PASSWORD=.*|POSTGRES_PASSWORD=$(openssl rand -hex 16)|" \
    -e "s|^BLOCKTICS_INITIALIZER_ADMIN_PASSWORD=.*|BLOCKTICS_INITIALIZER_ADMIN_PASSWORD=Kx9!$(openssl rand -hex 8 | tr 123abc 456def | sed 's/.../&-/g')Wq|" \
    docker/.env.example > docker/.env
trap limpiar EXIT

if docker run --rm --entrypoint sh "$IMAGE" -c 'find /app -type f \( -name "*.pem" -o -name "*.key" -o -name ".env*" \) | grep .'; then
  echo "La imagen contiene claves o archivos .env"; exit 1
fi

"${C[@]}" --profile setup run --rm secrets
mkdir -p src/static/extensions
echo smoke-static > src/static/extensions/smoke.js
"${C[@]}" up -d
for i in $(seq 1 60); do
  [ "$(curl -s -o /dev/null -w '%{http_code}' "http://localhost:$PORT/actuator/health" || true)" = 200 ] && break
  [ "$i" != 60 ] || { echo "La app no respondió en 2 minutos"; exit 1; }
  sleep 2
done
curl -fsS "http://localhost:$PORT/public/mi-proyecto/inicio" | grep "Tu sitio ya está en marcha" >/dev/null || { echo "La portada no se publicó"; exit 1; }
[ "$(curl -fsS "http://localhost:$PORT/extensions/smoke.js")" = smoke-static ] || { echo "No se sirven los estáticos"; exit 1; }
SUPER=$("${C[@]}" exec -T postgres sh -c 'psql -U "$POSTGRES_USER" "$POSTGRES_DB" -Atc "$0"' "SELECT count(*) FROM users u JOIN user_roles ur ON ur.user_id = u.id JOIN roles r ON r.id = ur.role_id WHERE u.username = 'admin' AND u.status = 'ACTIVE' AND r.name = 'SUPER_ADMIN'")
[ "$SUPER" = 1 ] || { echo "La instalación no dejó un SUPER_ADMIN utilizable"; exit 1; }
"${C[@]}" exec -T app sh -c 'touch /app/plugins/enabled/.w && rm /app/plugins/enabled/.w && cat /app/secrets/jwt-private.pem /app/secrets/media-s3-secret-key >/dev/null'
[ "$("${C[@]}" ps --status running --services | sort | paste -sd' ' -)" = "app postgres redis seaweedfs" ] || { echo "Falta algún servicio:"; "${C[@]}" ps -a; exit 1; }
echo "OK: $IMAGE arranca un workspace nuevo"
