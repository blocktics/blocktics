# ADR-0032: Estrategias de Mitigación de Ataques y Seguridad

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita estrategias específicas para minimizar el impacto frente a ataques y proteger el sistema contra diferentes tipos de ataques, especialmente considerando que los datos privados y sensibles están encriptados.

Requisitos:
- Estrategias de mitigación de ataques
- Protección contra diferentes tipos de ataques
- Minimizar impacto de ataques
- Detección temprana de ataques
- Respuesta rápida a incidentes

## Decisión

Implementar **estrategias comprehensivas de mitigación de ataques** con múltiples capas de protección, detección temprana y respuesta rápida.

### Estrategias de Mitigación

#### 1. Protección contra SQL Injection

**Prepared Statements:**
```java
// ✅ Siempre usar prepared statements
@Repository
public class SecureRepository {
    
    public Optional<Content> findById(UUID id) {
        return jdbcTemplate.query(
            "SELECT * FROM contents WHERE id = ?",
            new Object[]{id},
            contentRowMapper()
        ).stream().findFirst();
    }
    
    // ❌ NUNCA hacer concatenación de strings
    // String query = "SELECT * FROM contents WHERE id = '" + id + "'";
}
```

**Validación Estricta:**
- Validar todos los inputs
- Usar tipos seguros (UUID, Integer, etc.)
- Sanitizar strings antes de usar
- Validar formato y longitud

#### 2. Protección contra Acceso No Autorizado

**Principio de Menor Privilegio:**
```sql
-- Usuario de aplicación con permisos mínimos
CREATE USER blocktics_app WITH PASSWORD 'secure_password';
GRANT SELECT, INSERT, UPDATE, DELETE ON contents TO blocktics_app;
GRANT SELECT ON contents_audit TO blocktics_app;
-- Sin permisos de DDL, DROP, etc.
```

**Separación de Roles:**
- Usuario de aplicación: Solo CRUD
- Usuario de administración: DDL solo cuando sea necesario
- Usuario de backup: Solo lectura

#### 3. Protección contra Exfiltración de Datos

**Rate Limiting:**
```java
@Service
public class DataExfiltrationProtection {
    
    private static final int MAX_RECORDS_PER_HOUR = 1000;
    private static final int MAX_RECORDS_PER_DAY = 10000;
    
    public void checkDataAccess(UUID userId, int recordCount) {
        String key = userId.toString();
        
        // Limitar por hora
        int hourlyCount = rateLimiter.getHourlyCount(key);
        if (hourlyCount + recordCount > MAX_RECORDS_PER_HOUR) {
            throw new RateLimitExceededException(
                "Hourly data access limit exceeded");
        }
        
        // Limitar por día
        int dailyCount = rateLimiter.getDailyCount(key);
        if (dailyCount + recordCount > MAX_RECORDS_PER_DAY) {
            throw new RateLimitExceededException(
                "Daily data access limit exceeded");
        }
        
        // Registrar acceso
        rateLimiter.recordAccess(key, recordCount);
    }
}
```

**Detección de Anomalías:**
```java
@Service
public class AnomalyDetectionService {
    
    @Scheduled(fixedDelay = 60000) // Cada minuto
    public void detectAnomalies() {
        // Patrones sospechosos:
        // 1. Muchas queries en poco tiempo
        // 2. Acceso a muchos registros
        // 3. Queries fuera de horario normal
        // 4. Acceso desde IPs desconocidas
        // 5. Patrones de acceso inusuales
        
        List<Anomaly> anomalies = detectSuspiciousPatterns();
        
        for (Anomaly anomaly : anomalies) {
            // Alertar
            alertService.sendAlert(anomaly);
            
            // Bloquear si es crítico
            if (anomaly.isCritical()) {
                blockAccess(anomaly.getUserId(), anomaly.getIpAddress());
            }
        }
    }
    
    private List<Anomaly> detectSuspiciousPatterns() {
        List<Anomaly> anomalies = new ArrayList<>();
        
        // Detectar acceso masivo
        List<AccessPattern> patterns = accessLogRepository
            .findSuspiciousPatterns(LocalDateTime.now().minusHours(1));
        
        for (AccessPattern pattern : patterns) {
            if (pattern.getRecordCount() > 1000) {
                anomalies.add(new Anomaly(
                    pattern.getUserId(),
                    pattern.getIpAddress(),
                    "MASSIVE_DATA_ACCESS",
                    true
                ));
            }
        }
        
        return anomalies;
    }
}
```

#### 4. Protección contra Ataques de Fuerza Bruta

**Rate Limiting de Autenticación:**
```java
@Service
public class AuthenticationProtection {
    
    private static final int MAX_ATTEMPTS = 5;
    private static final long LOCKOUT_DURATION = 900000; // 15 minutos
    private static final long PROGRESSIVE_DELAY = 60000; // 1 minuto base
    
    private final Map<String, Integer> attemptCounts = new ConcurrentHashMap<>();
    private final Map<String, Long> lockoutTimes = new ConcurrentHashMap<>();
    private final Map<String, Long> lastAttemptTimes = new ConcurrentHashMap<>();
    
    public void checkAuthenticationAttempt(String username, String ipAddress) {
        String key = username + ":" + ipAddress;
        
        // Verificar si está bloqueado
        if (isLockedOut(key)) {
            throw new AccountLockedException(
                "Account is locked. Please try again later.");
        }
        
        // Progressive delay: Aumentar delay con cada intento
        int attempts = attemptCounts.getOrDefault(key, 0);
        if (attempts > 0) {
            long delay = PROGRESSIVE_DELAY * attempts;
            long lastAttempt = lastAttemptTimes.getOrDefault(key, 0L);
            long timeSinceLastAttempt = System.currentTimeMillis() - lastAttempt;
            
            if (timeSinceLastAttempt < delay) {
                throw new TooManyAttemptsException(
                    "Please wait before trying again.");
            }
        }
        
        lastAttemptTimes.put(key, System.currentTimeMillis());
    }
    
    public void recordFailedAttempt(String username, String ipAddress) {
        String key = username + ":" + ipAddress;
        
        int attempts = attemptCounts.getOrDefault(key, 0) + 1;
        attemptCounts.put(key, attempts);
        
        if (attempts >= MAX_ATTEMPTS) {
            // Bloquear cuenta
            lockoutTimes.put(key, System.currentTimeMillis() + LOCKOUT_DURATION);
            
            // Alertar
            alertService.sendAlert(new SecurityAlert(
                "BRUTE_FORCE_ATTACK",
                username,
                ipAddress
            ));
        }
    }
    
    public void recordSuccessfulAttempt(String username, String ipAddress) {
        String key = username + ":" + ipAddress;
        attemptCounts.remove(key);
        lockoutTimes.remove(key);
        lastAttemptTimes.remove(key);
    }
}
```

#### 5. Protección contra Ataques de Denegación de Servicio (DDoS)

**Rate Limiting Global:**
```java
@Component
public class GlobalRateLimiter {
    
    private static final int MAX_REQUESTS_PER_MINUTE = 100;
    private static final int MAX_REQUESTS_PER_HOUR = 1000;
    
    private final Map<String, RateLimitInfo> rateLimits = new ConcurrentHashMap<>();
    
    public void checkRateLimit(HttpServletRequest request) {
        String key = getClientIdentifier(request);
        
        RateLimitInfo info = rateLimits.computeIfAbsent(
            key,
            k -> new RateLimitInfo()
        );
        
        // Limitar por minuto
        if (info.getMinuteCount() >= MAX_REQUESTS_PER_MINUTE) {
            throw new RateLimitExceededException(
                "Too many requests per minute");
        }
        
        // Limitar por hora
        if (info.getHourCount() >= MAX_REQUESTS_PER_HOUR) {
            throw new RateLimitExceededException(
                "Too many requests per hour");
        }
        
        // Actualizar contadores
        info.increment();
    }
    
    private String getClientIdentifier(HttpServletRequest request) {
        // Usar IP + User-Agent para identificación
        String ip = getClientIpAddress(request);
        String userAgent = request.getHeader("User-Agent");
        return ip + ":" + (userAgent != null ? userAgent.hashCode() : 0);
    }
}
```

**Circuit Breaker:**
```java
@Component
public class DDoSProtectionCircuitBreaker {
    
    private final Map<String, CircuitBreakerState> circuitBreakers = 
        new ConcurrentHashMap<>();
    
    public void checkCircuitBreaker(String endpoint, String clientId) {
        String key = endpoint + ":" + clientId;
        CircuitBreakerState state = circuitBreakers.computeIfAbsent(
            key,
            k -> new CircuitBreakerState()
        );
        
        if (state.isOpen()) {
            throw new ServiceUnavailableException(
                "Service temporarily unavailable due to high load");
        }
        
        // Verificar si hay demasiadas requests
        if (state.getRequestCount() > THRESHOLD) {
            state.open();
            throw new ServiceUnavailableException(
                "Service temporarily unavailable");
        }
        
        state.recordRequest();
    }
}
```

#### 6. Protección contra Ataques de Inyección

**Validación Estricta:**
```java
@Service
public class InjectionProtectionService {
    
    private static final String[] DANGEROUS_PATTERNS = {
        "';", "--", "/*", "*/", "xp_", "sp_", 
        "exec", "union", "select", "drop", "delete",
        "insert", "update", "alter", "create", "truncate"
    };
    
    public void validateInput(String input) {
        if (input == null) {
            return; // Null es válido
        }
        
        String lowerInput = input.toLowerCase().trim();
        
        // Detectar patrones peligrosos
        for (String pattern : DANGEROUS_PATTERNS) {
            if (lowerInput.contains(pattern)) {
                // Log intento de inyección
                securityLogService.logInjectionAttempt(input);
                
                throw new SecurityException(
                    "Potentially dangerous input detected");
            }
        }
        
        // Validar longitud
        if (input.length() > MAX_INPUT_LENGTH) {
            throw new ValidationException(
                "Input exceeds maximum length");
        }
        
        // Validar caracteres permitidos
        if (!isValidInput(input)) {
            throw new ValidationException(
                "Input contains invalid characters");
        }
    }
    
    private boolean isValidInput(String input) {
        // Permitir solo caracteres alfanuméricos y algunos especiales
        return input.matches("^[a-zA-Z0-9\\s\\-_.,!?@#$%&*()+=:;\"'<>/\\\\]+$");
    }
}
```

#### 7. Protección contra Ataques de Manipulación

**Integridad de Datos:**
```java
@Service
public class DataIntegrityService {
    
    @Scheduled(fixedDelay = 3600000) // Cada hora
    public void verifyDataIntegrity() {
        // Verificar checksums de todos los registros
        List<DataIntegrityCheck> checks = dataIntegrityRepository.findAll();
        
        for (DataIntegrityCheck check : checks) {
            String currentChecksum = calculateChecksum(
                check.getEntityType(),
                check.getEntityId()
            );
            
            if (!currentChecksum.equals(check.getChecksum())) {
                // Integridad comprometida
                alertService.sendAlert(new SecurityAlert(
                    "DATA_INTEGRITY_COMPROMISED",
                    check.getEntityType(),
                    check.getEntityId()
                ));
                
                // Restaurar desde backup
                restoreFromBackup(check.getEntityType(), check.getEntityId());
            }
        }
    }
    
    private String calculateChecksum(String entityType, UUID entityId) {
        // Calcular checksum SHA-256 del registro
        Object entity = loadEntity(entityType, entityId);
        String data = serializeEntity(entity);
        return DigestUtils.sha256Hex(data);
    }
}
```

### Detección Temprana

#### 1. Monitoreo Continuo

**Logs de Seguridad:**
```java
@Service
public class SecurityLoggingService {
    
    public void logSecurityEvent(SecurityEvent event) {
        SecurityLog log = new SecurityLog();
        log.setEventType(event.getType());
        log.setUserId(event.getUserId());
        log.setIpAddress(event.getIpAddress());
        log.setEndpoint(event.getEndpoint());
        log.setDetails(event.getDetails());
        log.setSeverity(event.getSeverity());
        log.setTimestamp(LocalDateTime.now());
        
        securityLogRepository.save(log);
        
        // Alertar si es crítico
        if (event.getSeverity() == Severity.CRITICAL) {
            alertService.sendImmediateAlert(log);
        }
    }
}
```

**Tipos de Eventos:**
- Failed authentication attempts
- Unauthorized access attempts
- SQL injection attempts
- Data exfiltration attempts
- Unusual access patterns
- System errors

#### 2. Alertas Automáticas

**Sistema de Alertas:**
```java
@Service
public class SecurityAlertService {
    
    public void sendAlert(SecurityAlert alert) {
        // Enviar alerta inmediata
        notificationService.sendImmediate(alert);
        
        // Registrar para análisis
        securityAlertRepository.save(alert);
        
        // Bloquear si es crítico
        if (alert.isCritical()) {
            blockAccess(alert.getUserId(), alert.getIpAddress());
        }
    }
}
```

### Respuesta Rápida

#### 1. Bloqueo Automático

**Sistema de Bloqueo:**
```java
@Service
public class AutoBlockingService {
    
    private final Set<String> blockedUsers = ConcurrentHashMap.newKeySet();
    private final Set<String> blockedIPs = ConcurrentHashMap.newKeySet();
    
    public void blockUser(UUID userId, String reason) {
        blockedUsers.add(userId.toString());
        
        // Log bloqueo
        securityLogService.logBlocking(userId, reason);
        
        // Notificar
        alertService.sendAlert(new SecurityAlert(
            "USER_BLOCKED",
            userId,
            reason
        ));
    }
    
    public void blockIP(String ipAddress, String reason) {
        blockedIPs.add(ipAddress);
        
        // Log bloqueo
        securityLogService.logIPBlocking(ipAddress, reason);
        
        // Notificar
        alertService.sendAlert(new SecurityAlert(
            "IP_BLOCKED",
            ipAddress,
            reason
        ));
    }
    
    public boolean isBlocked(UUID userId, String ipAddress) {
        return blockedUsers.contains(userId.toString()) ||
               blockedIPs.contains(ipAddress);
    }
}
```

#### 2. Rollback Automático

**Sistema de Rollback:**
```java
@Service
public class AutoRollbackService {
    
    public void rollbackSuspiciousChanges(LocalDateTime fromTime) {
        // Identificar cambios sospechosos
        List<AuditLog> suspiciousChanges = auditLogRepository
            .findSuspiciousChanges(fromTime);
        
        for (AuditLog change : suspiciousChanges) {
            // Restaurar desde versión anterior
            restoreFromVersion(
                change.getEntityType(),
                change.getEntityId(),
                change.getPreviousVersion()
            );
            
            // Log rollback
            securityLogService.logRollback(change);
        }
    }
}
```

## Consecuencias

### Positivas
- **Protección Completa**: Múltiples capas de protección
- **Detección Temprana**: Detección rápida de ataques
- **Respuesta Rápida**: Bloqueo automático y rollback
- **Mitigación de Impacto**: Estrategias para minimizar daño

### Negativas
- **Complejidad**: Sistema más complejo
- **Falsos Positivos**: Puede bloquear acceso legítimo
- **Mantenimiento**: Requiere tuning constante

### Mitigaciones
- Tuning cuidadoso de umbrales
- Revisión manual de bloqueos
- Whitelist de IPs confiables
- Documentación clara de procedimientos

## Implementación

### Herramientas

**Seguridad:**
- **Spring Security**: Para autenticación y autorización
- **Rate Limiting**: Implementación propia o librerías
- **Anomaly Detection**: Implementación propia o ML
- **Security Logging**: Logging comprehensivo

## Notas

- Balancear seguridad con usabilidad
- Tuning constante de umbrales
- Revisar alertas regularmente
- Documentar procedimientos de respuesta
- Probar escenarios de ataque regularmente

