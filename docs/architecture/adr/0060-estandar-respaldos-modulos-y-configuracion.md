# ADR-0060 — Estándar de Respaldos de Configuraciones del Panel y Datos de Módulos

**Estado:** Aceptado (supersede ADR-0021 y ADR-0022 en el alcance de aplicación y módulos; complementa ADR-0057 y ADR-0059)
**Fecha:** 2026-12-19

---

## Contexto

BlockTics ha evolucionado hacia un **Modular Monolith** multi-tenant donde el estado relevante de una instalación se distribuye entre:

1. **Configuraciones realizadas desde el panel de administración**:
   - Ajustes en cascada por instancia y sitio (`platform_module_settings`, V46) y textos/copys (`platform_message_overrides`, V46).
   - Configuraciones multi-nivel (`configurations`, V2), instalaciones de apps (`app_installations`, V12), roles y permisos (`roles`, `permissions`, `role_permissions`, V42).
   - Apariencia/tema del sitio (`sites.config.theme`), menús, estructuras, plantillas y tableros.
2. **Registros operativos de módulos y apps**:
   - Módulos de plataforma (`module-objects`, `module-users`, `module-notifications`, etc.).
   - Apps integradas (`app-cms`, `app-workflows`, `app-catalog`, `app-feedback`, `app-gamification`, `app-ai-assistant`).
   - **Plugins externos hot-deploy** (por ejemplo, `bt-commerce`), que definen sus propias tablas y configuraciones.
3. **Archivos binarios multimedia**:
   - Imágenes, documentos y videos almacenados en SeaweedFS (S3) o disco vía `MediaStorage` (ADR-0059).

Los mecanismos previos no cubren las necesidades operativas ni de seguridad actuales:
- **ADR-0022 (`pg_dump`)** nunca se implementó como módulo y produce volcados acoplados al motor/versión de PostgreSQL, sin aislamiento por `instance_id`/`site_id`, exponiendo tablas sensibles (hashes de contraseñas, tokens, sesiones) y sin forma segura de descargarlos desde el panel.
- **`scripts/backup-seaweedfs.py`** respalda únicamente el volumen de infraestructura de SeaweedFS, pero requiere acceso SSH/Docker al servidor.
- **No existe un contrato estándar** que obligue o permita a cada módulo (interno o plugin externo) declarar qué configuraciones y registros respaldar.

Se requiere un **estándar único, seguro, portable y extensible** para respaldar configuraciones del panel y registros de módulos, mantenerlos resguardados de forma segura y descargarlos fácilmente desde el panel de administración.

---

## Decisión

Se establece el **Estándar de Respaldos de BlockTics (`.btbak` / `.btbak.enc`)**, implementado mediante un contrato SPI en `sdk:blocktics-sdk` y un módulo dedicado `modules/module-backup`.

### 1. Contrato SPI en `sdk:blocktics-sdk` (`BackupContribution`)

Siguiendo el mismo patrón de descubrimiento por beans Spring que `PermissionContribution` (ADR-0057) y `SiteInitializerHandler`, todo módulo de plataforma, app interna o plugin externo declara sus respaldos implementando `BackupContribution` en el paquete `io.blocktics.platform.backup`:

```java
package io.blocktics.platform.backup;

public interface BackupContribution {

    /** Metadatos del contribuidor: id de módulo, versión de esquema, orden y categorías. */
    BackupDescriptor descriptor();

    /** Exporta configuraciones del panel/definiciones del módulo (JSON estructurado). */
    default void exportConfig(BackupContext ctx, BackupWriter writer) {}

    /** Exporta registros operativos del módulo (NDJSON en streaming). */
    default void exportData(BackupContext ctx, BackupWriter writer) {}

    /** Retorna referencias a objetos en MediaStorage asociados al alcance (opcional). */
    default List<BackupMediaRef> exportMediaRefs(BackupContext ctx) {
        return List.of();
    }

    /** Fase 2: Valida (dry-run) o restaura configuraciones desde un paquete verificado. */
    default RestoreReport restoreConfig(RestoreContext ctx, BackupReader reader) {
        return RestoreReport.unsupported(descriptor().moduleId());
    }

    /** Fase 2: Valida (dry-run) o restaura registros operativos desde un paquete verificado. */
    default RestoreReport restoreData(RestoreContext ctx, BackupReader reader) {
        return RestoreReport.unsupported(descriptor().moduleId());
    }
}
```

#### Tipos de soporte del contrato

```java
public record BackupDescriptor(
    String moduleId,                 // Ej: "platform-core", "app-cms", "module-objects", "bt-commerce"
    String label,                    // Nombre legible en el panel: "CMS", "Objetos Dinámicos"
    String schemaVersion,            // Semver del formato de exportación del módulo, ej: "1.0.0"
    int order,                       // Orden determinístico de export/restore (10..39 core, 40..99 plataforma, 100+ apps/plugins)
    Set<BackupScope> scopes,         // INSTANCE, SITE
    Set<BackupCategory> categories   // CONFIG, DATA, MEDIA
) {}

public enum BackupScope { INSTANCE, SITE }
public enum BackupCategory { CONFIG, DATA, MEDIA }
```

- **`BackupContext`** entrega siempre `instanceId` (obligatorio), `siteId` (opcional cuando `scope == SITE`), `categories`, `includeMedia`, `maxMediaBytes`, `exportedAt` y `actorId`.
- **`BackupWriter` / `BackupReader`** operan en **streaming**:
  - `writeJson(String relativePath, Object value)` para configuraciones.
  - `openNdjson(String relativePath)` → `NdjsonRecordWriter` para escribir registros uno a uno sin cargar grandes volúmenes en memoria.

#### Cobertura obligatoria y orden de ejecución

| Orden | `moduleId` | `CONFIG` (Panel / Definiciones) | `DATA` (Registros) |
|---|---|---|---|
| 10 | `platform-core` | `platform_module_settings`, `platform_message_overrides`, `configurations`, `app_installations`, metadatos de instancia | — |
| 20 | `module-permissions` | `roles`, `permissions` (dinámicos/declarados), `role_permissions` | — |
| 30 | `module-users` | Políticas no secretas de usuario | Perfiles no sensibles y asignación de roles (`user_roles`, `user_site_roles`) — **sin credenciales ni MFA** |
| 50 | `module-objects` | `object_definitions` (esquemas, vistas admin) | `object_entries` (registros dinámicos) |
| 60 | `app-cms` | Sitios (`sites`, `config.theme`), menús, estructuras, plantillas de contenido/visualización/página, componentes, tableros | Páginas, contenidos, traducciones, formularios, envíos, metadatos `cms_media` |
| 70 | `app-workflows` | Definiciones de flujos y políticas de acceso | Ejecuciones/instancias de flujo |
| 80+ | Resto de apps y plugins | Ajustes y definiciones propias (`app-catalog`, `app-feedback`, `app-gamification`, `app-ai-assistant`, plugins externos) | Registros de negocio propios |

> **Regla de cobertura mínima:** `platform-core` captura automáticamente todo ajuste guardado mediante `ModuleSettingsService` (`platform_module_settings`), `MessageOverrideService` (`platform_message_overrides`) y `configurations`. Ninguna configuración del panel queda desprotegida aunque un módulo nuevo aún no haya implementado su `BackupContribution` de registros.

---

### 2. Formato estándar del paquete (`.btbak` y `.btbak.enc`)

Un respaldo lógico (`.btbak`) es un archivo **ZIP determinístico** (UTF-8, entradas ordenadas lexicográficamente, timestamps normalizados) que, al cifrarse, se envuelve en el contenedor autenticado **`.btbak.enc`**.

```text
backup-<instanceSlug>-<scope>-<yyyyMMdd-HHmmssZ>.btbak
├── manifest.json                 # Metadatos globales, módulos, conteos, advertencias y SHA-256
├── checksums.sha256              # Índice estándar sha256sum de todos los archivos internos
├── platform/
│   ├── instance.json             # Metadatos seguros de instancia/sitio
│   ├── module-settings.json      # platform_module_settings
│   ├── message-overrides.json    # platform_message_overrides
│   ├── configurations.json       # configurations
│   ├── app-installations.json    # app_installations
│   └── roles-permissions.json    # roles, permisos y asignaciones
├── modules/
│   ├── module-objects/
│   │   ├── config.json           # object_definitions
│   │   └── data.ndjson           # object_entries (1 JSON por línea)
│   ├── app-cms/
│   │   ├── config.json           # sitios, temas, menús, estructuras, plantillas, tableros
│   │   ├── pages.ndjson
│   │   ├── contents.ndjson
│   │   └── media-metadata.ndjson # siempre incluido (metadatos + llaves S3)
│   └── <moduleId>/
│       ├── config.json
│       └── data.ndjson
└── media/                        # OPCIONAL: solo si includeMedia = true y dentro del límite
    └── <instanceId>/<yyyy>/<MM>/<uuid>.<ext>
```

#### Esquema de `manifest.json`

```json
{
  "formatVersion": "1.0",
  "blockticsVersion": "1.0.0",
  "snapshotId": "uuid",
  "createdAt": "2026-12-19T17:00:00Z",
  "scope": "INSTANCE",
  "instanceId": "uuid",
  "siteId": null,
  "categories": ["CONFIG", "DATA"],
  "includeMedia": false,
  "modules": [
    {
      "moduleId": "app-cms",
      "schemaVersion": "1.0.0",
      "configFiles": ["modules/app-cms/config.json"],
      "dataFiles": ["modules/app-cms/pages.ndjson", "modules/app-cms/contents.ndjson"],
      "recordCount": 428
    }
  ],
  "warnings": [
    "platform-core: 2 claves marcadas como secretas fueron redactadas (__REDACTED__)"
  ],
  "files": [
    {
      "path": "platform/module-settings.json",
      "sizeBytes": 1842,
      "sha256": "..."
    }
  ]
}
```

---

### 3. Seguridad por diseño

#### 3.1 Cifrado autenticado del paquete (`.btbak.enc`)

Todo respaldo almacenado o descargado se cifra con **AES-256-GCM** usando criptografía nativa del JDK 25 (`javax.crypto`), sin dependencias externas:

- **Formato binario del contenedor `.btbak.enc`**:
  1. `magic` (4 bytes): `BTBK`
  2. `version` (1 byte): `0x01`
  3. `kdfId` (1 byte): `0x01` = `PBKDF2WithHmacSHA256` (600,000 iteraciones, clave de 256 bits)
  4. `keyMode` (1 byte): `0x01` = passphrase de descarga/manual; `0x02` = llave de respaldo de instancia
  5. `salt` (16 bytes aleatorios con `SecureRandom`)
  6. `iv` (12 bytes aleatorios con `SecureRandom`)
  7. `ciphertext || authTag` (AES-256-GCM, tag de 128 bits, con los primeros 35 bytes de cabecera como **AAD** para autenticar los parámetros criptográficos).
- **Reglas de llaves**:
  - **Descarga manual con passphrase**: el administrador introduce una passphrase (mínimo 12 caracteres) al generar o descargar el respaldo. La passphrase se procesa en memoria y **nunca** se persiste en base de datos, sesiones ni logs.
  - **Respaldos programados**: se cifran con la llave maestra de respaldos cargada desde archivo/secreto de entorno (`BLOCKTICS_BACKUP_KEY_FILE`), nunca almacenada en PostgreSQL. Al descargar un respaldo programado desde el panel, el servidor puede re-envolverlo bajo una passphrase elegida por el operador o entregarlo cifrado con la llave de respaldo verificada.
- **Verificación de integridad**: el SHA-256 del `.btbak.enc` se registra en `backup_snapshots.checksum_sha256` y se muestra en el panel para verificación tras la descarga.

#### 3.2 Política de cero secretos en claro (Exclusión y Redacción)

Es una regla inviolable de este estándar que **ningún respaldo de aplicación contenga credenciales utilizables**:

- **Excluidos completamente**:
  - `users.password_hash` y cualquier historial de contraseñas.
  - Secretos TOTP/MFA y backup codes (`user_mfa_*`).
  - Sesiones activas, JWTs, refresh tokens y `personal_api_tokens`.
  - Llaves privadas criptográficas (`key_vault`, llaves JWKS privadas).
  - Credenciales de infraestructura (PostgreSQL, Redis, SeaweedFS S3).
- **Redactados en configuraciones**:
  - Cualquier ajuste en `platform_module_settings` o `configurations` cuya definición (`SettingDefinition`) esté marcada como sensible o cuya clave coincida con patrones sensibles (`*secret*`, `*password*`, `*token*`, `*api_key*`, `*private_key*`) se exporta con valor `"__REDACTED__"` y genera una entrada en `manifest.warnings`.

#### 3.3 Aislamiento multi-tenant y control de acceso (ADR-0057)

- Todo `BackupContribution` filtra estrictamente por `ctx.instanceId()` (y `ctx.siteId()` cuando aplique).
- `module-backup` valida antes de ejecutar que `siteId` pertenece a `instanceId` y que el actor tiene permiso efectivo vía `AccessService.can(...)`.
- Permisos declarados vía `PermissionContribution` (alcance `INSTANCE`, con soporte `SITE` en lectura/creación/descarga cuando se limita a un sitio):

| Permiso | Descripción |
|---|---|
| `backup:snapshots:read` | Ver listado de respaldos, metadatos, checksums y auditoría |
| `backup:snapshots:create` | Generar respaldos manuales |
| `backup:snapshots:download` | Descargar archivos `.btbak.enc` |
| `backup:snapshots:delete` | Eliminar respaldos almacenados |
| `backup:snapshots:restore` | Ejecutar simulación (`dry-run`) y restauración (Fase 2) |
| `backup:config:manage` | Configurar programación automática y política de retención |

- **Auditoría obligatoria**: cada creación, fallo, descarga, eliminación o restauración se registra en `backup_audit_events` (actor, acción, `snapshot_id`, `instance_id`, `site_id`, alcance, resultado, IP anonimizada/hash, timestamp). Cero PII ni secretos en logs de aplicación.

#### 3.4 Endurecimiento de restauración (Fase 2)

- Validación obligatoria de cabecera AAD + tag GCM + `checksums.sha256` antes de leer cualquier dato.
- Protección contra **Zip Slip** (rechazo de rutas absolutas o con `..`) y **Zip Bomb** (límites máximos de ratio de compresión, número de entradas y bytes descomprimidos).
- **Dry-run obligatorio** antes de aplicar cambios reales, mostrando reporte de elementos a crear/actualizar, conflictos y advertencias de campos redactados.
- Creación automática de un **snapshot de seguridad previo** antes de ejecutar cualquier restauración destructiva.

---

### 4. Almacenamiento retenido, medios y programación

- **Almacenamiento privado S3**: `module-backup` almacena los snapshots retenidos en un destino S3 privado (SeaweedFS o S3 externo compatible como R2/AWS S3) usando `MediaStorage` (o un cliente S3 dedicado cuando `BLOCKTICS_BACKUP_S3_BUCKET` apunte a un bucket separado), bajo la ruta `backups/{instanceId}/{yyyy}/{MM}/{snapshotId}.btbak.enc`.
  - **Prohibición**: ningún respaldo puede guardarse bajo rutas públicas ni servirse mediante `CmsMediaPublicController`.
- **Manejo de archivos multimedia (SeaweedFS)**:
  - Por defecto (`includeMedia = false`), el respaldo incluye `media-metadata.ndjson` (metadatos, visibilidad y clave S3) para mantener paquetes ligeros y rápidos; los volúmenes binarios completos se respaldan a nivel infraestructura con [scripts/backup-seaweedfs.py](../../../scripts/backup-seaweedfs.py).
  - De forma opcional (`includeMedia = true`), el operador puede marcar **"Incluir medios"** en el panel para empaquetar los binarios referenciados dentro del alcance seleccionado, sujeto a un límite configurable (`blocktics.backup.max-media-bytes`, por defecto `250 MB`).
- **Retención programada**: configurable por instancia desde el panel (por defecto: `7` diarios, `4` semanales, `3` mensuales). Un job `@Scheduled` en `module-backup` ejecuta respaldos automáticos y purga snapshots vencidos tanto de S3 como de `backup_snapshots`.

---

### 5. Descarga fácil y segura desde el Panel Admin

Se incorpora la sección **Panel de Control → Respaldos** (`/admin/backups`), construida con **Thymeleaf + HTMX + Alpine.js** (ADR-0051):

1. **Crear respaldo bajo demanda**:
   - Selector de alcance: **Instancia completa** o **Sitio específico**.
   - Selector de contenido: **Configuraciones del panel**, **Registros de módulos** (con checklist por módulo registrado), y checkbox opcional **Incluir medios**.
   - Campo de **passphrase de cifrado** (con indicador de fortaleza, mínimo 12 caracteres) para descarga directa, o selección de almacenamiento retenido con llave de instancia.
2. **Ejecución asíncrona y seguimiento en vivo**:
   - La generación corre en un ejecutor dedicado en segundo plano; la tabla se actualiza vía HTMX (`hx-trigger="every 3s"` mientras haya trabajos `IN_PROGRESS`) sin bloquear la petición HTTP.
3. **Descarga segura**:
   - Endpoint `GET /admin/backups/{snapshotId}/download` protegido por `@PreAuthorize("@access.can('backup:snapshots:download', ...)")` + validación de `instance_id`.
   - Entrega por streaming directo desde almacenamiento privado con cabeceras:
     - `Content-Disposition: attachment; filename="backup-...btbak.enc"`
     - `Cache-Control: no-store, no-cache, must-revalidate`
     - `X-Content-Type-Options: nosniff`
   - Botón para copiar el `SHA-256` del archivo en el panel y verificar integridad local.
4. **Utilitario CLI de verificación y descifrado offline**:
   - Script `scripts/decrypt-backup.py` (o subcomando Java) documentado para verificar SHA-256 y descifrar un `.btbak.enc` localmente con su passphrase en escenarios de recuperación ante desastres sin depender del servidor.

---

### 6. Modelo de datos de `module-backup`

Migración Flyway propuesta (`V51__Backup_module_schema.sql`):

- `backup_snapshots`: `id`, `instance_id`, `site_id`, `scope`, `categories` (TEXT[]/JSONB), `modules` (JSONB), `include_media`, `status` (`PENDING`, `IN_PROGRESS`, `COMPLETED`, `FAILED`, `EXPIRED`), `storage_key`, `key_mode`, `file_size_bytes`, `checksum_sha256`, `warnings_json`, `error_message`, `created_by`, `created_at`, `completed_at`, `expires_at`.
- `backup_policies`: `id`, `instance_id` (unique), `enabled`, `cron_expression`, `include_data`, `include_media`, `retain_daily`, `retain_weekly`, `retain_monthly`, `updated_by`, `updated_at`.
- `backup_audit_events`: `id`, `instance_id`, `snapshot_id`, `actor_id`, `action` (`CREATE`, `DOWNLOAD`, `DELETE`, `DRY_RUN`, `RESTORE`, `POLICY_UPDATE`), `status`, `details_json`, `ip_hash`, `created_at`.

---

### 7. Plan de implementación por fases

- **Fase 1 — Estándar, respaldo programado y descarga segura**:
  1. Agregar contrato `io.blocktics.platform.backup.*` en `sdk:blocktics-sdk`.
  2. Crear migración `V51__Backup_module_schema.sql` y módulo `modules/module-backup` (cifrado AES-256-GCM, streaming ZIP/NDJSON, almacenamiento S3 privado, scheduler de retención y auditoría).
  3. Implementar contribuidores base: `platform-core`, `module-permissions`, `module-users` (sin secretos), `module-objects`, `app-cms`, `app-workflows` y `app-catalog`.
  4. Crear UI **Panel de Control → Respaldos** (`/admin/backups`) y utilitario offline `scripts/decrypt-backup.py`.
- **Fase 2 — Restauración guiada y Dry-Run**:
  1. Implementar `restoreConfig` y `restoreData` en cada `BackupContribution` con soporte de remapeo de IDs/idempotencia.
     Implementado con `RestoreTables` y `RestoreIdMap` (SDK): primero la configuración de todos los módulos y después los registros.
  2. Agregar flujo de carga segura + validación Zip Slip/Zip Bomb + reporte `dry-run` en el panel.
  3. Ejecutar snapshot automático de seguridad previo a toda restauración.

---

### 8. Checklist estándar para nuevos módulos y plugins

Todo módulo o app nueva desarrollada para BlockTics (interna o plugin hot-deploy) debe cumplir:

1. Si almacena configuración en `ModuleSettingsService` o `MessageOverrideService`, marcar explícitamente los ajustes sensibles como secretos para su redacción automática.
2. Si crea tablas propias de configuración o registros de negocio, implementar un bean `@Component` de `BackupContribution`.
3. Garantizar filtrado estricto por `ctx.instanceId()` (y `ctx.siteId()` si declara `BackupScope.SITE`).
4. Versionar `schemaVersion` ante cambios incompatibles de estructura exportada.
5. Incluir al menos un test unitario verificando: aislamiento multi-tenant, ausencia de secretos en la salida y formato válido JSON/NDJSON.

---

## Consecuencias

### Positivas
- **Cobertura extensible**: cualquier módulo futuro o plugin externo se integra automáticamente al panel de respaldos implementando `BackupContribution`.
- **Seguridad verificable**: cifrado AES-256-GCM autenticado, cero secretos en claro, permisos granulares (ADR-0057) y auditoría completa de descargas.
- **Portabilidad y escala**: JSON + NDJSON en streaming, independiente de la versión de PostgreSQL y apto para instancias con miles de registros.
- **Descarga simple para operadores**: sin requerir SSH, acceso a contenedores ni dumps manuales.

### Negativas / Trade-offs
- **Responsabilidad distribuida**: cada módulo con tablas propias debe mantener su `BackupContribution` actualizado al agregar entidades o columnas.
- **Reconfiguración de secretos tras restore**: al excluir credenciales por seguridad, una restauración en un entorno limpio requerirá volver a ingresar claves externas (SMTP, APIs, webhooks), guiada por `manifest.warnings`.
- **Límite de medios en descarga web**: los respaldos con bibliotecas multimedia muy grandes seguirán apoyándose en [scripts/backup-seaweedfs.py](../../../scripts/backup-seaweedfs.py) para los binarios completos.
