# BlockTics — Docker Compose

Configuración Docker para el **Modular Monolith** (ADR-0049): un solo proceso
Spring Boot (`blocktics-core`) + frontend server-side Thymeleaf/HTMX/Alpine.js
(ADR-0051).

> ℹ️ La arquitectura de microservicios (`src/`, frontend Vite/SPA) está **retirada**:
> no existe en la rama vigente `develop`. Solo se levanta infraestructura en
> contenedores y la app se arranca a mano o vía el servicio `blocktics-core`.

---

## Archivos

| Archivo | Uso |
|---------|-----|
| `docker-compose.yml` | Base — solo infraestructura (postgres, redis, opensearch) |
| `docker-compose.dev.yml` | Desarrollo local — infra + app (modular monolith) |
| `docker-compose.staging.yml` | Staging ([guía](../../../docs/environments/staging/STAGING-README.md)) |
| `docker-compose.production.yml` | Producción en un servidor ([guía](../../../docs/DEPLOYMENT_PRODUCTION.md)) |
| `docker-compose.swarm.yml` | Producción en Docker Swarm, con etiquetas de nodo |
| `env.example`, `env.staging.example` | Plantillas de variables de entorno |

---

## Desarrollo local

### Levantar solo infraestructura

```bash
# 1. Solo infraestructura (PostgreSQL + Redis; OpenSearch opcional)
docker compose -f docker-compose.dev.yml up postgres redis opensearch

# 2. App Spring Boot (en otra terminal)
# desde la raíz del repo, con Java 25
./gradlew :platform:blocktics-core:bootJar -x test
java -Dspring.profiles.active=dev -Djdk.net.unixdomain.tmpdir=C:/Temp \
     -jar platform/blocktics-core/build/libs/blocktics-core.jar
```

> ⚠ **OpenSearch opcional en dev**: la app (`blocktics-core`) arranca sin él.
> Si el puerto `9200` ya está ocupado en tu máquina (por ejemplo otro
> Elasticsearch de otro proyecto), omite `opensearch` del comando y arranca
> solo con `postgres redis`. El compose ya no lo exige como dependencia dura
> del servicio de aplicación.

### Identidad externa JWT (P0-06) — variables requeridas

El servicio `blocktics-core` necesita estas variables para arrancar y para
exponer `/api/v1/auth/introspect`:

| Variable | Descripción |
|----------|-------------|
| `JWT_ACTIVE_KID` | Key ID de la clave activa (ej: `dev-01`) |
| `JWT_PRIVATE_KEY_BASE64` | Clave privada RSA 2048, PKCS#8 (DER) en base64 de una línea |
| `JWT_PUBLIC_KEY_BASE64` | Clave pública, X.509 (DER) en base64 de una línea. Opcional: se deriva de la privada |
| `JWT_INTROSPECTION_CLIENT_ID` | Client id para Basic auth del endpoint introspect |
| `JWT_INTROSPECTION_CLIENT_SECRET` | Client secret para Basic auth del endpoint introspect |

Se pasan por entorno (PowerShell):

```powershell
$env:JWT_ACTIVE_KID='dev-01'
$env:JWT_PRIVATE_KEY_BASE64=(Get-Content priv.b64 -Raw).Trim()
$env:JWT_PUBLIC_KEY_BASE64=(Get-Content pub.b64 -Raw).Trim()
$env:JWT_INTROSPECTION_CLIENT_ID='mi-client'
$env:JWT_INTROSPECTION_CLIENT_SECRET='secret-fuerte'
docker compose -f docker-compose.dev.yml up --build blocktics-core
```

Generar el par de claves (Linux/macOS, o Java single-file en Windows):

```bash
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out private.pem
# DER en base64: no codificar el PEM completo, el core no podría leerlo
openssl pkcs8 -topk8 -nocrypt -in private.pem -outform DER | openssl base64 -A > priv.b64
openssl pkey -in private.pem -pubout -outform DER | openssl base64 -A > pub.b64
```

### Levantar todo (infraestructura + app en contenedor)

```bash
# App en contenedor (requiere variables JWT, ver sección siguiente)
docker compose -f docker-compose.dev.yml up --build blocktics-core

# Solo infraestructura (si prefieres arrancar la app a mano)
docker compose -f docker-compose.dev.yml up postgres redis opensearch
java -Dspring.profiles.active=dev -jar platform/blocktics-core/build/libs/blocktics-core.jar
```

Servicios disponibles en desarrollo:

| Servicio | URL |
|---------|-----|
| API + admin (blocktics-core) | http://localhost:8081/admin |
| PostgreSQL | localhost:5432 |
| Redis | localhost:6379 |
| OpenSearch | http://localhost:9200 |

---

## Producción

```bash
# Configurar variables de entorno
cp env.example .env
# Editar .env con valores reales (POSTGRES_PASSWORD, REDIS_PASSWORD,
# JWT_ACTIVE_KID, JWT_PRIVATE_KEY_BASE64, etc.)

# Levantar stack completo
docker compose -f docker-compose.production.yml up -d

# Ver estado
docker compose -f docker-compose.production.yml ps

# Logs
docker compose -f docker-compose.production.yml logs -f blocktics-core
```

### Variables requeridas en producción

```bash
POSTGRES_PASSWORD=          # contraseña de postgres
REDIS_PASSWORD=             # contraseña de redis
JWT_ACTIVE_KID=             # Key ID de la clave activa
JWT_PRIVATE_KEY_BASE64=     # clave privada RS256 (PKCS#8 DER) en base64
JWT_PUBLIC_KEY_BASE64=      # clave pública RS256 en base64 (opcional)
JWT_INTROSPECTION_CLIENT_ID=    # client id del endpoint introspect
JWT_INTROSPECTION_CLIENT_SECRET= # client secret del endpoint introspect
```

Generar par de claves JWT:
```bash
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out private.pem
# DER en base64: no codificar el PEM completo, el core no podría leerlo
openssl pkcs8 -topk8 -nocrypt -in private.pem -outform DER | openssl base64 -A > priv.b64
openssl pkey -in private.pem -pubout -outform DER | openssl base64 -A > pub.b64
```

### Primer administrador

Una base nueva no tiene ninguna cuenta utilizable. Para crear la primera con el asistente:

1. Definir `BLOCKTICS_SETUP_TOKEN` en `.env` (por ejemplo, con `openssl rand -hex 16`; mínimo 16 caracteres) y levantar el stack.
2. Abrir `/setup`, escribir ese código y completar los pasos.
3. Vaciar `BLOCKTICS_SETUP_TOKEN` y volver a ejecutar `up -d`.

El asistente solo se abre si nunca hubo un administrador utilizable; en un sitio en marcha no responde aunque el código exista.

### Archivos del CMS y plugins

| Volumen | Ruta | Contenido |
|---------|------|-----------|
| `core_prod_media` | `/app/media` | Imágenes, documentos y respaldos, salvo que se configure S3 |
| `core_prod_plugins` | `/app/plugins` | Plugins instalados desde el panel o el Marketplace |

En staging se llaman `core_staging_media` y `core_staging_plugins`. `docker compose down` los conserva; `down -v` los borra.

Si el contenedor se creó antes de que existieran estos volúmenes, copiar los archivos al actualizar. Con el contenedor
antiguo todavía presente (`<core>` es su nombre):

```bash
docker cp <core>:/app/media ./media-respaldo
docker cp <core>:/app/plugins ./plugins-respaldo
docker compose -f docker-compose.production.yml up -d
docker cp ./media-respaldo/. <core>:/app/media
docker cp ./plugins-respaldo/. <core>:/app/plugins
docker exec -u root <core> chown -R blocktics:blocktics /app/media /app/plugins
docker restart <core>   # los plugins se cargan al arrancar
```

### Respaldos programados y S3 (opcional)

| Variable | Uso |
|----------|-----|
| `BLOCKTICS_BACKUP_KEY` | Clave que cifra los respaldos programados. Sin ella no se pueden activar en `/admin/backups` |
| `BLOCKTICS_IP_HASH_KEY` | Clave que oculta las IP guardadas por el chat y Feedback (`openssl rand -base64 32`). Sin ella se genera una en Redis; si se pierde o cambia, quien ya votó de forma anónima puede votar otra vez |
| `BLOCKTICS_BACKUP_SCHEDULE_CRON` | Cuándo se ejecutan. Por defecto, a las 03:00 UTC |
| `BLOCKTICS_MEDIA_S3_ENDPOINT`, `_BUCKET`, `_REGION`, `_ACCESS_KEY`, `_SECRET_KEY` | Guardan archivos del CMS y respaldos en S3 o SeaweedFS en lugar de `/app/media` |

- Guardar una copia de la clave fuera del servidor. Pasos en el
  [runbook de operaciones](../../../docs/runbooks/OPERATIONS_RUNBOOK.md#respaldos-programados).
- Al definir el endpoint de S3 en un sitio en marcha, el core deja de leer `/app/media`: copiar antes los archivos al bucket.
- Con el endpoint definido, el core no arranca si faltan las claves de acceso.

### Proxy inverso

El core no termina TLS: necesita delante un proxy (nginx, Traefik, Caddy…) que envíe `Host`, `X-Forwarded-Proto` y
`X-Forwarded-For`, y `X-Forwarded-Port` si no usas el 443. En nginx, si es el primero que recibe a los clientes, lo más
seguro es `proxy_set_header X-Forwarded-For $remote_addr;`; con una CDN delante, `$proxy_add_x_forwarded_for`.

Hay un ejemplo completo en [nginx/nginx.conf](nginx/nginx.conf).

- **Proxy en red privada** (mismo servidor, red de Docker, LAN): no hay que configurar nada.
- **CDN u otro proxy con IP pública por delante:** pon sus rangos en `BLOCKTICS_TRUSTED_PROXIES`. Sin eso, todos los
  usuarios comparten la IP de la CDN y también los límites de intentos.
- **Puerto 8081:** `docker-compose.production.yml` y `docker-compose.staging.yml` lo publican solo en `127.0.0.1`. Si el proxy está en otro equipo o en
  otro contenedor, cambia `BLOCKTICS_BIND_ADDRESS` y limita el puerto con el firewall a ese proxy.

### Buscadores y redes

El core publica `/robots.txt`, `/sitemap.xml` y las etiquetas canonical y Open Graph con el dominio con el que se entra. Si
el portal responde en varios (con y sin `www`, por ejemplo), define cuál es el principal:

```bash
BLOCKTICS_PUBLIC_URL=https://www.tu-dominio.com
```

### Passkeys (opcional)

Permiten entrar al panel con huella, rostro o PIN (RULE-AUTH-009). Para activarlas, define el dominio del panel en el
`.env` y ejecuta `up -d`:

```bash
BLOCKTICS_PASSKEYS_RP_ID=panel.tu-dominio.com
```

- Requiere HTTPS. Si se entra por un subdominio u otro puerto, añade sus orígenes a `BLOCKTICS_PASSKEYS_ORIGINS`.
- **Elige un dominio definitivo:** al cambiarlo dejan de funcionar las passkeys registradas.
- Cada usuario añade las suyas desde **Mi perfil**.

### Réplicas

`blocktics-core` corre con **una sola réplica** (`APP_REPLICAS=1`). Con más de una:

- Las sesiones del panel viven en la memoria de cada proceso: el usuario saldría a `/login` al cambiar de réplica.
- Las notificaciones en vivo (SSE) solo llegan a quien esté conectado a la réplica que las emite.
- Las tareas programadas, como el respaldo automático, se ejecutan una vez por réplica.
- Los permisos tardan hasta 60 s en verse en las demás réplicas (ADR-0057) y las visitas se cuentan de más (ADR-0058).
- Las imágenes necesitan almacenamiento de objetos compartido (ADR-0056).

Un balanceador con sesiones fijas solo resuelve el primer punto. Para más carga, dar más CPU y memoria al contenedor.
El frontend es server-side (Thymeleaf) y se sirve desde el propio `blocktics-core`.

---

## Comandos útiles

```bash
# Ver logs en tiempo real
docker compose -f docker-compose.dev.yml logs -f

# Reiniciar un servicio
docker compose -f docker-compose.dev.yml restart opensearch

# Eliminar volúmenes (reset total)
docker compose -f docker-compose.dev.yml down -v

# Health check manual
curl http://localhost:8081/actuator/health
curl http://localhost:9200/_cluster/health
```

---

## Arquitectura de red

```
Desarrollo:
  [blocktics-core :8081] → [postgres :5432]
                           → [redis :6379]
                           → [opensearch :9200] (opcional)

Producción:
  [nginx/LB] → [blocktics-core] → [postgres]
                                  → [redis]
```
