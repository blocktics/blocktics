#!/bin/sh
set -e

echo "=========================================================="
echo "    🚀 BlockTics Modular Monolith — Dev Container        "
echo "=========================================================="

JAR_PATH=""

if [ -f "/app/deploy/blocktics-core.jar" ]; then
    echo ">> [1/2] Se detecto JAR en /app/deploy/blocktics-core.jar"
    JAR_PATH="/app/deploy/blocktics-core.jar"
else
    # Buscar en /app/build-libs si fue montado
    BUILD_JAR=$(ls /app/build-libs/blocktics-core*.jar 2>/dev/null | grep -v "plain" | head -n 1)
    if [ -n "$BUILD_JAR" ] && [ -f "$BUILD_JAR" ]; then
        echo ">> [1/2] Se detecto JAR en build/libs compilado: $BUILD_JAR"
        JAR_PATH="$BUILD_JAR"
    fi
fi

if [ -z "$JAR_PATH" ]; then
    echo ""
    echo "⚠️  ADVERTENCIA: No se encontro el JAR ejecutable de blocktics-core."
    echo "   Para compilar y colocarlo ejecuta en tu terminal:"
    echo "     ./gradlew :platform:blocktics-core:bootJar"
    echo ""
    echo ">> Esperando a que el archivo .jar este disponible..."
    while [ -z "$JAR_PATH" ]; do
        if [ -f "/app/deploy/blocktics-core.jar" ]; then
            JAR_PATH="/app/deploy/blocktics-core.jar"
            break
        fi
        BUILD_JAR=$(ls /app/build-libs/blocktics-core*.jar 2>/dev/null | grep -v "plain" | head -n 1)
        if [ -n "$BUILD_JAR" ] && [ -f "$BUILD_JAR" ]; then
            JAR_PATH="$BUILD_JAR"
            break
        fi
        sleep 3
    done
fi

echo ">> [2/2] Iniciando aplicacion desde: $JAR_PATH"
echo ">> Perfil Spring activo: ${SPRING_PROFILES_ACTIVE:-dev}"
echo ">> Carpeta de plugins: ${PLUGINS_DIR:-/app/plugins}"
echo "=========================================================="

exec java -Dspring.profiles.active="${SPRING_PROFILES_ACTIVE:-dev}" \
          -Djdk.net.unixdomain.tmpdir=/tmp \
          -jar "$JAR_PATH"
