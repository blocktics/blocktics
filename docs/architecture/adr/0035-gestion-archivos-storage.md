# ADR-0035: Gestión de Archivos y Storage

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita gestionar archivos (imágenes, documentos, videos, etc.) de forma eficiente, escalable y segura. Necesitamos una estrategia clara para almacenamiento, CDN, optimización y gestión de archivos.

Requisitos:
- Almacenamiento escalable
- CDN para assets estáticos
- Optimización de imágenes
- Gestión de versiones de archivos
- Seguridad y acceso controlado
- Backup de archivos

## Decisión

Implementar **sistema de gestión de archivos configurable** que permite al administrador elegir entre Filesystem local, Object Storage (MinIO), o repositorio documental externo, todo configurable desde el panel de administración (ver ADR-0043).

**Nota:** El almacenamiento es configurable por instancia/organización/sitio. La configuración se gestiona desde `file_storage_configurations` (ver ADR-0043).

### Estrategia de Storage

#### 1. Almacenamiento Configurable

**Opciones:**
- **Filesystem (Local)**: Almacenamiento en sistema de archivos del servidor
- **MinIO**: S3-compatible, open source, almacenamiento objeto
- **Repositorio Documental Externo**: Alfresco, SharePoint, Nuxeo, etc. (opcional)

**Decisión:** Sistema configurable que permite elegir entre las opciones anteriores (ver ADR-0043 para detalles).

**Estructura:**
```
bucket/
  ├── instances/
  │   ├── {instance-id}/
  │   │   ├── organizations/
  │   │   │   ├── {org-id}/
  │   │   │   │   ├── sites/
  │   │   │   │   │   ├── {site-id}/
  │   │   │   │   │   │   ├── contents/
  │   │   │   │   │   │   │   ├── {content-id}/
  │   │   │   │   │   │   │   │   ├── original/
  │   │   │   │   │   │   │   │   ├── thumbnails/
  │   │   │   │   │   │   │   │   └── optimized/
```

#### 2. CDN para Assets Estáticos

**Estrategia:**
- **CDN Local**: Nginx o similar para servir assets
- **CDN Externo**: Opcional para producción (Cloudflare, etc.)
- **Cache Headers**: Headers apropiados para cache
- **Invalidación**: Invalidación de cache cuando sea necesario

**Ejemplo:**
```nginx
location /assets/ {
    proxy_pass http://minio:9000;
    proxy_set_header Host $host;
    proxy_cache_valid 200 1y;
    add_header Cache-Control "public, max-age=31536000, immutable";
}
```

#### 3. Optimización de Imágenes

**Estrategia:**
- **Thumbnails**: Generar thumbnails automáticamente
- **Optimización**: Comprimir imágenes automáticamente
- **Formatos Modernos**: WebP, AVIF cuando sea posible
- **Lazy Loading**: Carga diferida de imágenes

**Ejemplo:**
```java
@Service
public class ImageOptimizationService {
    
    public void optimizeImage(String filePath) {
        // 1. Generar thumbnails
        generateThumbnails(filePath, Arrays.asList(150, 300, 600, 1200));
        
        // 2. Optimizar imagen original
        optimizeImage(filePath);
        
        // 3. Generar formatos modernos
        convertToWebP(filePath);
        convertToAVIF(filePath);
    }
}
```

#### 4. Gestión de Versiones

**Estrategia:**
- **Versionado**: Mantener versiones de archivos
- **Metadata**: Metadata de archivos en BD
- **Historial**: Historial de cambios de archivos

**Ejemplo:**
```java
@Entity
public class FileVersion {
    @Id
    private UUID id;
    
    private UUID fileId;
    private String version;
    private String filePath;
    private Long fileSize;
    private String mimeType;
    private String checksum;
    private LocalDateTime createdAt;
    private UUID createdBy;
}
```

### Seguridad

#### 1. Control de Acceso

**Estrategia:**
- **Presigned URLs**: URLs con expiración para acceso temporal
- **Access Control**: Control de acceso basado en roles
- **Private/Public**: Archivos privados y públicos

**Ejemplo:**
```java
@Service
public class FileAccessService {
    
    public String generatePresignedUrl(UUID fileId, Duration expiration) {
        File file = fileRepository.findById(fileId)
            .orElseThrow(() -> new EntityNotFoundException("FILE", fileId));
        
        // Verificar permisos
        if (!hasAccess(file)) {
            throw new UnauthorizedException("Access denied");
        }
        
        // Generar URL presignada
        return minioClient.presignedGetObject(
            file.getBucket(),
            file.getPath(),
            expiration.toSeconds()
        );
    }
}
```

#### 2. Validación de Archivos

**Estrategia:**
- **Tipo MIME**: Validar tipo MIME
- **Tamaño**: Limitar tamaño de archivos
- **Virus Scanning**: Escanear archivos para virus (opcional)
- **Checksum**: Verificar integridad con checksum

**Ejemplo:**
```java
@Service
public class FileValidationService {
    
    public void validateFile(MultipartFile file) {
        // Validar tipo MIME
        String mimeType = file.getContentType();
        if (!isAllowedMimeType(mimeType)) {
            throw new ValidationException("File type not allowed");
        }
        
        // Validar tamaño
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new ValidationException("File size exceeds limit");
        }
        
        // Calcular checksum
        String checksum = calculateChecksum(file);
        
        // Verificar si archivo ya existe
        if (fileRepository.existsByChecksum(checksum)) {
            throw new ValidationException("Duplicate file");
        }
    }
}
```

### Backup

#### 1. Estrategia de Backup

**Estrategia:**
- **Backup Automático**: Backups automáticos de archivos
- **Backup Incremental**: Backups incrementales para eficiencia
- **Retención**: Retención configurable de backups
- **Validación**: Validación de backups

**Ejemplo:**
```java
@Service
public class FileBackupService {
    
    @Scheduled(cron = "0 0 2 * * *") // Diario a las 2 AM
    public void backupFiles() {
        // Backup incremental
        List<File> changedFiles = fileRepository.findChangedSince(lastBackup);
        
        for (File file : changedFiles) {
            backupFile(file);
        }
        
        lastBackup = LocalDateTime.now();
    }
}
```

## Consecuencias

### Positivas
- **Escalabilidad**: Almacenamiento escalable
- **Performance**: CDN para assets estáticos
- **Optimización**: Optimización automática de imágenes
- **Seguridad**: Control de acceso granular

### Negativas
- **Complejidad**: Sistema más complejo
- **Costo**: Almacenamiento puede ser costoso
- **Mantenimiento**: Requiere mantenimiento

### Mitigaciones
- MinIO open source (sin costos de licencia)
- Compresión de archivos
- Lifecycle policies para archivos antiguos
- CDN local para reducir costos

## Implementación

### Herramientas

**Storage:**
- **MinIO**: Almacenamiento objeto S3-compatible
- **Nginx**: CDN local para assets
- **ImageMagick/Libvips**: Optimización de imágenes

## Notas

- Almacenamiento objeto para escalabilidad
- CDN para assets estáticos
- Optimización automática de imágenes
- Control de acceso granular
- Backup automático de archivos

