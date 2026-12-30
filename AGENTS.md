# AGENTS.md — BlockTics

Instrucciones comunes para los agentes de IA que trabajan en este repositorio. Es la única fuente de verdad: si algo cambia en la
plataforma, se actualiza aquí y no en copias por herramienta.

---

## Tipo de proyecto

Headless CMS extensible construido como **Modular Monolith con Core Orchestrator**.
Inspiración: Liferay / Backstage / Shopify Core — una plataforma donde las funcionalidades
son apps instalables, no servicios independientes.

| Capa | Tecnología |
|------|-----------|
| Backend | **Java 25**, **Spring Boot 4.2.1** (Spring Framework 7, Spring Security 7, Hibernate 7, **Jackson 3**) |
| Build | **Gradle 9.1** (Kotlin DSL) con catálogo `gradle/libs.versions.toml`. No hay Maven ni `pom.xml` |
| Frontend | Thymeleaf + HTMX + Alpine.js + Tailwind CSS (server-side rendering) |
| Datos | PostgreSQL + Flyway 12, Redis, OpenSearch |
| Plugins | PF4J (hot-deploy de JAR por capas, ADR-0061) |
| Licencia | LGPL v3 o posterior. El SDK y la plantilla ([blocktics-sdk](https://github.com/blocktics/blocktics-sdk)) usan Apache 2.0 |
| Versión de plataforma | **2.0.0** (generación Spring Boot 4). `blocktics-sdk` 2.0.0, imagen `blocktics/core:2.0.0` |

---

## Contexto crítico — leer antes de cualquier acción

1. **Un único Spring Boot app:** `platform/blocktics-core`. No crear nuevos
   `@SpringBootApplication` en ningún lugar del repo.
2. **Frontend: Thymeleaf + HTMX + Alpine.js.** No usar React, Vue, Svelte ni Single-SPA.
3. **Nueva funcionalidad va en `modules/`** (capacidad de plataforma: auth, users, permisos)
   **o en `apps/`** (feature instalable: cms, catálogo, workflows). Nunca directamente en `platform/`.
4. **Los módulos se comunican vía Spring `ApplicationEventPublisher`. NUNCA vía HTTP** entre
   módulos internos. No crear `RestTemplate` o `WebClient` para llamadas inter-módulo.
5. **Permisos por acción (ADR-0057).** Todo módulo o app declara sus permisos con un bean
   `PermissionContribution` (`modulo:recurso:accion`, con etiqueta y grupo legibles, alcance
   `instance` o `site`) y los verifica con `AccessService` (`@PreAuthorize("@access.can('…')")`
   o `PlatformAPI.hasPermission`). Las consultas de datos por sitio respetan el sitio. Sin
   permisos declarados y verificados, el módulo no está terminado.
6. **Spring Boot 4 / Jackson 3.** El código nuevo usa las APIs de la generación 2.x
   (ver [Convenciones](#convenciones)). Nada de Jackson 2 ni de APIs deprecadas.

---

## Arquitectura

```
blocktics/
├── platform/blocktics-core/      ← ÚNICO Spring Boot app (un solo JAR desplegable)
│   └── src/main/java/io/blocktics/core/   (config/, platform/ = PlatformAPIImpl, web/ = login, dashboard)
├── modules/                      ← módulos internos de plataforma (NO son Spring Boot apps)
├── apps/                         ← apps instalables (implementan PlatformApp)
├── infrastructure/infra-persistence/  ← configuración JPA y Flyway (V1–V54)
└── docs/                         ← ADRs, reglas de negocio, guías
```

| Proyecto | Package | Responsabilidad |
|----------|---------|-----------------|
| `module-auth` | `io.blocktics.auth` | JWT RS256/JWKS, TOTP MFA, lockout, sesiones, blacklist en Redis, `SecurityConfig` |
| `module-users` | `io.blocktics.users` | Entidad User unificada, perfiles, dispositivos |
| `module-permissions` | `io.blocktics.permissions` | Roles y permisos por acción (ADR-0057) |
| `module-app-registry` | `io.blocktics.registry` | Registro de `PlatformApp`, navegación dinámica, slots/widgets |
| `module-lifecycle` | `io.blocktics.lifecycle` | Install/enable/disable por tenant, PF4J (`Pf4jPluginRuntime`, `PluginLoader`), Marketplace |
| `module-objects` | `io.blocktics.objects` | Objetos/datos configurables, vistas y tableros |
| `module-site-initializer` | `io.blocktics.initializer` | Setup inicial e initializers declarativos (headless) |
| `module-notifications` | `io.blocktics.notifications` | Notificaciones (SSE, correo, preferencias) |
| `module-backup` | `io.blocktics.backup` | Respaldos `.btbak` de módulos y configuración (ADR-0060) |
| `module-monitoring` | `io.blocktics.monitoring` | Estado de la plataforma: recursos, errores por app e hilos (SUPER_ADMIN) |
| `app-cms` | `io.blocktics.apps.cms` | Sitios, páginas, contenido, Page Builder y widgets |
| `app-workflows` | `io.blocktics.apps.workflows` | Motor de flujos y micro-apps de pantallas |

No existe `module-events`: `DomainEvent` vive en `blocktics-sdk` y se publica con `PlatformAPI.publishEvent`.
Tampoco existen ya `src/auth-service`, `src/core`, `src/api-gateway` ni `shared/shared-common`
(estructura de microservicios retirada, ADR-0049).

### Interfaces clave (en `blocktics-sdk`)

```java
interface PlatformApp {                  // toda app instalable
    AppDescriptor descriptor();
    List<RouteDefinition> routes();
    List<Permission> permissions();
    void onInstall(AppContext ctx);
    void onEnable();
    void onDisable();
}

interface PlatformAPI {                  // lo que las apps consumen del core
    UserContext currentUser();
    boolean hasPermission(String permission);
    void publishEvent(DomainEvent event);
    <T> T getConfig(String key, Class<T> type);
    TenantContext currentTenant();
}
```

Especificación completa: [docs/architecture/PLATFORM_CONTRACTS.md](docs/architecture/PLATFORM_CONTRACTS.md).

---

## Reglas de negocio — referencia rápida

```
AUTH — module-auth
  RULE-AUTH-001  Login acepta username O email
  RULE-AUTH-002  Lockout: 5 intentos fallidos → 15min bloqueado
                 Config: security.login.max-attempts / security.login.lockout-minutes
  RULE-AUTH-003  MFA requerido para roles ADMIN y SUPER_ADMIN (sin grace period)
                 Roles normales: grace period 7 días antes de enforcement
                 Config: mfa.grace-period-days / mfa.forced-roles
                 La API lo exige igual que el panel, salvo blocktics.security.mfa.enforce-api=false
  RULE-AUTH-004  MFA genera 6 backup codes de un solo uso
                 Config: mfa.backup-codes-count
  RULE-AUTH-005  Dispositivo de confianza: fingerprint = hash(userAgent + IP)
  RULE-AUTH-009  Passkeys en el panel (ADR-0062): con PIN o biometría valen por contraseña + código. No aplican a la API
                 Config: blocktics.security.passkeys.rp-id (vacío = apagado) / allowed-origins
  RULE-AUTH-010  Tokens de API (btk_): solo en rutas que los activan con ApiTokenFilters, con alcance y vencimiento
                 obligatorios y sin los permisos del dueño

SESSION — module-auth
  RULE-SESSION-001  Max sesiones concurrentes: 3 (al exceder, expira la más vieja y vuelve a /login?expired)
                    Config: security.session.max-concurrent
  RULE-SESSION-002  Timeout absoluto: 60 min
                    Config: security.session.timeout-minutes
  RULE-SESSION-003  Timeout inactividad: 30 min
                    Config: security.session.inactivity-timeout-minutes
  RULE-SESSION-004  Logout → JWT se agrega a blacklist Redis con TTL = tiempo restante del token

PASSWORD — module-auth
  RULE-PASS-001  Mínimo 12 caracteres
                 Config: password.policy.min-length
  RULE-PASS-002  Requiere: mayúscula + minúscula + dígito + carácter especial (!@#$%^&*...)
  RULE-PASS-003  Máximo 3 caracteres consecutivos iguales
  RULE-PASS-004  Bloqueado contra lista de 18 passwords comunes (case-insensitive)
  RULE-PASS-005  Detecta patrones débiles: "123", "abc", "qwe", solo letras, solo dígitos

CONTENT — app-cms (bundled app — no es lógica del platform)
  Reglas RULE-CONTENT-* en docs/apps/cms/RULES.md

USERS — module-users
  RULE-USER-001  username es único por (instance_id, username) — NO globalmente
  RULE-USER-002  Solo usuarios con status ACTIVE pueden autenticarse
  RULE-USER-004  Fuera de desarrollo, las cuentas base (admin, superadmin, editor, viewer, guest) que conservan
                 su credencial inicial se desactivan al arrancar
                 Config: blocktics.security.default-accounts.deactivate

SETUP — module-site-initializer
  RULE-SETUP-001  /setup solo se abre si nunca hubo un administrador utilizable y con el código
                  de instalación (mínimo 16 caracteres). Sin código permanece cerrado
                  Config: blocktics.setup.token (BLOCKTICS_SETUP_TOKEN)
  RULE-SETUP-002  La instalación desde archivos deja la cuenta blocktics.initializer.admin-* como
                  SUPER_ADMIN, solo si nunca hubo un administrador utilizable

MONITOR — module-monitoring
  RULE-MONITOR-001  Tarjeta y pantalla de monitoreo solo para SUPER_ADMIN. Los errores guardan tipo y ruta declarada,
                    nunca el mensaje ni la dirección. Todo en memoria: empieza de cero en cada arranque

DOMAIN — jerarquía del platform
  RULE-DOMAIN-001  Platform: Instance → Organization → User
                   Las apps definen sus propias entidades (Site/Page/Content son de app-cms)
                   Toda entidad de app incluye instance_id NOT NULL
```

Catálogo completo: [docs/business/BUSINESS_RULES.md](docs/business/BUSINESS_RULES.md).

---

## Comandos

Todos con Gradle (`./gradlew` en bash, `.\gradlew.bat` en PowerShell).

```bash
# Infraestructura local (PostgreSQL, Redis)
docker compose -f infrastructure/docker/compose/docker-compose.dev.yml up

# Build completo sin tests
./gradlew clean assemble -x test

# Toda la suite (unitarios + smoke test con Testcontainers; necesita Docker)
./gradlew check

# Tests de un módulo / un solo test
./gradlew :modules:module-auth:test
./gradlew :modules:module-auth:test --tests "*LoginAttemptServiceTest"

# JAR ejecutable y arranque
./gradlew :platform:blocktics-core:bootJar -x test
java -Dspring.profiles.active=dev -jar platform/blocktics-core/build/libs/blocktics-core.jar
# Admin: http://localhost:8081/admin

# Imagen base para workspaces
docker build -f infrastructure/docker/core/Dockerfile.runtime -t blocktics/core:2.0.0 .

# Probar esa imagen con la plantilla de workspaces, en un proyecto Docker aparte
bash scripts/ci/smoke-image.sh blocktics/core:2.0.0

# El SDK se instala en ~/.m2 desde su propio repositorio (ver README.md)

# Tailwind (CLI standalone, sin Node)
tailwindcss -i platform/blocktics-core/src/main/resources/static/css/input.css \
            -o platform/blocktics-core/src/main/resources/static/css/app.css --watch
```

**Windows:**
- El JAR exige **Java 25**. Si el `java` del PATH es otro (p. ej. 21: `UnsupportedClassVersionError`), usar el JDK 25.
  Gradle usa toolchain 25 por su cuenta.
- Gradle y el JAR necesitan `-Djdk.net.unixdomain.tmpdir=C:/Temp` (en Git Bash:
  `export JAVA_TOOL_OPTIONS="-Djdk.net.unixdomain.tmpdir=C:/Temp"`); sin eso falla con
  "Unable to establish loopback connection".
- `gradlew` no admite rutas con espacios en sus argumentos (`-p`, `--init-script`): usar rutas sin espacios.

---

## Mapa de archivos

```
Contratos de plataforma:        repositorio blocktics-sdk, src/main/java/io/blocktics/platform/
  PlatformApp / PlatformAPI:      .../platform/app/ y .../platform/api/
  Plugins (PluginManifest…):      .../platform/plugin/
PlatformAPIImpl:                platform/blocktics-core/src/main/java/io/blocktics/core/platform/
Seguridad (filter chains):      modules/module-auth/src/main/java/io/blocktics/auth/config/SecurityConfig.java
App Registry + nav + slots:     modules/module-app-registry/src/main/java/io/blocktics/registry/
Lifecycle + hot-deploy PF4J:    modules/module-lifecycle/src/main/java/io/blocktics/lifecycle/plugin/
  Pf4jPluginRuntime, PluginLoader, PluginBuildCompatibility, DynamicSpringPluginBridge
CMS:                            apps/app-cms/src/main/java/io/blocktics/apps/cms/
Layout admin:                   platform/blocktics-core/src/main/resources/templates/layout/admin.html
Templates por app:              apps/app-<name>/src/main/resources/templates/<name>/
  Widgets (sin layout:decorate):  .../templates/<name>/widgets/
Static por app:                 apps/app-<name>/src/main/resources/static/<name>/
Plugins hot-deploy:             plugins/enabled/  disabled/  pending/  previous/ (RULE-PLUGIN-001 a 003)
Migraciones Flyway:             infrastructure/infra-persistence/src/main/resources/db/migration/
Smoke test (contexto completo): platform/blocktics-core/src/test/java/io/blocktics/core/smoke/
Docker:                         infrastructure/docker/core/ (imagen) y infrastructure/docker/compose/
Catálogo de versiones:          gradle/libs.versions.toml
```

---

## Convenciones

**Java / Spring Boot 4:**
- Package raíz: `io.blocktics.<module>` para módulos, `io.blocktics.apps.<name>` para apps.
- Events: `<Module><Action>Event` (ej.: `UserCreatedEvent`, `ContentPublishedEvent`).
- DTOs con sufijo `Dto`, **sin Lombok** (código explícito; preferir `record`).
- Entidades extienden `BaseEntity` de `blocktics-sdk` (`io.blocktics.platform.persistence`: id UUID, timestamps,
  `version` para optimistic locking); repositorios extienden `JpaRepository`. Los módulos PF4J nuevos usan
  `JdbcClient` / Spring Data JDBC (ADR-0061).
- **Jackson 3:** `tools.jackson.databind.*` / `tools.jackson.core.*` y `JsonMapper` (inmutable: se configura con
  `JsonMapper.builder()` o `mapper.rebuild()`). Las anotaciones siguen en `com.fasterxml.jackson.annotation.*`.
  Prohibido `com.fasterxml.jackson.databind`/`core` y `spring-boot-jackson2`.
  - `JsonNode`: `asString()`, `isString()`, `stringValue()`, `properties()` (no `asText()`/`fields()`).
    Sin argumento, `asString()`/`asInt()`… lanzan error con valores no convertibles: con JSON de usuarios usar
    `asString("")`, `asInt(0)`, `asBoolean(false)`.
  - `JacksonException` es unchecked (ya no es `IOException`): capturarla explícitamente alrededor de
    `readValue`/`readTree`.
- **Starters de Boot 4:** `spring-boot-starter-webmvc` (no `-web`), `spring-boot-starter-flyway`,
  `spring-boot-starter-webmvc-test` para MockMvc (`org.springframework.boot.webmvc.test.autoconfigure`).
- Redis con `Duration` (no `TimeUnit`); `@NonNull` de `org.jspecify.annotations`.
- Versiones: las gestiona el BOM de Spring Boot; no fijar versiones a mano en el catálogo salvo que el BOM no las traiga.
- Cero avisos de deprecación: compilar limpio con `-Xlint:deprecation,removal`.

**Plugins PF4J (ADR-0061, [PLUGIN_STANDARD](docs/guides/PLUGIN_STANDARD.md)):**
- `META-INF/blocktics/plugin.json` con `"coreVersionRange": ">=2.0.0 <3.0.0"`, `moduleType` y `configClass`.
- El `MANIFEST.MF` lleva `Plugin-Id`, `Plugin-Version` y **`Spring-Boot-Version: 4.x`**; sin esa marca el core
  rechaza el JAR (`PluginBuildCompatibility`). El build raíz y el `workspace-template` la escriben solos.

**Frontend (Thymeleaf + HTMX + Alpine.js):**
- Layout maestro: `templates/layout/admin.html`; vistas con `layout:decorate="~{layout/admin}"`
  (thymeleaf-layout-dialect 4: siempre expresiones de fragmento `~{…}`).
- Fragmentos HTMX en `templates/<name>/fragments/`; JS por app en `static/<name>/<name>.js`.
- CSS global compilado de Tailwind en `platform/.../static/css/app.css`; sin `<style>` ni CSS inline.

**Naming de archivos:** Java en PascalCase; Thymeleaf en kebab-case (`content-list.html`);
tests con sufijo `Test.java` (backend) y `Spec.java` (Thymeleaf con Spring MVC Test).

---

## Anti-patrones prohibidos

- `@SpringBootApplication` fuera de `platform/blocktics-core/`
- `@Autowired` de beans de un módulo directamente en otro módulo o en una app (usar `PlatformAPI`)
- `RestTemplate` / `WebClient` para comunicación entre módulos del mismo proceso
- Frameworks SPA (Vue, React, Angular, Svelte), `single-spa` o Module Federation en el admin panel
- Lógica de negocio en templates Thymeleaf; `th:inline="javascript"` para datos complejos (usar endpoints HTMX)
- Hardcodear `instance_id` o datos de tenant — siempre `PlatformAPI.currentTenant()`
- `hasRole` / `hasAnyRole` en código nuevo fuera de áreas de plataforma — usar permisos (ADR-0057)
- Sembrar permisos de módulos con migraciones SQL — se declaran con `PermissionContribution`
- Jackson 2 (`com.fasterxml.jackson.databind`), `spring-boot-jackson2` o APIs deprecadas de Boot 4
- Maven / `pom.xml` (el build es Gradle)
- Loggear passwords, tokens JWT, secrets o PII en cualquier nivel de log

---

## Flujo de trabajo para agentes

- Commit y push solo cuando el usuario lo pida; nunca versionar secretos (`.env*`, claves, `settings.local.json`).
- Antes de cerrar un cambio de backend: `./gradlew check` en verde.
- Los proyectos sobre el core migran con la guía de `workspace-template/README.md`, en el repositorio `blocktics-sdk`.

---

## Documentación

| Documento | Ruta |
|-----------|------|
| Contratos PlatformApp / PlatformAPI | [docs/architecture/PLATFORM_CONTRACTS.md](docs/architecture/PLATFORM_CONTRACTS.md) |
| Reglas de negocio | [docs/business/BUSINESS_RULES.md](docs/business/BUSINESS_RULES.md) |
| Modelo de dominio | [docs/business/DOMAIN_MODEL.md](docs/business/DOMAIN_MODEL.md) |
| Guía para crear una app | [docs/guides/app-development.md](docs/guides/app-development.md) |
| Estándar de plugins | [docs/guides/PLUGIN_STANDARD.md](docs/guides/PLUGIN_STANDARD.md) |
| Migración a Spring Boot 4 | [docs/development/SPRING_BOOT_4_MIGRATION.md](docs/development/SPRING_BOOT_4_MIGRATION.md) |
| ADR-0049 Modular Monolith | [docs/architecture/adr/0049-modular-monolith-core-orchestrator.md](docs/architecture/adr/0049-modular-monolith-core-orchestrator.md) |
| ADR-0051 Frontend Thymeleaf + HTMX + Alpine.js | [docs/architecture/adr/0051-frontend-thymeleaf-htmx-alpine.md](docs/architecture/adr/0051-frontend-thymeleaf-htmx-alpine.md) |
| ADR-0057 Permisos por acción | [docs/architecture/adr/0057-permisos-por-accion-y-alcance-por-sitio.md](docs/architecture/adr/0057-permisos-por-accion-y-alcance-por-sitio.md) |
| ADR-0060 Respaldos | [docs/architecture/adr/0060-estandar-respaldos-modulos-y-configuracion.md](docs/architecture/adr/0060-estandar-respaldos-modulos-y-configuracion.md) |
| ADR-0061 Módulos PF4J por capas | [docs/architecture/adr/0061-arquitectura-modular-pf4j-componentes.md](docs/architecture/adr/0061-arquitectura-modular-pf4j-componentes.md) |
| ADR-0062 Passkeys en el panel | [docs/architecture/adr/0062-passkeys-acceso-panel.md](docs/architecture/adr/0062-passkeys-acceso-panel.md) |
| Principios del proyecto | [docs/PRINCIPIOS.md](docs/PRINCIPIOS.md) |
| Índice de ADRs | [docs/architecture/adr/README.md](docs/architecture/adr/README.md) |
