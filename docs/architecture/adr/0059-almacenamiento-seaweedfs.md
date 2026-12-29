# ADR-0059: Almacenamiento Unificado de Documentos, Imágenes y Videos con SeaweedFS (S3)

## Estado

Aceptado (actualiza el backend S3 por defecto de ADR-0035)

## Fecha

2026-12-16

## Contexto

En ADR-0035 se contemplaba almacenamiento objeto (MinIO) o filesystem local, pero en la práctica `app-cms` guardaba documentos e imágenes directamente en disco (`blocktics.media.dir`) y los servía con un `ResourceHandler` de Spring sobre `file://`. Además:

1. No existía un contrato de plataforma (`MediaStorage`) en `sdk:blocktics-sdk`, por lo que proyectos y plugins como `bt-commerce` tuvieron que implementar su propio cliente S3/SigV4 y configuración de SeaweedFS por separado.
2. MinIO ha endurecido su licenciamiento y modelo de distribución comunitaria, mientras que **SeaweedFS** (`chrislusf/seaweedfs:4.58`) es licencia **Apache 2.0**, liviano, sin servicios externos, y ya fue validado en producción en esos dos proyectos.
3. La biblioteca de Documentos y Multimedia solo soportaba imágenes (`IMAGE`) y documentos (`DOCUMENT`), faltando soporte nativo de **videos** (`VIDEO`) con streaming parcial HTTP `Range` (`206 Partial Content`).

## Decisión

1. **SeaweedFS como almacenamiento preferido de BlockTics** para todo archivo binario (documentos, imágenes y videos), ejecutándose como contenedor interno (`chrislusf/seaweedfs:4.58`, sin puertos publicados) en `docker-compose.yml`, `infrastructure/docker/compose/docker-compose.dev.yml` y `sdk/workspace-template/docker-compose.yml`.
2. **Contrato de plataforma en el SDK (`io.blocktics.platform.storage.MediaStorage`)**:
   - Operaciones: `put`, `get`, `getRange`, `exists`, `delete`, `kind`, `enabled`.
   - Disponible como bean Spring para cualquier app interna (`app-cms`) y plugin externo (`bt-commerce`, etc.).
3. **Implementación sin dependencias externas en `platform:blocktics-core` (`io.blocktics.core.storage`)**:
   - `S3MediaStorage` + `SigV4` usando únicamente `java.net.http.HttpClient` y `javax.crypto.Mac` (path-style S3, creación automática de bucket, soporte de `Range` y `HEAD`).
   - `DiskMediaStorage` como respaldo local cuando se ejecuta fuera de Docker sin S3 configurado.
   - `MediaStorageConfig` controlado por `BLOCKTICS_MEDIA_STORAGE` (`auto` | `s3` | `disk` | `none`): en modo `auto` usa `s3` si `BLOCKTICS_MEDIA_S3_ENDPOINT` está definido y cae a `disk` en desarrollo local sin contenedores; en Docker Compose se fuerza `s3` apuntando a `http://seaweedfs:8333`.
4. **Soporte completo de Documentos, Imágenes y Videos en `app-cms`**:
   - `CmsMedia.MediaType`: `IMAGE`, `DOCUMENT`, `VIDEO`.
   - Validación por firma binaria (magic bytes):
     - Imágenes (hasta 10 MB): JPG, PNG, GIF, WebP (SVG excluido por seguridad XSS).
     - Documentos (hasta 25 MB): PDF, DOCX, XLSX, PPTX, ZIP, CSV, TXT.
     - Videos (hasta 100 MB): MP4 (`ftyp`), MOV (`ftypqt`), WebM (EBML), OGV (`OggS`).
   - `CmsMediaPublicController` reemplaza `CmsMediaWebConfig` y sirve `/cms/media/{instanceId}/{year}/{month}/{file}` directamente desde `MediaStorage` con soporte HTTP `Range` (`206 Partial Content`) para reproducción fluida de videos y control de acceso por archivo (`V47__Cms_media_visibility.sql`):
     - `PUBLIC`: sin sesión, `Cache-Control: public, max-age=31536000, immutable`, `ETag`/`304`.
     - `AUTHENTICATED`: exige sesión válida en la misma `instance_id` (`401` anónimo, `404` otra instancia), `Cache-Control: private, no-store`.
     - `RESTRICTED`: exige permiso específico vía `AccessService.can(perm, siteId)` (por defecto `cms:media:manage`, `403` si no autorizado), `Cache-Control: private, no-store`.
5. **Operación y respaldos**:
   - `scripts/create-seaweedfs-credentials.py`: genera `secrets/seaweedfs-s3.json` y `secrets/media-s3-secret-key` sin imprimir secretos.
   - `scripts/backup-seaweedfs.py`: respalda y restaura el volumen Docker de SeaweedFS de forma consistente.

## Variables de entorno

```bash
BLOCKTICS_MEDIA_STORAGE=s3                              # s3 | disk | auto | none
BLOCKTICS_MEDIA_S3_ENDPOINT=http://seaweedfs:8333
BLOCKTICS_MEDIA_S3_BUCKET=blocktics-media
BLOCKTICS_MEDIA_S3_REGION=us-east-1
BLOCKTICS_MEDIA_S3_ACCESS_KEY=blocktics-media
BLOCKTICS_MEDIA_S3_SECRET_KEY_FILE=/app/secrets/media-s3-secret-key
```

## Consecuencias

### Positivas
- Un solo almacenamiento S3 (SeaweedFS, Apache 2.0) unificado para CMS y plugins externos.
- Cero dependencias de SDK externos (ni AWS SDK ni MinIO SDK en el fat JAR).
- Streaming real de videos (`206 Partial Content`) sin exponer el puerto de SeaweedFS.
- Compatibilidad transparente con cualquier otro S3 (Garage, MinIO, Cloudflare R2, AWS S3) cambiando solo variables de entorno.
- Respaldo automático en disco local al desarrollar sin Docker (`auto`).

### Negativas
- El respaldo de PostgreSQL no incluye los binarios: debe acompañarse de `scripts/backup-seaweedfs.py`.
- En workspaces existentes con archivos previos en `/app/media`, se requiere migrar los archivos al bucket de SeaweedFS o mantener `BLOCKTICS_MEDIA_STORAGE=disk` hasta migrarlos.
