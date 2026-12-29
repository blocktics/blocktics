# Estándar Oficial de Workspaces y Despliegue de Artefactos — BlockTics

> **Versión:** 2.0  
> **Aplica a:** Todos los workspaces de clientes/productos sobre `blocktics/core`.

---

## 1. Separación de Responsabilidades: Plataforma vs. Workspace

Hay dos tipos de repositorios, además de [blocktics-sdk](https://github.com/blocktics/blocktics-sdk), que aporta los contratos y la plantilla:

### A. `blocktics` — La Plataforma (Fábrica de Imagen y Catálogo Genérico)
Es el **monorepo Gradle** que construye el Micro-Kernel (`blocktics/core:2.0.0`) y mantiene el catálogo de capacidades genéricas reutilizables. **No contiene configuración ni branding de ningún cliente (*Zero Client Leakage*).**

```text
BlockTics/
├── infrastructure/
│   ├── infra-persistence/      # Base JPA/Flyway compartida
│   └── docker/core/            # Dockerfile.runtime → genera imagen blocktics/core:2.0.0
├── platform/blocktics-core/    # Micro-Kernel ejecutable (bootJar)
├── modules/                    # Módulos transversales (auth, users, permissions, lifecycle, notifications...)
├── apps/                       # Catálogo de plugins genéricos reutilizables (no se autodespliegan)
├── scripts/
│   └── deploy-plugins.ps1      # Compila y copia JARs hacia <workspace>/deploy/extensions/
└── docs/                       # ADRs, guías oficiales y hoja de ruta
```

> **Regla de Independencia de Proyectos:** Que un componente genérico exista en `BlockTics` **no** implica que se despliegue automáticamente en los proyectos. Cada workspace mantiene sus propias copias independientes de artefactos en `deploy/` y sus fuentes propias en `src/`, actualizando solo cuando se decide explícitamente desplegar una nueva versión en ese proyecto. En el futuro, las agrupaciones por negocio (*Educación*, *Comercio/Marketplaces*, *Consultorios*, *Ciudad Digital*) se modelarán como **Suites** (conjuntos de plugins en el Marketplace) y **Blueprints** (plantillas iniciales), manteniendo siempre 1 Workspace por cliente/producto.

### B. `<Workspace>` — Proyecto / Cliente Consumidor de `blocktics/core`
Cada proyecto desplegado sobre BlockTics sigue **exactamente la misma estructura de carpetas**. La regla que la ordena:

> **Lo que escribe una persona va en `src/`. Lo que se genera va en `deploy/`**, que se puede volver a crear desde `src/` y no se versiona.

```text
<workspace>/
├── src/                            # FUENTES (versionadas)
│   ├── initializer/                # → /app/initializer:ro (manifest.json, site.json, pages.json…)
│   ├── plugins/                    # Módulos Java propios (consumen blocktics-sdk)
│   ├── frontend/                   # Client Extensions con build propio (React/Vite, Svelte…)
│   ├── sidecars/                   # Procesos auxiliares que no son Java (Python, Node)
│   ├── static/                     # → /app/static:ro (logos, imágenes, JavaScript escrito a mano)
│   └── config/                     # → /app/config:ro (application-*.yml)
│
├── deploy/                         # COMPILADOS (fuera de git)
│   ├── plugins/                    # → /app/plugins (JAR PF4J: destino normal; también los del Marketplace)
│   ├── extensions/                 # → /app/extensions:ro (JAR que deben ir en el classpath del core)
│   └── static/                     # → /app/static-build:ro (salida de src/frontend)
│
├── docker/                         # INFRAESTRUCTURA
│   ├── docker-compose.yml          # Único compose base del workspace (con `name: <slug>`)
│   ├── .env / .env.example         # Variables locales (ignorado) y su plantilla sin secretos
│   ├── secrets/                    # Claves JWT, llaves S3 (ignorado por git)
│   └── backups/                    # Respaldos locales (ignorado por git)
│
├── scripts/                        # Utilidades operativas del workspace
├── docs/                           # Documentación del proyecto
├── Legacy/                         # Código anterior ya migrado (solo referencia)
└── README.md
```

- **Una sola copia de cada imagen.** Las del initializer viven en `src/static/cms/<sitio>/` y se montan además en
  `/app/initializer/media` (o `/app/initializer/<sitio>/media`).
- **`deploy/plugins/` puede contener módulos instalados desde el Marketplace del panel**, que no salen de `src/`: respáldala
  antes de borrarla.
- **Excepción:** un proyecto puede versionar `deploy/static/extensions/` si publica el frontend ya compilado sin un paso de
  build en el servidor. Debe decirlo en su README.

---

## 2. Mapa Exacto de Despliegue de Artefactos

Para facilitar cualquier despliegue o actualización, cada tipo de artefacto tiene una única carpeta destino dentro del workspace y un punto de montaje fijo dentro del contenedor `blocktics/core:2.0.0`:

| Tipo de artefacto | Origen | En el workspace | Montaje en contenedor | Modo |
|---|---|---|---|---|
| **Site Initializer** | Escrito a mano (JSON) | `src/initializer/` | `/app/initializer` | `:ro` |
| **Logos, imágenes y JS a mano** | Diseño del proyecto | `src/static/` | `/app/static` | `:ro` |
| **Configuración externa** | `application-*.yml` | `src/config/` | `/app/config` | `:ro` |
| **Plugin PF4J (JAR)** | `src/plugins/*` o `BlockTics/apps/*` | `deploy/plugins/enabled/` | `/app/plugins` | `rw` |
| **JAR del classpath** (p. ej. entidades JPA) | `src/plugins/*` o `BlockTics/apps/*` | `deploy/extensions/` | `/app/extensions` (`LOADER_PATH`) | `:ro` |
| **Client Extension compilada** | `src/frontend/*` | `deploy/static/extensions/` | `/app/static-build` | `:ro` |
| **Secretos (JWT / S3)** | Generados localmente (fuera de git) | `docker/secrets/` | `/app/secrets` | `:ro` |
| **Datos persistentes** | Volúmenes de `docker/docker-compose.yml` | Volúmenes Docker nombrados | `/var/lib/postgresql/data`, `/data`, `/app/media` | `rw` |

`/app/static` y `/app/static-build` se sirven bajo la misma dirección. El segundo solo hace falta si hay `src/frontend/`, y
debe figurar en `SPRING_WEB_RESOURCES_STATIC_LOCATIONS`. Ojo: `/css/**`, `/js/**` e `/images/**` solo se leen de `/app/static`.

---

## 3. Reglas de Volúmenes Docker y Aislamiento de Sesiones (Cero Pérdida de Datos)

1. Cada `docker/docker-compose.yml` **debe declarar explícitamente `name: <project-slug>`** para que Docker Compose no cambie el prefijo de los volúmenes al mover el archivo a `docker/`.
2. Cada portal **debe definir un nombre único de cookie de sesión** mediante `SESSION_COOKIE_NAME` (p. ej. `BT_SID_CORE`, `BT_SID_MI_PROYECTO`) en `docker/docker-compose.yml`. En HTTP las cookies se aíslan por host y no por puerto; dejar el valor por defecto `JSESSIONID` hace que los portales en `localhost:<puerto>` se sobrescriban mutuamente la sesión y el token CSRF (errores `403 Invalid CSRF` y expulsiones a `/login`).
3. Al estandarizar un workspace ya existente, sus volúmenes actuales (`*_pgdata`, `*_redisdata`, `*_media`, `*_meilidata`, `*_fotos_data`) se referencian con su **nombre físico exacto (`external: true` + `name: ...`)** para garantizar **0% pérdida de datos**.
4. Todos los comandos operativos se ejecutan de forma uniforme desde cualquier workspace:
   ```powershell
   docker compose -f docker/docker-compose.yml --env-file docker/.env up -d
   docker compose -f docker/docker-compose.yml --env-file docker/.env logs -f app
   docker compose -f docker/docker-compose.yml --env-file docker/.env restart app
   ```

---

## 4. Despliegue Rápido de Plugins desde el repositorio `blocktics`

Desde la carpeta del repositorio, usa el script central [deploy-plugins.ps1](../../scripts/deploy-plugins.ps1) para compilar y copiar JARs a cualquier workspace en un solo comando:

```powershell
# Ejemplo: compilar y desplegar app-mi-app en un proyecto
.\scripts\deploy-plugins.ps1 -Workspace "C:\proyectos\mi-proyecto" -Plugins @("apps:app-mi-app") -Restart
```

---

## 5. Manejo de `Legacy/`

- Todo proyecto migrado desde otra tecnología traslada sus archivos de la versión anterior (antiguo `docker-compose.yml`, `server/`, `client/`, `apps/`, `src/` viejo, etc.) a `Legacy/`.
- Regla: **nada dentro de `Legacy/` se monta en `docker/docker-compose.yml`** ni se incluye en el classpath de BlockTics. Una vez validada la producción, `Legacy/` puede archivarse o eliminarse sin riesgo.

---

## 6. Pasar un workspace del estándar 1.0 al 2.0

Cambian de carpeta en el equipo; dentro del contenedor las rutas son las mismas y los datos no se tocan.

| Antes | Ahora |
|---|---|
| `deploy/initializer/` | `src/initializer/` |
| `deploy/config/` | `src/config/` |
| `deploy/static/` (escrito a mano) | `src/static/` |
| `deploy/static/extensions/` (compilado) | sin cambio, montado en `/app/static-build` |
| `plugins/` | `src/plugins/` |

1. Detén solo la app: `docker compose -f docker/docker-compose.yml stop app`.
2. Mueve las carpetas con `git mv` y ajusta los montajes, las rutas `../deploy` de Gradle, los scripts y `.gitignore`.
3. Recrea solo la app: `docker compose -f docker/docker-compose.yml up -d --no-deps app`.
