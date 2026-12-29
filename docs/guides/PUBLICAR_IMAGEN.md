# Publicar la imagen `blocktics/core`

La imagen se distribuye por un registro de contenedores, no por git. La construye y publica
[`publish-image.yml`](../../.github/workflows/publish-image.yml) en GitHub Actions al subir una etiqueta `vX.Y.Z`. Mientras la
variable `PUBLISH_IMAGE` no sea `true`, el flujo prueba y construye, pero no publica.

## Una sola vez

1. **Código fuente:** el core es LGPL v3 o posterior ([`LICENSE`](../../LICENSE)). Antes de publicar la imagen, publica también el
   código de esa versión: sin él, quien la reciba no puede redistribuirla cumpliendo la licencia.
2. **Docker Hub:** crea el espacio de nombres `blocktics`, el repositorio `core` y un token de acceso con permiso de lectura y
   escritura.
3. **GitHub → Settings → Secrets and variables → Actions:**

   | Tipo | Nombre | Valor |
   |---|---|---|
   | Secret | `DOCKERHUB_USERNAME` | Usuario dueño del token |
   | Secret | `DOCKERHUB_TOKEN` | El token |
   | Variable | `DOCKERHUB_IMAGE` | `blocktics/core` |
   | Variable | `GHCR_IMAGE` | Opcional: `ghcr.io/<cuenta-en-minúsculas>/core` |
   | Variable | `PUBLISH_IMAGE` | `true` cuando quieras publicar |

   En GHCR el paquete nace privado: hazlo público en su configuración después de la primera publicación.

## Cada versión

1. Ensayo: en Actions → *Publish image* → *Run workflow*. Nunca publica. GitHub solo muestra ese botón si el flujo ya está en la
   rama por defecto.
2. Fusiona la versión en `main` y etiqueta ese commit:
   ```bash
   git tag -a v2.0.0 -m "BlockTics 2.0.0"
   git push origin v2.0.0
   ```
3. El flujo ejecuta la suite completa, arranca un workspace nuevo con la imagen y publica `2.0.0`, `2.0`, `2` y `latest` para
   `amd64` y `arm64`.

Una versión publicada no se reemplaza: si algo falla, se publica la siguiente. En producción usa la versión exacta, no `latest`.

## Probarla en tu equipo

```bash
./gradlew :platform:blocktics-core:bootJar -x test
docker build -f infrastructure/docker/core/Dockerfile.runtime -t blocktics/core:prueba .
bash scripts/ci/smoke-image.sh blocktics/core:prueba
```

## Licencias de terceros

`bootJar` genera `THIRD-PARTY.txt` con las licencias de las librerías y lo incluye en el JAR y en la imagen (`/app/licenses`). Si una
dependencia nueva no trae la suya, la compilación se detiene hasta que se asigne en
[`licenses.properties`](../../platform/blocktics-core/licenses/README.md). Antes de asignarla, comprueba que sea compatible con la LGPL v3.

## Qué no puede ir en la imagen

Nombres, dominios o datos de clientes, claves y archivos `.env`. Lo específico de cada proyecto va en su workspace
([estándar](./WORKSPACE_STANDARD.md)).

## Pendiente para que terceros creen plugins

`blocktics-sdk` aún no está en un repositorio Maven público: hoy hay que compilarlo con `publishToMavenLocal`.
