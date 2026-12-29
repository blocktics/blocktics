# ADR-0022: Sistema de Backups y Migración de Base de Datos

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita un sistema robusto de backups y capacidad de migración entre bases de datos. El sistema debe permitir backups automáticos y manuales, y facilitar el cambio de base de datos sin pérdida de datos.

Requisitos:
- Backups automáticos y manuales
- Migración entre bases de datos
- Restauración desde backups
- Validación de backups
- Estrategia de retención de backups

## Decisión

Implementar **sistema de backups** y **migración de base de datos** con soporte para múltiples bases de datos y estrategia de retención.

### Sistema de Backups

#### 1. Estrategia de Backup

**Tipos de Backup:**
- **Full Backup**: Backup completo de la base de datos
- **Incremental Backup**: Solo cambios desde último backup
- **Configuration Backup**: Solo configuraciones y temas
- **Content Backup**: Solo contenido

**Frecuencia:**
- **Diario**: Full backup diario
- **Semanal**: Backup completo semanal
- **Mensual**: Backup completo mensual
- **Por Evento**: Backup antes de cambios importantes

#### 2. Almacenamiento de Backups

```sql
CREATE TABLE backups (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE,
    type VARCHAR(50) NOT NULL, -- FULL, INCREMENTAL, CONFIGURATION, CONTENT
    status VARCHAR(50) NOT NULL DEFAULT 'IN_PROGRESS', -- IN_PROGRESS, COMPLETED, FAILED
    file_path VARCHAR(500) NOT NULL,
    file_size BIGINT NOT NULL,
    checksum VARCHAR(64), -- SHA-256 checksum
    metadata JSONB, -- Metadata adicional
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    expires_at TIMESTAMP, -- Fecha de expiración
    CONSTRAINT backups_type_check CHECK (type IN ('FULL', 'INCREMENTAL', 'CONFIGURATION', 'CONTENT'))
);

CREATE INDEX idx_backups_instance ON backups(instance_id);
CREATE INDEX idx_backups_type ON backups(type);
CREATE INDEX idx_backups_status ON backups(status);
CREATE INDEX idx_backups_created_at ON backups(created_at);
CREATE INDEX idx_backups_expires_at ON backups(expires_at);
```

#### 3. Servicio de Backup

```java
@Service
public class DatabaseBackupService {
    
    @Autowired
    private DataSource dataSource;
    
    @Autowired
    private BackupStorageService storageService;
    
    @Scheduled(cron = "0 0 2 * * ?") // Diario a las 2 AM
    public void createDailyBackup() {
        Backup backup = createBackup(BackupType.FULL);
        saveBackup(backup);
    }
    
    public Backup createBackup(BackupType type) {
        Backup backup = new Backup();
        backup.setType(type);
        backup.setStatus(BackupStatus.IN_PROGRESS);
        
        try {
            // Crear backup según tipo
            String backupFile = switch (type) {
                case FULL -> createFullBackup();
                case INCREMENTAL -> createIncrementalBackup();
                case CONFIGURATION -> createConfigurationBackup();
                case CONTENT -> createContentBackup();
            };
            
            // Calcular checksum
            String checksum = calculateChecksum(backupFile);
            
            // Guardar en almacenamiento
            String filePath = storageService.save(backupFile, type);
            
            backup.setFilePath(filePath);
            backup.setFileSize(getFileSize(backupFile));
            backup.setChecksum(checksum);
            backup.setStatus(BackupStatus.COMPLETED);
            
        } catch (Exception e) {
            backup.setStatus(BackupStatus.FAILED);
            backup.setMetadata(Map.of("error", e.getMessage()));
        }
        
        return backup;
    }
    
    private String createFullBackup() {
        // Usar herramienta de backup según base de datos
        // PostgreSQL: pg_dump
        // MySQL: mysqldump
        // etc.
        return backupDatabase();
    }
    
    public void restoreFromBackup(UUID backupId) {
        Backup backup = backupRepository.findById(backupId)
            .orElseThrow(() -> new BackupNotFoundException(backupId));
        
        // Validar backup
        validateBackup(backup);
        
        // Restaurar
        restoreDatabase(backup.getFilePath());
    }
    
    public void cleanupOldBackups(int retentionDays) {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(retentionDays);
        List<Backup> oldBackups = backupRepository.findByCreatedAtBefore(cutoff);
        
        for (Backup backup : oldBackups) {
            storageService.delete(backup.getFilePath());
            backupRepository.delete(backup);
        }
    }
}
```

### Migración de Base de Datos

#### 1. Migración de Esquema

**Flyway/Liquibase:**
- Migraciones versionadas
- Soporte para múltiples bases de datos
- Rollback de migraciones

#### 2. Migración de Datos

```java
@Service
public class DatabaseMigrationService {
    
    @Autowired
    private DataSource sourceDataSource;
    
    @Autowired
    private DataSource targetDataSource;
    
    public void migrateDatabase(
            String sourceDbType,
            String targetDbType,
            MigrationConfig config) {
        
        // 1. Validar compatibilidad
        validateCompatibility(sourceDbType, targetDbType);
        
        // 2. Crear backup antes de migración
        Backup preMigrationBackup = backupService.createBackup(BackupType.FULL);
        
        // 3. Migrar esquema
        migrateSchema(sourceDbType, targetDbType);
        
        // 4. Migrar datos
        migrateData(sourceDbType, targetDbType, config);
        
        // 5. Validar migración
        validateMigration(sourceDbType, targetDbType);
        
        // 6. Actualizar configuración
        updateConfiguration(targetDbType);
    }
    
    private void migrateData(
            String sourceDbType,
            String targetDbType,
            MigrationConfig config) {
        
        // Migrar datos tabla por tabla
        List<String> tables = getTables(sourceDbType);
        
        for (String table : tables) {
            if (config.isTableIncluded(table)) {
                migrateTable(sourceDbType, targetDbType, table);
            }
        }
    }
    
    private void migrateTable(
            String sourceDbType,
            String targetDbType,
            String tableName) {
        
        // Obtener datos de origen
        List<Map<String, Object>> data = getTableData(sourceDbType, tableName);
        
        // Transformar datos si es necesario
        List<Map<String, Object>> transformedData = transformData(
            data, sourceDbType, targetDbType
        );
        
        // Insertar datos en destino
        insertTableData(targetDbType, tableName, transformedData);
    }
}
```

#### 3. Validación de Migración

```java
@Service
public class MigrationValidationService {
    
    public ValidationResult validateMigration(
            String sourceDbType,
            String targetDbType) {
        
        List<ValidationError> errors = new ArrayList<>();
        
        // Validar conteo de registros
        List<String> tables = getTables(sourceDbType);
        for (String table : tables) {
            long sourceCount = getRecordCount(sourceDbType, table);
            long targetCount = getRecordCount(targetDbType, table);
            
            if (sourceCount != targetCount) {
                errors.add(new ValidationError(table,
                    String.format("Record count mismatch: %d vs %d",
                        sourceCount, targetCount)));
            }
        }
        
        // Validar integridad referencial
        validateReferentialIntegrity(targetDbType, errors);
        
        // Validar checksums
        validateChecksums(sourceDbType, targetDbType, errors);
        
        return new ValidationResult(errors.isEmpty(), errors);
    }
}
```

### Estrategia de Retención

#### Política de Retención

```java
@Configuration
public class BackupRetentionPolicy {
    
    // Retener backups diarios por 7 días
    private static final int DAILY_RETENTION_DAYS = 7;
    
    // Retener backups semanales por 4 semanas
    private static final int WEEKLY_RETENTION_WEEKS = 4;
    
    // Retener backups mensuales por 12 meses
    private static final int MONTHLY_RETENTION_MONTHS = 12;
    
    @Scheduled(cron = "0 0 3 * * ?") // Diario a las 3 AM
    public void applyRetentionPolicy() {
        cleanupDailyBackups();
        cleanupWeeklyBackups();
        cleanupMonthlyBackups();
    }
}
```

## Consecuencias

### Positivas
- **Seguridad de Datos**: Backups regulares protegen datos
- **Migración Fácil**: Cambio de base de datos sin pérdida
- **Recuperación**: Restauración rápida desde backups
- **Flexibilidad**: Soporte para múltiples bases de datos

### Negativas
- **Almacenamiento**: Requiere espacio para backups
- **Complejidad**: Sistema de backup más complejo
- **Performance**: Backups pueden afectar performance

### Mitigaciones
- Backups incrementales para reducir tamaño
- Compresión de backups
- Backups en horarios de bajo tráfico
- Almacenamiento externo para backups

## Implementación

### Herramientas

**Backup:**
- **pg_dump** (PostgreSQL)
- **mysqldump** (MySQL/MariaDB)
- **Custom Scripts** para otras bases de datos

**Migración:**
- **Flyway** o **Liquibase** para esquema
- **Custom Scripts** para datos

## Notas

- Backups deben ser validados regularmente
- Migración debe ser probada en ambiente de desarrollo primero
- Documentar proceso de migración claramente
- Mantener múltiples copias de backups en diferentes ubicaciones

