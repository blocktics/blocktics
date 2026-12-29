# ADR-0021: Export/Import de Configuraciones en JSON

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita que las configuraciones sean exportables e importables en formato JSON para facilitar backups, migración entre instancias, y versionado de configuraciones.

Requisitos:
- Exportar configuraciones a archivo JSON
- Importar configuraciones desde archivo JSON
- Formato JSON estándar y legible
- Validación de configuraciones importadas
- Soporte para backups y migración

## Decisión

Implementar **sistema de export/import de configuraciones** en formato JSON con validación y soporte para backups y migración.

### Formato JSON de Configuración

```json
{
  "version": "1.0",
  "exported_at": "2024-01-01T00:00:00Z",
  "instance_id": "uuid",
  "instance_name": "Instance Name",
  "configurations": [
    {
      "id": "uuid",
      "level": "INSTANCE|ORGANIZATION|SITE|PAGE",
      "level_id": "uuid",
      "category": "UI|BEHAVIOR|INTEGRATION|PERFORMANCE|SECURITY",
      "key": "configuration_key",
      "value": {},
      "type": "STRING|NUMBER|BOOLEAN|JSON|ARRAY",
      "description": "Description",
      "is_active": true,
      "created_at": "2024-01-01T00:00:00Z",
      "updated_at": "2024-01-01T00:00:00Z"
    }
  ],
  "themes": [
    {
      "id": "uuid",
      "level": "INSTANCE|ORGANIZATION|SITE",
      "level_id": "uuid",
      "name": "Theme Name",
      "code": "theme_code",
      "description": "Description",
      "is_default": false,
      "css_variables": {},
      "custom_css": "CSS content",
      "config": {},
      "is_active": true,
      "created_at": "2024-01-01T00:00:00Z",
      "updated_at": "2024-01-01T00:00:00Z"
    }
  ],
  "metadata": {
    "exported_by": "user-uuid",
    "export_reason": "BACKUP|MIGRATION|VERSIONING",
    "notes": "Additional notes"
  }
}
```

### API de Export/Import

#### REST API

```java
@RestController
@RequestMapping("/api/v1/admin/export-import")
public class ConfigurationExportImportController {
    
    @GetMapping("/export")
    public ResponseEntity<Resource> exportConfigurations(
            @RequestParam(required = false) UUID instanceId,
            @RequestParam(required = false) UUID organizationId,
            @RequestParam(required = false) UUID siteId,
            @RequestParam(required = false) UUID pageId,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) boolean includeThemes) {
        
        // Exportar configuraciones a JSON
        ExportData exportData = exportService.export(
            instanceId, organizationId, siteId, pageId, category, includeThemes
        );
        
        // Convertir a JSON
        String json = objectMapper.writeValueAsString(exportData);
        
        // Crear archivo descargable
        ByteArrayResource resource = new ByteArrayResource(json.getBytes());
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, 
                "attachment; filename=blocktics-config-export.json")
            .contentType(MediaType.APPLICATION_JSON)
            .body(resource);
    }
    
    @PostMapping("/import")
    public ResponseEntity<ImportResult> importConfigurations(
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) ImportMode mode,
            @RequestParam(required = false) boolean validateOnly) {
        
        // Leer archivo JSON
        String json = new String(file.getBytes());
        ImportData importData = objectMapper.readValue(json, ImportData.class);
        
        // Validar
        ValidationResult validation = importService.validate(importData);
        if (!validation.isValid() && validateOnly) {
            return ResponseEntity.badRequest()
                .body(ImportResult.validationFailed(validation));
        }
        
        // Importar según modo
        ImportResult result = importService.importData(
            importData, mode != null ? mode : ImportMode.MERGE
        );
        
        return ResponseEntity.ok(result);
    }
}
```

#### Import Modes

```java
public enum ImportMode {
    MERGE,      // Merge con configuraciones existentes
    REPLACE,    // Reemplazar configuraciones existentes
    SKIP,       // Saltar configuraciones existentes
    UPDATE      // Actualizar solo configuraciones existentes
}
```

### Validación de Importación

```java
@Service
public class ConfigurationImportService {
    
    public ValidationResult validate(ImportData importData) {
        List<ValidationError> errors = new ArrayList<>();
        
        // Validar formato
        if (importData.getVersion() == null) {
            errors.add(new ValidationError("version", "Version is required"));
        }
        
        // Validar schemas
        for (Configuration config : importData.getConfigurations()) {
            ValidationResult configValidation = validateConfiguration(config);
            if (!configValidation.isValid()) {
                errors.addAll(configValidation.getErrors());
            }
        }
        
        // Validar temas
        for (Theme theme : importData.getThemes()) {
            ValidationResult themeValidation = validateTheme(theme);
            if (!themeValidation.isValid()) {
                errors.addAll(themeValidation.getErrors());
            }
        }
        
        return new ValidationResult(errors.isEmpty(), errors);
    }
    
    public ImportResult importData(ImportData importData, ImportMode mode) {
        ImportResult result = new ImportResult();
        
        // Importar configuraciones
        for (Configuration config : importData.getConfigurations()) {
            try {
                importConfiguration(config, mode, result);
            } catch (Exception e) {
                result.addError(config.getKey(), e.getMessage());
            }
        }
        
        // Importar temas
        for (Theme theme : importData.getThemes()) {
            try {
                importTheme(theme, mode, result);
            } catch (Exception e) {
                result.addError(theme.getCode(), e.getMessage());
            }
        }
        
        return result;
    }
}
```

### Backup Automático

```java
@Service
public class ConfigurationBackupService {
    
    @Scheduled(cron = "0 0 2 * * ?") // Diario a las 2 AM
    public void createDailyBackup() {
        // Exportar todas las configuraciones
        ExportData exportData = exportService.exportAll();
        
        // Guardar en almacenamiento
        String filename = "backup-" + LocalDateTime.now().format(DateTimeFormatter.ISO_DATE_TIME) + ".json";
        storageService.save(exportData, filename);
        
        // Limpiar backups antiguos (mantener últimos 30 días)
        cleanupOldBackups(30);
    }
    
    public List<BackupFile> listBackups() {
        return storageService.listBackups();
    }
    
    public void restoreFromBackup(UUID backupId) {
        BackupFile backup = storageService.getBackup(backupId);
        ImportData importData = objectMapper.readValue(backup.getContent(), ImportData.class);
        importService.importData(importData, ImportMode.REPLACE);
    }
}
```

## Consecuencias

### Positivas
- **Backups Fáciles**: Exportar configuraciones fácilmente
- **Migración**: Migrar entre instancias fácilmente
- **Versionado**: Versionar configuraciones
- **Portabilidad**: Configuraciones portables
- **Validación**: Validación antes de importar

### Negativas
- **Complejidad**: Más código para export/import
- **Validación**: Necesita validación robusta
- **Testing**: Más casos de prueba

### Mitigaciones
- Validación automática antes de importar
- Modos de importación claros
- Documentación clara del formato
- Tests automatizados

## Implementación

### Herramientas

**Backend:**
- **Jackson**: Para serialización/deserialización JSON
- **Validation**: Para validación de datos
- **Storage Service**: Para almacenamiento de backups

## Notas

- Formato JSON debe ser legible y bien estructurado
- Validación debe ser exhaustiva antes de importar
- Backups deben ser automáticos y programables
- Documentar formato JSON claramente

