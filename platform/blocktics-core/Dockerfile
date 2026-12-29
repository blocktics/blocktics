# syntax=docker/dockerfile:1
# BlockTics Core — Modular Monolith (único Spring Boot app)
# Stack: Java 25 LTS (mínimo obligatorio, ADR-0052)
# Descarga blocktics-sdk de Maven Central. Si esa versión aún no está publicada, compila fuera y usa
# infrastructure/docker/core/Dockerfile.runtime

# ── Stage 1: Build ─────────────────────────────────────────────────────────────
FROM eclipse-temurin:27.0.1.1_4-jdk AS build
WORKDIR /workspace

# Wrapper y configuración raíz primero (cache de capas)
COPY gradlew settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle gradle

# Build scripts de cada submódulo
COPY infrastructure/infra-persistence/build.gradle.kts infrastructure/infra-persistence/build.gradle.kts
COPY modules/module-auth/build.gradle.kts modules/module-auth/build.gradle.kts
COPY modules/module-users/build.gradle.kts modules/module-users/build.gradle.kts
COPY modules/module-app-registry/build.gradle.kts modules/module-app-registry/build.gradle.kts
COPY modules/module-lifecycle/build.gradle.kts modules/module-lifecycle/build.gradle.kts
COPY modules/module-permissions/build.gradle.kts modules/module-permissions/build.gradle.kts
COPY modules/module-site-initializer/build.gradle.kts modules/module-site-initializer/build.gradle.kts
COPY apps/app-cms/build.gradle.kts apps/app-cms/build.gradle.kts
COPY apps/app-workflows/build.gradle.kts apps/app-workflows/build.gradle.kts
COPY platform/blocktics-core/build.gradle.kts platform/blocktics-core/build.gradle.kts

# Normalizar fin de línea de gradlew y pre-descargar dependencias
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew && \
    ./gradlew :platform:blocktics-core:dependencies --no-daemon || true

# Código fuente y licencias, que van dentro de cada JAR
COPY LICENSE COPYING NOTICE ./
COPY infrastructure infrastructure
COPY modules modules
COPY apps apps
COPY platform platform

# Build del JAR ejecutable
RUN ./gradlew :platform:blocktics-core:bootJar --no-daemon -x test

# ── Stage 2: Runtime ───────────────────────────────────────────────────────────
FROM eclipse-temurin:27.0.1.1_4-jre
WORKDIR /app

# curl para el healthcheck: la imagen base no lo incluye
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*

# Usuario no-root (seguridad)
RUN groupadd --system blocktics && useradd --system --gid blocktics blocktics

COPY --from=build /workspace/platform/blocktics-core/build/libs/blocktics-core.jar app.jar

# LGPL v3 (core); las demás, incluido el SDK, en THIRD-PARTY.txt
COPY LICENSE COPYING NOTICE /app/licenses/
COPY --from=build /workspace/platform/blocktics-core/build/licenses/THIRD-PARTY.txt /app/licenses/

# Directorio de plugins hot-deploy
RUN mkdir -p /app/plugins/enabled /app/plugins/disabled /app/plugins/pending /app/media && \
    chown -R blocktics:blocktics /app

USER blocktics

EXPOSE 8081
HEALTHCHECK --interval=15s --timeout=5s --retries=5 --start-period=40s \
    CMD curl -fsS http://localhost:8081/actuator/health || exit 1

ENV SPRING_PROFILES_ACTIVE=prod
# Biblioteca de medios del CMS: montar un volumen aquí para conservar las imágenes subidas
ENV BLOCKTICS_MEDIA_DIR=/app/media
# Java 25 LTS: Compact Object Headers (JEP 519) para menor consumo de RAM;
# extensible en runtime con JAVA_OPTS (p. ej. -XX:AOTCache=/app/blocktics.aot)
ENV JAVA_TOOL_OPTIONS="-XX:+UseCompactObjectHeaders"
VOLUME ["/app/media"]
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
