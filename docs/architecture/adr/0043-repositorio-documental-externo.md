# ADR-0043: Repositorio Documental Externo (Opcional)

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita un sistema de almacenamiento de archivos configurable que permita al administrador elegir dónde almacenar los archivos subidos desde el sistema. El administrador debe poder configurar desde el panel de administración:

1. **Filesystem (Local)**: Almacenamiento en sistema de archivos local
2. **DBStore/Object Storage (MinIO)**: Almacenamiento en almacenamiento objeto (MinIO)
3. **Repositorio documental externo (Opcional)**: Para clientes que requieren integración con sistemas documentales empresariales existentes (Alfresco, SharePoint, etc.)

El cliente debe poder configurar y gestionar la conexión a un repositorio documental externo desde el panel de administración de BlockTics, si lo requiere. La configuración debe estar en el mismo panel donde se configura el almacenamiento de archivos.

## Decisión

Implementar **sistema de almacenamiento de archivos configurable** que permite al administrador elegir entre Filesystem local, DBStore/Object Storage (MinIO), o repositorio documental externo, todo configurable desde un único panel de administración.

### Arquitectura del Sistema Híbrido

```
┌─────────────────────────────────────────────────────────┐
│          Sistema Interno de BlockTics                    │
│  ┌─────────────────┐  ┌─────────────────┐              │
│  │  Filesystem     │  │  DBStore        │              │
│  │  (Git)          │  │  (PostgreSQL)   │              │
│  └─────────────────┘  └─────────────────┘              │
└──────────────────────┬──────────────────────────────────┘
                       │
                       ▼
┌─────────────────────────────────────────────────────────┐
│          Repositorio Documental Externo (Opcional)      │
│  ┌────────────────────────────────────────────────────┐ │
│  │  Configuración desde Panel de Administración       │ │
│  │  - Tipo de repositorio (Alfresco, SharePoint, etc.)│ │
│  │  - Credenciales de conexión                        │ │
│  │  - Sincronización opcional                         │ │
│  └────────────────────────────────────────────────────┘ │
└─────────────────────────────────────────────────────────┘
```

### Componentes del Sistema de Almacenamiento

#### 1. Opciones de Almacenamiento

**Filesystem (Local):**
- Almacenamiento en sistema de archivos del servidor
- Configuración de ruta de almacenamiento
- Acceso directo a archivos
- Sin dependencias externas

**DBStore/Object Storage (MinIO):**
- Almacenamiento en MinIO (S3-compatible)
- Escalable y distribuible
- CDN para acceso rápido
- Optimización automática de imágenes

**Repositorio Documental Externo (Opcional):**
- Alfresco, SharePoint, Nuxeo, Mayan, Generic REST
- Integración con sistemas empresariales
- Sincronización opcional
- Configuración por instancia/organización

#### 2. Repositorio Documental Externo (Opcional)

**Tipos Soportados:**
- **Alfresco**: Open source, enterprise-grade
- **SharePoint**: Microsoft (requiere licencia)
- **Nuxeo**: Open source, document management
- **Mayan EDMS**: Open source, simple y ligero
- **Generic REST API**: Para integración con otros sistemas

**Configuración:**
- Configurable desde panel de administración de BlockTics
- Por instancia o por organización
- Credenciales almacenadas de forma segura (encriptadas)
- Sincronización opcional (unidireccional o bidireccional)

### Modelo de Datos

#### Tabla de Configuración de Almacenamiento de Archivos

```sql
CREATE TABLE file_storage_configurations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE,
    organization_id UUID REFERENCES organizations(id) ON DELETE SET NULL,
    site_id UUID REFERENCES sites(id) ON DELETE SET NULL,
    storage_type VARCHAR(50) NOT NULL, -- FILESYSTEM, MINIO, EXTERNAL
    name VARCHAR(255) NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT false, -- Solo una configuración activa por instancia/org/site
    -- Configuración para FILESYSTEM
    filesystem_path VARCHAR(500), -- Ruta en sistema de archivos
    -- Configuración para MINIO
    minio_endpoint VARCHAR(500),
    minio_bucket VARCHAR(100),
    minio_access_key VARCHAR(255), -- Encriptado
    minio_secret_key VARCHAR(255), -- Encriptado
    -- Configuración para EXTERNAL (repositorio documental externo)
    repository_type VARCHAR(50), -- ALFRESCO, SHAREPOINT, NUXEO, MAYAN, GENERIC_REST
    server_url VARCHAR(500),
    username VARCHAR(255),
    password VARCHAR(255), -- Encriptado
    api_key VARCHAR(500), -- Encriptado
    authentication_type VARCHAR(50) DEFAULT 'BASIC', -- BASIC, OAUTH2, API_KEY, TOKEN
    config JSONB, -- Configuración específica según tipo
    connection_status VARCHAR(50) NOT NULL DEFAULT 'NOT_TESTED', -- NOT_TESTED, CONNECTED, DISCONNECTED, ERROR
    connection_tested_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT file_storage_type_check CHECK (storage_type IN ('FILESYSTEM', 'MINIO', 'EXTERNAL')),
    CONSTRAINT file_storage_external_type_check CHECK (
        (storage_type = 'EXTERNAL' AND repository_type IS NOT NULL) OR
        (storage_type != 'EXTERNAL')
    )
);

CREATE INDEX idx_file_storage_instance ON file_storage_configurations(instance_id);
CREATE INDEX idx_file_storage_organization ON file_storage_configurations(organization_id);
CREATE INDEX idx_file_storage_site ON file_storage_configurations(site_id);
CREATE INDEX idx_file_storage_type ON file_storage_configurations(storage_type);
CREATE INDEX idx_file_storage_active ON file_storage_configurations(is_active);
CREATE INDEX idx_file_storage_status ON file_storage_configurations(connection_status);
CREATE INDEX idx_file_storage_config_gin ON file_storage_configurations USING GIN (config);
```

#### Tabla de Configuración de Repositorios Externos (Legacy, mantener para migración)

```sql
CREATE TABLE external_documentation_repositories (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE,
    organization_id UUID REFERENCES organizations(id) ON DELETE SET NULL,
    site_id UUID REFERENCES sites(id) ON DELETE SET NULL,
    name VARCHAR(255) NOT NULL,
    repository_type VARCHAR(50) NOT NULL, -- ALFRESCO, SHAREPOINT, NUXEO, MAYAN, GENERIC_REST
    server_url VARCHAR(500) NOT NULL,
    username VARCHAR(255), -- Para referencia (no almacenar password)
    password VARCHAR(255), -- Encriptado (almacenado en encrypted_fields)
    api_key VARCHAR(500), -- Para APIs (encriptado)
    authentication_type VARCHAR(50) NOT NULL DEFAULT 'BASIC', -- BASIC, OAUTH2, API_KEY, TOKEN
    config JSONB, -- Configuración específica del repositorio
    -- Ejemplo para Alfresco:
    -- {
    --   "repository": "alfresco",
    --   "workspace": "SpacesStore",
    --   "folderPath": "/Sites/blocktics/documentLibrary",
    --   "syncEnabled": true,
    --   "syncDirection": "BIDIRECTIONAL",
    --   "syncInterval": "PT1H"
    -- }
    is_enabled BOOLEAN NOT NULL DEFAULT true,
    is_active BOOLEAN NOT NULL DEFAULT false, -- Activado solo después de verificar conexión
    sync_enabled BOOLEAN NOT NULL DEFAULT false,
    sync_direction VARCHAR(50) NOT NULL DEFAULT 'UNIDIRECTIONAL', -- UNIDIRECTIONAL, BIDIRECTIONAL
    sync_interval VARCHAR(50), -- ISO 8601 duration (PT1H = 1 hora)
    last_sync_at TIMESTAMP,
    last_sync_status VARCHAR(50), -- SUCCESS, FAILED, IN_PROGRESS
    last_sync_error TEXT,
    connection_status VARCHAR(50) NOT NULL DEFAULT 'NOT_TESTED', -- NOT_TESTED, CONNECTED, DISCONNECTED, ERROR
    connection_tested_at TIMESTAMP,
    metadata JSONB,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT external_repos_type_check CHECK (repository_type IN ('ALFRESCO', 'SHAREPOINT', 'NUXEO', 'MAYAN', 'GENERIC_REST')),
    CONSTRAINT external_repos_auth_check CHECK (authentication_type IN ('BASIC', 'OAUTH2', 'API_KEY', 'TOKEN')),
    CONSTRAINT external_repos_sync_direction_check CHECK (sync_direction IN ('UNIDIRECTIONAL', 'BIDIRECTIONAL'))
);

CREATE INDEX idx_external_repos_instance ON external_documentation_repositories(instance_id);
CREATE INDEX idx_external_repos_organization ON external_documentation_repositories(organization_id);
CREATE INDEX idx_external_repos_site ON external_documentation_repositories(site_id);
CREATE INDEX idx_external_repos_type ON external_documentation_repositories(repository_type);
CREATE INDEX idx_external_repos_enabled ON external_documentation_repositories(is_enabled, is_active);
CREATE INDEX idx_external_repos_sync ON external_documentation_repositories(sync_enabled);
CREATE INDEX idx_external_repos_status ON external_documentation_repositories(connection_status);
CREATE INDEX idx_external_repos_config_gin ON external_documentation_repositories USING GIN (config);
```

#### Tabla de Mapeo de Documentos

```sql
CREATE TABLE external_documentation_mappings (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    external_repository_id UUID NOT NULL REFERENCES external_documentation_repositories(id) ON DELETE CASCADE,
    documentation_id UUID REFERENCES documentation(id) ON DELETE SET NULL, -- Referencia a documentación interna
    external_document_id VARCHAR(500) NOT NULL, -- ID del documento en repositorio externo
    external_document_path VARCHAR(1000), -- Ruta del documento en repositorio externo
    sync_direction VARCHAR(50) NOT NULL DEFAULT 'TO_EXTERNAL', -- TO_EXTERNAL, FROM_EXTERNAL, BIDIRECTIONAL
    last_synced_at TIMESTAMP,
    last_sync_status VARCHAR(50), -- SUCCESS, FAILED, IN_PROGRESS
    last_sync_error TEXT,
    metadata JSONB,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    CONSTRAINT external_mappings_unique UNIQUE (external_repository_id, external_document_id)
);

CREATE INDEX idx_external_mappings_repository ON external_documentation_mappings(external_repository_id);
CREATE INDEX idx_external_mappings_documentation ON external_documentation_mappings(documentation_id);
CREATE INDEX idx_external_mappings_external_id ON external_documentation_mappings(external_document_id);
CREATE INDEX idx_external_mappings_sync_status ON external_documentation_mappings(last_sync_status);
```

### Panel de Administración

#### Panel de Configuración de Almacenamiento de Archivos

**Interfaz Web:**
```html
<!-- Panel de configuración de almacenamiento -->
<div id="file-storage-config-panel">
    <h2>Configuración de Almacenamiento de Archivos</h2>
    
    <!-- Selector de Tipo de Almacenamiento -->
    <div class="form-group">
        <label>Tipo de Almacenamiento</label>
        <select id="storage-type" onchange="showStorageConfig()">
            <option value="FILESYSTEM">Filesystem (Local)</option>
            <option value="MINIO">Object Storage (MinIO)</option>
            <option value="EXTERNAL">Repositorio Documental Externo</option>
        </select>
    </div>
    
    <!-- Configuración para FILESYSTEM -->
    <div id="filesystem-config" class="storage-config" style="display: none;">
        <div class="form-group">
            <label>Ruta de Almacenamiento</label>
            <input type="text" name="filesystem_path" placeholder="/var/blocktics/files" />
            <small>Ruta absoluta en el sistema de archivos del servidor</small>
        </div>
    </div>
    
    <!-- Configuración para MINIO -->
    <div id="minio-config" class="storage-config" style="display: none;">
        <div class="form-group">
            <label>Endpoint de MinIO</label>
            <input type="url" name="minio_endpoint" placeholder="http://minio:9000" />
        </div>
        <div class="form-group">
            <label>Bucket</label>
            <input type="text" name="minio_bucket" placeholder="blocktics-files" />
        </div>
        <div class="form-group">
            <label>Access Key</label>
            <input type="text" name="minio_access_key" />
        </div>
        <div class="form-group">
            <label>Secret Key</label>
            <input type="password" name="minio_secret_key" />
        </div>
    </div>
    
    <!-- Configuración para EXTERNAL -->
    <div id="external-config" class="storage-config" style="display: none;">
        <!-- Formulario de configuración de repositorio externo -->
        <form id="external-repository-form">
    <div class="form-group">
        <label>Nombre del Repositorio</label>
        <input type="text" name="name" required />
    </div>
    
    <div class="form-group">
        <label>Tipo de Repositorio</label>
        <select name="repository_type" required>
            <option value="ALFRESCO">Alfresco</option>
            <option value="SHAREPOINT">SharePoint</option>
            <option value="NUXEO">Nuxeo</option>
            <option value="MAYAN">Mayan EDMS</option>
            <option value="GENERIC_REST">Generic REST API</option>
        </select>
    </div>
    
    <div class="form-group">
        <label>URL del Servidor</label>
        <input type="url" name="server_url" required />
    </div>
    
    <div class="form-group">
        <label>Tipo de Autenticación</label>
        <select name="authentication_type" required>
            <option value="BASIC">Basic Authentication</option>
            <option value="OAUTH2">OAuth2</option>
            <option value="API_KEY">API Key</option>
            <option value="TOKEN">Token</option>
        </select>
    </div>
    
    <div class="form-group">
        <label>Usuario</label>
        <input type="text" name="username" />
    </div>
    
    <div class="form-group">
        <label>Contraseña</label>
        <input type="password" name="password" />
    </div>
    
    <div class="form-group">
        <label>API Key</label>
        <input type="password" name="api_key" />
    </div>
    
    <div class="form-group">
        <label>Configuración Adicional (JSON)</label>
        <textarea name="config" rows="10"></textarea>
    </div>
    
    <div class="form-group">
        <label>
            <input type="checkbox" name="sync_enabled" />
            Habilitar Sincronización
        </label>
    </div>
    
    <div class="form-group" id="sync-config" style="display: none;">
        <label>Dirección de Sincronización</label>
        <select name="sync_direction">
            <option value="UNIDIRECTIONAL">Unidireccional (BlockTics → Externo)</option>
            <option value="BIDIRECTIONAL">Bidireccional</option>
        </select>
        
        <label>Intervalo de Sincronización</label>
        <input type="text" name="sync_interval" placeholder="PT1H (1 hora)" />
    </div>
    
    <button type="button" onclick="testConnection()">Probar Conexión</button>
    </form>
    </div>
    
    <button type="button" onclick="testStorageConnection()">Probar Conexión</button>
    <button type="submit" onclick="saveStorageConfig()">Guardar Configuración</button>
</div>
```

#### Gestión de Repositorios

**Lista de Repositorios Configurados:**
```html
<table id="external-repositories-table">
    <thead>
        <tr>
            <th>Nombre</th>
            <th>Tipo</th>
            <th>Estado</th>
            <th>Sincronización</th>
            <th>Última Sincronización</th>
            <th>Acciones</th>
        </tr>
    </thead>
    <tbody>
        <!-- Repositorios configurados -->
    </tbody>
</table>
```

### API REST

#### Endpoints para Configuración de Almacenamiento

```java
@RestController
@RequestMapping("/api/v1/file-storage-configurations")
public class FileStorageConfigurationController {
    
    @GetMapping
    public ResponseEntity<FileStorageConfigurationDTO> getActiveConfiguration(
        @RequestParam(required = false) UUID instanceId,
        @RequestParam(required = false) UUID organizationId,
        @RequestParam(required = false) UUID siteId
    ) {
        // Obtener configuración activa
    }
    
    @PostMapping
    public ResponseEntity<FileStorageConfigurationDTO> createConfiguration(
        @RequestBody FileStorageConfigurationDTO dto
    ) {
        // Crear configuración de almacenamiento
        // Desactivar otras configuraciones del mismo nivel
    }
    
    @PutMapping("/{id}")
    public ResponseEntity<FileStorageConfigurationDTO> updateConfiguration(
        @PathVariable UUID id,
        @RequestBody FileStorageConfigurationDTO dto
    ) {
        // Actualizar configuración
    }
    
    @PostMapping("/{id}/test-connection")
    public ResponseEntity<ConnectionTestResult> testConnection(@PathVariable UUID id) {
        // Probar conexión según tipo de almacenamiento
    }
    
    @PostMapping("/{id}/activate")
    public ResponseEntity<Void> activateConfiguration(@PathVariable UUID id) {
        // Activar configuración (desactivar otras)
    }
}

@RestController
@RequestMapping("/api/v1/external-documentation-repositories")
public class ExternalDocumentationRepositoryController {
    
    @PostMapping
    public ResponseEntity<ExternalRepositoryDTO> createRepository(
        @RequestBody ExternalRepositoryDTO dto
    ) {
        // Crear configuración de repositorio externo
        // Validar credenciales
        // Probar conexión
        // Guardar configuración
    }
    
    @GetMapping
    public ResponseEntity<List<ExternalRepositoryDTO>> listRepositories(
        @RequestParam(required = false) UUID instanceId,
        @RequestParam(required = false) UUID organizationId
    ) {
        // Listar repositorios configurados
    }
    
    @GetMapping("/{id}")
    public ResponseEntity<ExternalRepositoryDTO> getRepository(@PathVariable UUID id) {
        // Obtener configuración de repositorio
    }
    
    @PutMapping("/{id}")
    public ResponseEntity<ExternalRepositoryDTO> updateRepository(
        @PathVariable UUID id,
        @RequestBody ExternalRepositoryDTO dto
    ) {
        // Actualizar configuración
        // Probar conexión si cambió
    }
    
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteRepository(@PathVariable UUID id) {
        // Eliminar configuración
        // Opcionalmente eliminar mapeos
    }
    
    @PostMapping("/{id}/test-connection")
    public ResponseEntity<ConnectionTestResult> testConnection(@PathVariable UUID id) {
        // Probar conexión al repositorio externo
        // Retornar estado de conexión
    }
    
    @PostMapping("/{id}/sync")
    public ResponseEntity<SyncResult> syncRepository(@PathVariable UUID id) {
        // Sincronizar documentos con repositorio externo
    }
    
    @GetMapping("/{id}/sync-status")
    public ResponseEntity<SyncStatus> getSyncStatus(@PathVariable UUID id) {
        // Obtener estado de sincronización
    }
}
```

### Servicio de Almacenamiento

#### Abstracción de Almacenamiento

```java
public interface FileStorageService {
    boolean testConnection();
    String uploadFile(File file, String path);
    File downloadFile(String path);
    void deleteFile(String path);
    boolean fileExists(String path);
    List<FileMetadata> listFiles(String path);
}

public class FilesystemStorageService implements FileStorageService {
    // Implementación para Filesystem local
}

public class MinIOStorageService implements FileStorageService {
    // Implementación para MinIO
}

public class ExternalRepositoryStorageService implements FileStorageService {
    // Implementación para repositorio externo
}

### Servicio de Integración

#### Abstracción de Repositorios

```java
public interface ExternalDocumentationRepository {
    boolean testConnection();
    List<Document> listDocuments(String folderPath);
    Document getDocument(String documentId);
    Document uploadDocument(Document document);
    Document updateDocument(String documentId, Document document);
    void deleteDocument(String documentId);
    SyncResult sync(SyncDirection direction);
}

public class AlfrescoRepository implements ExternalDocumentationRepository {
    // Implementación para Alfresco
}

public class SharePointRepository implements ExternalDocumentationRepository {
    // Implementación para SharePoint
}

public class GenericRestRepository implements ExternalDocumentationRepository {
    // Implementación genérica para REST API
}
```

### Seguridad

#### Almacenamiento de Credenciales

- **Encriptación**: Credenciales encriptadas usando Envelope Encryption
- **Key Vault**: Claves almacenadas en Key Vault
- **Rotación**: Rotación periódica de credenciales
- **Auditoría**: Log de accesos a repositorios externos

#### Control de Acceso

- **Permisos**: Solo administradores pueden configurar repositorios externos
- **Validación**: Validación de credenciales antes de guardar
- **Prueba de Conexión**: Requerida antes de activar repositorio

### Sincronización

#### Estrategias de Sincronización

**Unidireccional (BlockTics → Externo):**
- Documentación creada en BlockTics se sincroniza al repositorio externo
- Cambios en repositorio externo no se reflejan en BlockTics

**Bidireccional:**
- Cambios en ambos lados se sincronizan
- Resolución de conflictos: última modificación gana
- Log de sincronización para auditoría

#### Proceso de Sincronización

```java
@Service
public class ExternalRepositorySyncService {
    
    @Scheduled(cron = "${external.repo.sync.cron:0 0 * * * *}")
    public void syncRepositories() {
        List<ExternalRepository> repos = repository.findEnabledAndSynced();
        
        for (ExternalRepository repo : repos) {
            try {
                syncRepository(repo);
            } catch (Exception e) {
                log.error("Error syncing repository: {}", repo.getId(), e);
                updateSyncStatus(repo, SyncStatus.FAILED, e.getMessage());
            }
        }
    }
    
    private void syncRepository(ExternalRepository repo) {
        ExternalDocumentationRepository client = getClient(repo);
        
        if (repo.getSyncDirection() == SyncDirection.BIDIRECTIONAL) {
            syncBidirectional(repo, client);
        } else {
            syncToExternal(repo, client);
        }
    }
}
```

### Consecuencias

#### Positivas

- **Flexibilidad**: Cliente puede usar su repositorio documental existente
- **Integración**: Integración con sistemas empresariales
- **Compliance**: Cumplimiento de regulaciones si es necesario
- **Escalabilidad**: Repositorio externo puede escalar independientemente
- **Opcional**: No es requerido, solo si el cliente lo necesita

#### Negativas

- **Complejidad**: Sistema más complejo de mantener
- **Dependencia**: Dependencia de repositorio externo
- **Costo**: Puede requerir licencias (SharePoint, etc.)
- **Sincronización**: Sincronización puede ser compleja
- **Mantenimiento**: Requiere mantenimiento de integraciones

#### Mitigaciones

- **Opcional**: Solo se usa si el cliente lo configura
- **Abstracción**: Abstracción de repositorios para facilitar mantenimiento
- **Validación**: Validación de conexión antes de activar
- **Logging**: Logging completo de sincronización
- **Fallback**: Si falla sincronización, sistema interno sigue funcionando

### Implementación

#### Fase 1: Sistema Interno (Actual)

- ✅ Filesystem (Git) para documentación técnica
- ✅ DBStore (PostgreSQL) para documentación de usuario
- ✅ MinIO para archivos adjuntos

#### Fase 2: Configuración de Repositorios Externos

- [ ] Tabla `external_documentation_repositories`
- [ ] Tabla `external_documentation_mappings`
- [ ] Panel de administración para configuración
- [ ] API REST para gestión de repositorios
- [ ] Prueba de conexión

#### Fase 3: Integración con Repositorios

- [ ] Implementación para Alfresco
- [ ] Implementación para SharePoint
- [ ] Implementación genérica para REST API
- [ ] Sincronización unidireccional
- [ ] Sincronización bidireccional

#### Fase 4: Optimización

- [ ] Sincronización incremental
- [ ] Resolución de conflictos
- [ ] Dashboard de sincronización
- [ ] Alertas de sincronización

### Notas

- **Opcional**: El repositorio externo es opcional, no requerido
- **Sistema Interno Primario**: Filesystem y DBStore son el sistema principal
- **Configuración Flexible**: Cliente configura desde panel de administración
- **Seguridad**: Credenciales encriptadas y almacenadas de forma segura
- **Sincronización**: Opcional y configurable por repositorio
- **Fallback**: Si falla repositorio externo, sistema interno sigue funcionando

