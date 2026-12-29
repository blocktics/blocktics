# ADR-0031: Encriptación a Nivel de Base de Datos y Protección contra Robos

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita proteger datos privados y sensibles contra robos de base de datos, manteniendo buen rendimiento. Necesitamos implementar encriptación selectiva y optimizada para datos privados/sensibles, evitando encriptar todos los datos para no impactar el rendimiento.

Requisitos:
- Encriptación selectiva de datos privados/sensibles
- Protección contra robos de base de datos
- Mantener buen rendimiento (minimizar impacto)
- Minimizar impacto frente a ataques
- Estrategias de mitigación de ataques
- Balance entre seguridad y performance

## Decisión

Implementar **encriptación selectiva y optimizada** para datos privados/sensibles usando **TDE (Transparent Data Encryption) opcional** para tablas específicas y **encriptación a nivel de aplicación** para campos críticos, con estrategias específicas para minimizar impacto en performance.

### Estrategia de Encriptación Selectiva y Optimizada

#### 1. Encriptación Selectiva de Datos Privados/Sensibles

**Estrategia:**
- **TDE Opcional**: Solo para tablas con datos privados/sensibles críticos
- **Aplicación**: Para campos específicos con datos sensibles
- **Balance**: Seguridad donde es necesario, performance donde no se requiere

**Clasificación de Datos:**

##### a. Datos Públicos (No Requieren Encriptación)
- Contenidos públicos
- Páginas públicas
- Configuraciones públicas
- Metadatos públicos

##### b. Datos Privados (Requieren Encriptación)
- Información personal (PII)
- Datos de usuario privados
- Configuraciones privadas
- Datos de sesión

##### c. Datos Sensibles (Requieren Encriptación Fuerte)
- Credenciales
- Tokens de acceso
- API keys
- Datos financieros
- Información médica

#### 2. Encriptación a Nivel de Base de Datos (TDE Opcional)

**Transparent Data Encryption (TDE) - Solo para Tablas Críticas:**
- Encriptación automática de tablas con datos privados/sensibles
- Transparente para la aplicación
- Performance optimizado por el motor de base de datos
- Protección contra robos de archivos de base de datos
- **Solo se aplica a tablas específicas**, no a toda la base de datos

**PostgreSQL:**
```sql
-- Configuración de TDE en PostgreSQL

-- Para PostgreSQL 17+ (TDE nativo experimental):
-- Configurar TDE a nivel de cluster o tablespace
-- Requiere configuración especial del servidor

-- Para versiones anteriores:
-- Opción 1: pgcrypto para encriptación a nivel de aplicación
CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- Opción 2: Extensiones de terceros como pg_tde
-- Requiere instalación y configuración de extensión externa

-- Ejemplo: Tablespace encriptado (solo para tablas privadas)
CREATE TABLESPACE encrypted_private
    LOCATION '/data/encrypted'
    -- Configuración de encriptación según versión y herramientas disponibles
```

**MySQL/MariaDB:**
```sql
-- Configuración de TDE en MySQL
-- MySQL Enterprise Encryption
-- InnoDB tablespace encryption

ALTER TABLE contents ENCRYPTION='Y';
```

#### 2. Encriptación a Nivel de Aplicación

**Estrategia Combinada:**
- **TDE**: Para encriptación transparente de datos en reposo
- **Aplicación**: Para encriptación de campos específicos con clave única
- **Doble Capa**: Máxima protección

#### 3. Encriptación de Backups

**Backups Encriptados:**
```java
@Service
public class EncryptedBackupService {
    
    @Autowired
    private EncryptionService encryptionService;
    
    public Backup createEncryptedBackup(BackupType type) {
        // 1. Crear backup
        String backupFile = createBackup(type);
        
        // 2. Encriptar backup
        byte[] encryptedBackup = encryptionService.encryptFile(backupFile);
        
        // 3. Calcular checksum
        String checksum = calculateChecksum(encryptedBackup);
        
        // 4. Guardar backup encriptado
        String filePath = storageService.save(encryptedBackup, type);
        
        Backup backup = new Backup();
        backup.setFilePath(filePath);
        backup.setChecksum(checksum);
        backup.setEncrypted(true);
        
        return backup;
    }
    
    public void restoreFromEncryptedBackup(UUID backupId) {
        Backup backup = backupRepository.findById(backupId)
            .orElseThrow(() -> new BackupNotFoundException(backupId));
        
        // Desencriptar backup
        byte[] decryptedBackup = encryptionService.decryptFile(backup.getFilePath());
        
        // Restaurar
        restoreFromFile(decryptedBackup);
    }
}
```

### Estrategias de Protección contra Robos

#### 1. Encriptación Selectiva de Tablas

**Estrategia:**
- Encriptar solo tablas con datos privados/sensibles críticos
- Usar TDE opcional cuando sea necesario
- Encriptación a nivel de aplicación para campos sensibles específicos
- **Balance**: Seguridad donde es necesario, performance donde no se requiere

**Tablas que Requieren Encriptación:**
- `users` (datos de usuario privados)
- `user_profiles` (información personal)
- `sessions` (datos de sesión)
- `api_keys` (credenciales)
- `configurations_private` (configuraciones privadas)

**Tablas que NO Requieren Encriptación:**
- `contents` (contenidos públicos)
- `pages` (páginas públicas)
- `sites` (sitios públicos)
- `organizations` (organizaciones públicas)

```sql
-- PostgreSQL: Encriptar solo tablespace para tablas privadas
CREATE TABLESPACE encrypted_private
    LOCATION '/data/encrypted'
    WITH (encryption = 'on');

-- Crear solo tablas privadas en tablespace encriptado
CREATE TABLE users (
    -- ... campos ...
) TABLESPACE encrypted_private;

-- Tablas públicas sin encriptación (mejor performance)
CREATE TABLE contents (
    -- ... campos ...
);
```

#### 2. Encriptación de Columnas

**Estrategia Selectiva:**
- Encriptar columnas críticas a nivel de aplicación
- Usar TDE para el resto
- Balance entre seguridad y performance

```java
@Entity
public class Content {
    @Id
    private UUID id;
    
    private String title; // No encriptado (TDE)
    private String body;  // No encriptado (TDE)
    
    @EncryptedField  // Encriptado a nivel de aplicación
    @Transient
    private String sensitiveData; // Encriptado con clave única
}
```

#### 3. Encriptación de Índices

**Estrategia:**
- Encriptar índices cuando sea posible
- Usar índices encriptados para búsquedas
- Balance entre seguridad y búsqueda

#### 4. Encriptación de Logs de Transacciones

**Estrategia:**
- Encriptar logs de transacciones (redo logs)
- Proteger datos en tránsito
- Encriptar backups de logs

### Optimizaciones de Performance

#### 1. Caché de Datos Desencriptados

```java
@Service
public class OptimizedContentService {
    
    @Autowired
    private EncryptionService encryptionService;
    
    @Autowired
    private CacheService cacheService;
    
    public Content getContent(UUID id) {
        // 1. Intentar desde caché (desencriptado)
        Content cached = cacheService.get("content:" + id, Content.class);
        if (cached != null) {
            return cached;
        }
        
        // 2. Obtener desde BD (TDE desencripta automáticamente)
        Content content = contentRepository.findById(id)
            .orElseThrow(() -> new EntityNotFoundException("CONTENT", id));
        
        // 3. Desencriptar campos sensibles a nivel de aplicación
        if (hasEncryptedFields(content)) {
            content = decryptEncryptedFields(content);
        }
        
        // 4. Caché desencriptado (TTL corto)
        cacheService.put("content:" + id, content, Duration.ofMinutes(5));
        
        return content;
    }
    
    private Content decryptEncryptedFields(Content content) {
        // Desencriptar solo campos marcados como @EncryptedField
        List<EncryptedField> fields = encryptedFieldRepository
            .findByEntityTypeAndEntityId("CONTENT", content.getId());
        
        for (EncryptedField field : fields) {
            String decrypted = encryptionService.decrypt(field);
            content.setField(field.getFieldName(), decrypted);
        }
        
        return content;
    }
}
```

#### 2. Encriptación Asíncrona

```java
@Service
public class AsyncEncryptionService {
    
    @Async
    public CompletableFuture<EncryptedData> encryptAsync(String data) {
        return CompletableFuture.completedFuture(encrypt(data));
    }
    
    @Async
    public CompletableFuture<String> decryptAsync(EncryptedData encrypted) {
        return CompletableFuture.completedFuture(decrypt(encrypted));
    }
}
```

#### 3. Encriptación por Lotes

```java
@Service
public class BatchEncryptionService {
    
    public List<EncryptedData> encryptBatch(List<String> dataList) {
        // Encriptar múltiples registros en lote
        // Más eficiente que encriptar uno por uno
        return dataList.parallelStream()
            .map(this::encrypt)
            .collect(Collectors.toList());
    }
}
```

#### 4. Encriptación Lazy

```java
@Entity
public class Content {
    @Id
    private UUID id;
    
    private String title;
    private String body;
    
    @EncryptedField(lazy = true)  // Desencriptar solo cuando se accede
    @Transient
    private String sensitiveData;
    
    @PostLoad
    public void loadEncryptedFields() {
        // Cargar y desencriptar campos sensibles solo cuando se necesitan
        if (needsSensitiveData()) {
            this.sensitiveData = loadAndDecryptSensitiveData();
        }
    }
}
```

### Estrategias de Mitigación de Ataques

#### 1. Protección contra SQL Injection

**Prepared Statements:**
```java
@Repository
public class ContentRepository {
    
    public Optional<Content> findById(UUID id) {
        // Usar prepared statements siempre
        return jdbcTemplate.query(
            "SELECT * FROM contents WHERE id = ?",  // Parameterized query
            new Object[]{id},
            contentRowMapper()
        ).stream().findFirst();
    }
}

// ❌ NUNCA hacer esto
// String query = "SELECT * FROM contents WHERE id = '" + id + "'";
```

**Validación de Entrada:**
- Validar todos los inputs
- Sanitizar antes de usar
- Usar tipos seguros (UUID, etc.)

#### 2. Protección contra Acceso No Autorizado

**Principio de Menor Privilegio:**
```sql
-- Crear usuario con permisos mínimos
CREATE USER blocktics_app WITH PASSWORD 'secure_password';

-- Permisos mínimos necesarios
GRANT SELECT, INSERT, UPDATE, DELETE ON contents TO blocktics_app;
GRANT SELECT ON contents_audit TO blocktics_app;

-- Sin permisos de DDL
-- REVOKE ALL ON SCHEMA public FROM blocktics_app;
```

**Separación de Credenciales:**
- Usuario de aplicación: Solo permisos necesarios
- Usuario de administración: Permisos extendidos (solo cuando sea necesario)
- Usuario de backup: Solo permisos de lectura

#### 3. Protección contra Exfiltración de Datos

**Rate Limiting:**
```java
@Component
public class DataExfiltrationProtection {
    
    @Autowired
    private RateLimiter rateLimiter;
    
    public void checkDataAccess(UUID userId, String entityType) {
        // Limitar cantidad de datos accedidos por usuario
        String key = userId + ":" + entityType;
        
        if (!rateLimiter.tryAcquire(key)) {
            throw new RateLimitExceededException(
                "Too many data access requests. Please try again later.");
        }
        
        // Limitar tamaño de respuestas
        // Limitar cantidad de registros por query
    }
}
```

**Detección de Anomalías:**
```java
@Service
public class AnomalyDetectionService {
    
    @Scheduled(fixedDelay = 60000) // Cada minuto
    public void detectAnomalies() {
        // Detectar patrones sospechosos
        // - Muchas queries en poco tiempo
        // - Acceso a muchos registros
        // - Queries fuera de horario normal
        // - Acceso desde IPs desconocidas
        
        List<Anomaly> anomalies = detectSuspiciousPatterns();
        
        for (Anomaly anomaly : anomalies) {
            // Alertar
            alertService.sendAlert(anomaly);
            
            // Bloquear si es crítico
            if (anomaly.isCritical()) {
                blockAccess(anomaly.getUserId());
            }
        }
    }
}
```

#### 4. Protección contra Manipulación de Datos

**Integridad de Datos:**
```sql
-- Checksums para verificar integridad
CREATE TABLE data_integrity (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    entity_type VARCHAR(100) NOT NULL,
    entity_id UUID NOT NULL,
    checksum VARCHAR(64) NOT NULL, -- SHA-256
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    CONSTRAINT data_integrity_unique UNIQUE (entity_type, entity_id)
);

-- Verificar integridad periódicamente
SELECT * FROM data_integrity 
WHERE checksum != calculate_checksum(entity_type, entity_id);
```

**Auditoría de Cambios:**
- Hibernate Envers para auditoría automática
- Logs de todos los cambios
- Alertas en cambios sospechosos

#### 5. Protección contra Ataques de Fuerza Bruta

**Rate Limiting de Autenticación:**
```java
@Service
public class AuthenticationRateLimiter {
    
    private final Map<String, Integer> attemptCounts = new ConcurrentHashMap<>();
    private final Map<String, Long> lockoutTimes = new ConcurrentHashMap<>();
    
    private static final int MAX_ATTEMPTS = 5;
    private static final long LOCKOUT_DURATION = 900000; // 15 minutos
    
    public void checkAttempts(String username, String ipAddress) {
        String key = username + ":" + ipAddress;
        
        // Verificar si está bloqueado
        if (isLockedOut(key)) {
            throw new AccountLockedException("Account is locked. Please try again later.");
        }
        
        // Incrementar intentos
        int attempts = attemptCounts.getOrDefault(key, 0) + 1;
        attemptCounts.put(key, attempts);
        
        if (attempts >= MAX_ATTEMPTS) {
            // Bloquear cuenta
            lockoutTimes.put(key, System.currentTimeMillis() + LOCKOUT_DURATION);
            throw new AccountLockedException("Too many failed attempts. Account locked.");
        }
    }
    
    public void resetAttempts(String username, String ipAddress) {
        String key = username + ":" + ipAddress;
        attemptCounts.remove(key);
        lockoutTimes.remove(key);
    }
    
    private boolean isLockedOut(String key) {
        Long lockoutTime = lockoutTimes.get(key);
        return lockoutTime != null && System.currentTimeMillis() < lockoutTime;
    }
}
```

#### 6. Protección contra Ataques de Inyección

**Validación Estricta:**
```java
@Service
public class InputValidationService {
    
    public void validateInput(Object input) {
        // Validar tipo
        if (input == null) {
            throw new ValidationException("Input cannot be null");
        }
        
        // Validar formato
        if (input instanceof String) {
            validateString((String) input);
        }
        
        // Validar tamaño
        if (input.toString().length() > MAX_INPUT_SIZE) {
            throw new ValidationException("Input exceeds maximum size");
        }
        
        // Validar caracteres peligrosos
        if (containsDangerousCharacters(input.toString())) {
            throw new ValidationException("Input contains dangerous characters");
        }
    }
    
    private boolean containsDangerousCharacters(String input) {
        // Detectar SQL injection patterns
        String[] dangerousPatterns = {
            "';", "--", "/*", "*/", "xp_", "sp_", "exec", "union", "select"
        };
        
        String lowerInput = input.toLowerCase();
        for (String pattern : dangerousPatterns) {
            if (lowerInput.contains(pattern)) {
                return true;
            }
        }
        
        return false;
    }
}
```

### Estrategias de Mitigación de Impacto

#### 1. Minimizar Superficie de Ataque

**Reducción de Exposición:**
- Exponer solo APIs necesarias
- Ocultar información de sistema
- No exponer detalles de errores
- Rate limiting agresivo

#### 2. Detección Temprana

**Monitoreo Continuo:**
- Logs de todas las operaciones
- Alertas en patrones sospechosos
- Monitoreo de performance
- Detección de anomalías

#### 3. Respuesta Rápida

**Incident Response:**
- Procedimientos de respuesta documentados
- Bloqueo automático en detección de ataques
- Rollback rápido si es necesario
- Notificación inmediata

#### 4. Recuperación

**Backup y Restauración:**
- Backups frecuentes y encriptados
- Restauración rápida
- Validación de backups
- Procedimientos de recuperación documentados

### Performance con Encriptación

#### Optimizaciones

**1. TDE (Transparent Data Encryption):**
- Encriptación/desencriptación en el motor de BD
- Optimizado por el motor
- Mínimo overhead

**2. Caché de Datos Desencriptados:**
- Caché en memoria con TTL corto
- Reducir desencriptaciones repetidas
- Invalidar caché apropiadamente

**3. Encriptación Selectiva:**
- Solo encriptar lo necesario
- TDE para datos generales
- Aplicación para campos sensibles

**4. Hardware Acceleration:**
- Usar aceleración de hardware cuando esté disponible
- AES-NI en CPUs modernas
- Performance mejorada

#### Métricas de Performance

**Objetivos:**
- **Overhead de TDE**: < 5% de impacto en performance
- **Overhead de Aplicación**: < 10% para campos encriptados
- **Latencia Adicional**: < 50ms por operación

**Monitoreo:**
- Medir performance constantemente
- Comparar con y sin encriptación
- Optimizar según métricas

## Consecuencias

### Positivas
- **Seguridad Máxima**: Protección contra robos de BD
- **Cumplimiento**: Cumplimiento de regulaciones estrictas
- **Protección Selectiva**: Solo datos privados/sensibles protegidos para optimizar rendimiento
- **Mitigación de Ataques**: Estrategias para minimizar impacto

### Negativas
- **Performance**: Overhead de encriptación/desencriptación
- **Complejidad**: Sistema más complejo
- **Gestión**: Requiere gestión cuidadosa de claves
- **Costo**: Potencialmente más recursos

### Mitigaciones
- TDE optimizado por motor de BD
- Caché de datos desencriptados
- Encriptación selectiva
- Hardware acceleration
- Monitoreo constante de performance

## Implementación

### Herramientas

**TDE:**
- **PostgreSQL 17+**: TDE nativo (experimental, disponible desde PostgreSQL 17)
- **PostgreSQL < 17**: 
  - `pgcrypto`: Para encriptación a nivel de aplicación (columnas específicas)
  - Extensiones de terceros: `pg_tde` u otras para TDE a nivel de tablespace
- **MySQL/MariaDB**: InnoDB tablespace encryption
- **Otras**: Herramientas específicas por BD

**Aplicación:**
- **Java Cryptography Extension (JCE)**: Para algoritmos
- **Spring Vault**: Para Key Vault
- **Caching**: Redis para caché de datos desencriptados

## Notas

- TDE debe ser transparente para la aplicación
- Encriptación a nivel de aplicación para campos sensibles
- Balance entre seguridad y performance
- Monitorear performance constantemente
- Documentar procedimientos de recuperación
- Probar restauración regularmente

