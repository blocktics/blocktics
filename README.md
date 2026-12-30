# BlockTics

Plataforma extensible para crear sitios, portales y procesos digitales. Es una sola aplicación Spring Boot con un CMS, flujos de
trabajo, permisos y objetos configurables, a la que se le agregan funciones con plugins, sin modificar el core.

## Qué quieres hacer

| Objetivo | Dónde empezar |
|---|---|
| Crear un proyecto o un plugin | [blocktics-sdk](https://github.com/blocktics/blocktics-sdk): SDK de Java y plantilla. No necesitas este repositorio |
| Instalarlo en un servidor | [Despliegue en producción](docs/DEPLOYMENT_PRODUCTION.md) |
| Modificar o compilar el core | Sigue leyendo |

## Estructura

```
platform/blocktics-core/   única aplicación Spring Boot: panel, login y arranque
modules/                   capacidades de la plataforma: accesos, usuarios, permisos, objetos, notificaciones, respaldos
apps/app-cms/              sitios, páginas, contenidos y widgets
apps/app-workflows/        flujos de trabajo y formularios
infrastructure/            migraciones de base de datos y archivos de Docker
docs/                      arquitectura, reglas y guías
```

| Capa | Tecnología |
|---|---|
| Backend | Java 25, Spring Boot 4.2.1, Gradle 9.1 |
| Panel y sitios | Thymeleaf, HTMX, Alpine.js y Tailwind CSS |
| Datos | PostgreSQL, Redis y SeaweedFS para archivos |
| Plugins | PF4J, con carga en caliente |

## Compilar

Necesitas JDK 25 y Docker. El core usa `io.blocktics:blocktics-sdk`. Mientras la versión que indica
[`gradle/libs.versions.toml`](gradle/libs.versions.toml) no esté en Maven Central, instálala desde el repositorio del SDK:

```bash
git clone https://github.com/blocktics/blocktics-sdk.git ../blocktics-sdk
(cd ../blocktics-sdk && ./gradlew publishToMavenLocal -PreleaseVersion=2.0.0)
```

Después, en esta carpeta:

```bash
docker compose -f infrastructure/docker/compose/docker-compose.dev.yml up -d postgres redis
./gradlew :platform:blocktics-core:bootJar -x test
java -Dspring.profiles.active=dev -jar platform/blocktics-core/build/libs/blocktics-core.jar
```

El panel queda en <http://localhost:8081/admin>. En Windows, agrega `-Djdk.net.unixdomain.tmpdir=C:/Temp` si Java no puede
abrir la conexión local.

```bash
# Toda la suite; necesita Docker
./gradlew check

# Imagen y prueba con un proyecto nuevo de la plantilla
docker build -f infrastructure/docker/core/Dockerfile.runtime -t blocktics/core:local .
bash scripts/ci/smoke-image.sh blocktics/core:local
```

## Documentación

| Documento | Contenido |
|---|---|
| [Índice](docs/README.md) | Todos los documentos |
| [Contratos](docs/architecture/PLATFORM_CONTRACTS.md) | `PlatformApp`, `PlatformAPI` y puntos de extensión |
| [Estándar de plugins](docs/guides/PLUGIN_STANDARD.md) | Cómo se construye y se instala un plugin |
| [Reglas de negocio](docs/business/BUSINESS_RULES.md) | Accesos, sesiones, contraseñas y contenidos |
| [Decisiones de arquitectura](docs/architecture/adr/README.md) | Por qué está hecho así |

## Participar

- [Cómo contribuir](CONTRIBUTING.md)
- [Cómo se decide](GOVERNANCE.md)
- [Informar una vulnerabilidad](SECURITY.md), siempre en privado

## Licencia

[LGPL v3](LICENSE) o posterior: quien distribuya una versión modificada debe publicar esos cambios con la misma licencia. El
[SDK y la plantilla](https://github.com/blocktics/blocktics-sdk) usan Apache 2.0, así que tus plugins y proyectos pueden tener la
licencia que elijas, también cerrada.

La licencia no concede derechos sobre el nombre ni el logotipo de BlockTics: [qué puedes hacer con ellos](TRADEMARK.md).
Avisos: [NOTICE](NOTICE).
