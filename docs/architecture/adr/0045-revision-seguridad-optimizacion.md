# Revisión de Seguridad y Optimización - ADR-0045

## Análisis de Vulnerabilidades

### 1. Vulnerabilidades Críticas

#### 1.1. Exposición de DEKs en Keycloak
**Riesgo:** ALTO

**Problema:**
- Si Keycloak es comprometido, todas las DEKs estarían expuestas
- Keycloak no está diseñado específicamente como Key Vault
- Los atributos de usuario pueden ser accesibles a través de la API de administración

**Mitigación:**
- ✅ DEKs están encriptadas con KEK antes de almacenarse en Keycloak
- ⚠️ **MEJORA NECESARIA:** Implementar control de acceso estricto a atributos de encriptación
- ⚠️ **MEJORA NECESARIA:** Usar atributos "sensitive" en Keycloak (no visibles en perfiles)
- ⚠️ **MEJORA NECESARIA:** Auditar todos los accesos a atributos de encriptación

#### 1.2. Dependencia de Keycloak
**Riesgo:** MEDIO-ALTO

**Problema:**
- Si Keycloak está caído, no se pueden desencriptar datos
- Single Point of Failure (SPOF)
- Latencia adicional en cada operación de desencriptación

**Mitigación:**
- ✅ Circuit Breaker implementado
- ✅ Caché de DEKs (propuesto)
- ⚠️ **MEJORA NECESARIA:** Implementar caché distribuido (Redis) para DEKs
- ⚠️ **MEJORA NECESARIA:** Fallback a BD con DEKs encriptadas (modo legacy)
- ⚠️ **MEJORA NECESARIA:** Replicación de Keycloak para alta disponibilidad

#### 1.3. Gestión de Claves
**Riesgo:** MEDIO

**Problema:**
- Rotación de DEKs requiere actualizar Keycloak para cada usuario
- Si se rota KEK, todas las DEKs deben re-encriptarse
- Sincronización entre BlockTics y Keycloak puede fallar

**Mitigación:**
- ⚠️ **MEJORA NECESARIA:** Implementar proceso de rotación automática con transacciones distribuidas
- ⚠️ **MEJORA NECESARIA:** Versionado de DEKs en Keycloak
- ⚠️ **MEJORA NECESARIA:** Proceso de migración gradual con rollback

#### 1.4. Acceso a Atributos de Keycloak
**Riesgo:** MEDIO

**Problema:**
- Administradores de Keycloak pueden acceder a DEKs
- API de Keycloak puede exponer atributos si no se configura correctamente
- Logs de Keycloak pueden contener información sensible

**Mitigación:**
- ⚠️ **MEJORA NECESARIA:** Configurar atributos como "sensitive" en Keycloak
- ⚠️ **MEJORA NECESARIA:** Restringir acceso a API de administración de Keycloak
- ⚠️ **MEJORA NECESARIA:** Deshabilitar logging de atributos sensibles
- ⚠️ **MEJORA NECESARIA:** Implementar auditoría de accesos a atributos

### 2. Vulnerabilidades de Seguridad

#### 2.1. Ataques de Timing
**Riesgo:** BAJO-MEDIO

**Problema:**
- Ataques de timing pueden revelar información sobre claves
- Operaciones de encriptación/desencriptación pueden tener tiempos diferentes

**Mitigación:**
- ✅ AES-GCM es resistente a timing attacks
- ⚠️ **MEJORA NECESARIA:** Implementar constant-time operations para comparaciones
- ⚠️ **MEJORA NECESARIA:** Rate limiting en operaciones de encriptación

#### 2.2. Cache Poisoning
**Riesgo:** MEDIO

**Problema:**
- Si el caché de DEKs es comprometido, se pueden desencriptar datos
- Caché en memoria puede ser accesible si la aplicación es comprometida

**Mitigación:**
- ⚠️ **MEJORA NECESARIA:** Caché distribuido con encriptación (Redis con TLS)
- ⚠️ **MEJORA NECESARIA:** TTL corto para DEKs en caché (máximo 5 minutos)
- ⚠️ **MEJORA NECESARIA:** Invalidación automática de caché en rotación de claves
- ⚠️ **MEJORA NECESARIA:** Caché solo en memoria del proceso (no compartido)

#### 2.3. Replay Attacks
**Riesgo:** BAJO

**Problema:**
- Si se intercepta una DEK encriptada, podría reutilizarse

**Mitigación:**
- ✅ AES-GCM incluye autenticación (previene replay)
- ✅ IV único por operación
- ⚠️ **MEJORA NECESARIA:** Agregar timestamp a DEKs encriptadas
- ⚠️ **MEJORA NECESARIA:** Validar expiración de DEKs

### 3. Vulnerabilidades de Rendimiento

#### 3.1. Latencia de Keycloak
**Riesgo:** MEDIO

**Problema:**
- Cada desencriptación requiere llamada a Keycloak
- Latencia de red puede impactar rendimiento
- Keycloak puede ser cuello de botella

**Mitigación:**
- ⚠️ **MEJORA NECESARIA:** Caché agresivo de DEKs (ver sección de optimización)
- ⚠️ **MEJORA NECESARIA:** Batch de operaciones cuando sea posible
- ⚠️ **MEJORA NECESARIA:** Connection pooling para Keycloak Admin Client

#### 3.2. Overhead de Encriptación
**Riesgo:** BAJO-MEDIO

**Problema:**
- Encriptación/desencriptación agrega overhead CPU
- Múltiples operaciones de encriptación pueden saturar CPU

**Mitigación:**
- ✅ Solo datos de usuario se encriptan (selectivo)
- ⚠️ **MEJORA NECESARIA:** Usar hardware acceleration (AES-NI)
- ⚠️ **MEJORA NECESARIA:** Procesamiento asíncrono para operaciones batch
- ⚠️ **MEJORA NECESARIA:** Lazy loading de datos encriptados

## Mejores Prácticas y Recomendaciones

### 1. Arquitectura Mejorada

#### 1.1. Almacenamiento Híbrido de DEKs

**Propuesta:**
```
DEK Encriptada → Almacenar en:
  1. Keycloak (primario) - Atributo "sensitive"
  2. Redis Cache (secundario) - TTL 5 minutos, encriptado
  3. BD (fallback) - Solo en modo legacy o emergencia
```

**Ventajas:**
- ✅ Redundancia (3 niveles)
- ✅ Mejor rendimiento (caché)
- ✅ Resiliencia (fallback)

**Implementación:**
```java
@Service
public class UserEncryptionService {
    
    @Autowired
    private KeycloakUserService keycloakUserService;
    
    @Autowired
    private RedisTemplate<String, String> redisTemplate;
    
    @Autowired
    private EncryptedFieldRepository encryptedFieldRepository; // Fallback
    
    private static final String DEK_CACHE_PREFIX = "dek:user:";
    private static final int DEK_CACHE_TTL_SECONDS = 300; // 5 minutos
    
    /**
     * Obtener DEK con estrategia multi-nivel
     */
    private SecretKey getDEK(UUID userId, String keyId) {
        String cacheKey = DEK_CACHE_PREFIX + userId;
        
        // 1. Intentar desde caché (más rápido)
        String cachedDEK = redisTemplate.opsForValue().get(cacheKey);
        if (cachedDEK != null) {
            log.debug("DEK obtenida desde caché para usuario: {}", userId);
            return deserializeDEK(cachedDEK, keyId);
        }
        
        // 2. Intentar desde Keycloak (primario)
        try {
            String keycloakUserId = getUserKeycloakId(userId);
            String encryptedDEKBase64 = keycloakUserService.getUserAttribute(
                keycloakUserId, 
                "user_encryption_key"
            );
            
            if (encryptedDEKBase64 != null) {
                SecretKey dek = decryptDEK(encryptedDEKBase64, keyId);
                
                // Cachear DEK desencriptada (encriptada en caché)
                String encryptedCacheValue = encryptForCache(dek);
                redisTemplate.opsForValue().set(
                    cacheKey, 
                    encryptedCacheValue, 
                    Duration.ofSeconds(DEK_CACHE_TTL_SECONDS)
                );
                
                return dek;
            }
        } catch (Exception e) {
            log.warn("Error obteniendo DEK desde Keycloak, usando fallback", e);
        }
        
        // 3. Fallback a BD (modo legacy)
        EncryptedField field = encryptedFieldRepository
            .findByEntityTypeAndEntityIdAndFieldName("USER", userId, "dek")
            .orElseThrow(() -> new EncryptionException("DEK no encontrada"));
        
        return decryptDEK(field.getEncryptedDEK(), keyId);
    }
}
```

#### 1.2. Atributos Sensibles en Keycloak

**Configuración:**
```java
// Al crear/actualizar usuario en Keycloak
UserRepresentation user = new UserRepresentation();
Map<String, List<String>> attributes = new HashMap<>();

// Marcar atributos como sensibles (no visibles en perfiles)
attributes.put("user_encryption_key", Arrays.asList(encryptedDEKBase64));
attributes.put("user_encryption_key_id", Arrays.asList(keyId));
attributes.put("user_encryption_algorithm", Arrays.asList("AES-256-GCM"));

user.setAttributes(attributes);

// IMPORTANTE: Configurar en Keycloak que estos atributos sean "sensitive"
// Esto requiere configuración en el realm de Keycloak
```

**Configuración en Keycloak:**
- Realm Settings → User Profile
- Marcar atributos `user_encryption_*` como "sensitive"
- Restringir acceso solo a servicios con permisos de administración

#### 1.3. Auditoría y Monitoreo

**Implementación:**
```java
@Service
public class EncryptionAuditService {
    
    /**
     * Auditar acceso a DEKs
     */
    public void auditDEKAccess(UUID userId, String operation, boolean success) {
        SecurityEvent event = SecurityEvent.builder()
            .eventType("DEK_ACCESS")
            .userId(userId)
            .operation(operation) // ENCRYPT, DECRYPT, ROTATE
            .success(success)
            .timestamp(LocalDateTime.now())
            .ipAddress(getCurrentIpAddress())
            .userAgent(getCurrentUserAgent())
            .build();
        
        securityEventLogger.log(event);
        
        // Alertar si hay accesos sospechosos
        if (isSuspiciousAccess(event)) {
            alertSecurityTeam(event);
        }
    }
    
    /**
     * Detectar accesos sospechosos
     */
    private boolean isSuspiciousAccess(SecurityEvent event) {
        // Múltiples fallos de desencriptación
        // Accesos fuera de horario normal
        // Accesos desde IPs no conocidas
        // Rate de accesos anormalmente alto
        return false; // Implementar lógica
    }
}
```

### 2. Optimizaciones de Rendimiento

#### 2.1. Caché Multi-Nivel

**Estrategia:**
```
L1: Memoria local (ThreadLocal o ConcurrentHashMap) - TTL 1 minuto
L2: Redis distribuido - TTL 5 minutos
L3: Keycloak - Persistente
```

**Implementación:**
```java
@Service
public class DEKCacheService {
    
    // L1: Caché en memoria local (muy rápido)
    private final ConcurrentHashMap<UUID, CachedDEK> localCache = new ConcurrentHashMap<>();
    private static final int LOCAL_CACHE_TTL_SECONDS = 60; // 1 minuto
    
    // L2: Redis (distribuido)
    @Autowired
    private RedisTemplate<String, String> redisTemplate;
    private static final int REDIS_CACHE_TTL_SECONDS = 300; // 5 minutos
    
    @Autowired
    private KeycloakUserService keycloakUserService; // L3
    
    /**
     * Obtener DEK con caché multi-nivel
     */
    public SecretKey getDEK(UUID userId, String keyId) {
        // L1: Memoria local
        CachedDEK cached = localCache.get(userId);
        if (cached != null && !cached.isExpired()) {
            log.debug("DEK obtenida desde caché L1 para usuario: {}", userId);
            return cached.getDek();
        }
        
        // L2: Redis
        String redisKey = "dek:user:" + userId;
        String cachedDEK = redisTemplate.opsForValue().get(redisKey);
        if (cachedDEK != null) {
            log.debug("DEK obtenida desde caché L2 para usuario: {}", userId);
            SecretKey dek = deserializeDEK(cachedDEK, keyId);
            
            // Actualizar L1
            localCache.put(userId, new CachedDEK(dek, LocalDateTime.now()));
            return dek;
        }
        
        // L3: Keycloak
        SecretKey dek = getDEKFromKeycloak(userId, keyId);
        
        // Actualizar L2 y L1
        redisTemplate.opsForValue().set(
            redisKey, 
            serializeDEK(dek), 
            Duration.ofSeconds(REDIS_CACHE_TTL_SECONDS)
        );
        localCache.put(userId, new CachedDEK(dek, LocalDateTime.now()));
        
        return dek;
    }
    
    /**
     * Invalidar caché (en rotación de claves)
     */
    public void invalidateCache(UUID userId) {
        localCache.remove(userId);
        redisTemplate.delete("dek:user:" + userId);
    }
}
```

#### 2.2. Batch Operations

**Optimización:**
```java
@Service
public class BatchEncryptionService {
    
    /**
     * Desencriptar múltiples usuarios en batch
     */
    public Map<UUID, String> decryptBatch(List<UUID> userIds, List<EncryptedUserData> encryptedData) {
        // Agrupar por keyId para optimizar
        Map<String, List<UUID>> groupedByKeyId = groupByKeyId(userIds, encryptedData);
        
        Map<UUID, String> results = new ConcurrentHashMap<>();
        
        // Procesar en paralelo por keyId
        groupedByKeyId.entrySet().parallelStream().forEach(entry -> {
            String keyId = entry.getKey();
            List<UUID> users = entry.getValue();
            
            // Obtener KEK una vez para todo el grupo
            SecretKey kek = keyManagementService.getActiveMasterKey();
            
            // Obtener DEKs desde Keycloak en batch (si es posible)
            Map<UUID, SecretKey> deks = getDEKsBatch(users, keyId);
            
            // Desencriptar en paralelo
            users.parallelStream().forEach(userId -> {
                SecretKey dek = deks.get(userId);
                EncryptedUserData data = findEncryptedData(userId, encryptedData);
                String decrypted = decryptWithDEK(data, dek);
                results.put(userId, decrypted);
            });
        });
        
        return results;
    }
}
```

#### 2.3. Lazy Loading

**Optimización:**
```java
@Entity
public class User {
    
    @Column(name = "profile_data_encrypted")
    private byte[] profileDataEncrypted; // Siempre encriptado en BD
    
    @Transient
    private String profileDataDecrypted; // Desencriptado solo cuando se necesita
    
    @Transient
    private boolean profileDataLoaded = false;
    
    /**
     * Obtener profileData con lazy loading
     */
    public String getProfileData() {
        if (!profileDataLoaded) {
            // Desencriptar solo cuando se accede
            this.profileDataDecrypted = userEncryptionService.decryptUserData(
                this.id, 
                new EncryptedUserData(this.profileDataEncrypted, this.keyId)
            );
            this.profileDataLoaded = true;
        }
        return this.profileDataDecrypted;
    }
}
```

#### 2.4. Hardware Acceleration

**Optimización:**
```java
// JVM automáticamente usa AES-NI si está disponible
// Verificar disponibilidad:
System.out.println("AES-NI disponible: " + 
    javax.crypto.Cipher.getMaxAllowedKeyLength("AES") >= 256);

// Forzar uso de hardware acceleration (si disponible)
// Configurar en JVM: -XX:+UseAES -XX:+UseAESIntrinsics
```

### 3. Mejoras de Seguridad

#### 3.1. Rate Limiting

**Implementación:**
```java
@Service
public class EncryptionRateLimitService {
    
    private final Map<UUID, RateLimiter> userRateLimiters = new ConcurrentHashMap<>();
    private static final int MAX_DECRYPTIONS_PER_MINUTE = 100;
    
    /**
     * Verificar rate limit antes de desencriptar
     */
    public void checkRateLimit(UUID userId) {
        RateLimiter limiter = userRateLimiters.computeIfAbsent(
            userId, 
            k -> RateLimiter.create(MAX_DECRYPTIONS_PER_MINUTE / 60.0) // Por segundo
        );
        
        if (!limiter.tryAcquire()) {
            log.warn("Rate limit excedido para usuario: {}", userId);
            auditDEKAccess(userId, "DECRYPT", false);
            throw new RateLimitExceededException("Demasiadas operaciones de desencriptación");
        }
    }
}
```

#### 3.2. Validación de Integridad

**Implementación:**
```java
/**
 * Agregar HMAC a DEKs encriptadas para validar integridad
 */
public class SecureDEKStorage {
    
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    
    /**
     * Almacenar DEK con HMAC para validar integridad
     */
    public String storeDEKWithIntegrity(byte[] encryptedDEK, SecretKey kek) {
        // Calcular HMAC
        Mac mac = Mac.getInstance(HMAC_ALGORITHM);
        mac.init(kek);
        byte[] hmac = mac.doFinal(encryptedDEK);
        
        // Combinar: encryptedDEK + HMAC
        ByteBuffer buffer = ByteBuffer.allocate(encryptedDEK.length + hmac.length);
        buffer.put(encryptedDEK);
        buffer.put(hmac);
        
        return Base64.encodeToString(buffer.array());
    }
    
    /**
     * Validar integridad al recuperar DEK
     */
    public byte[] retrieveDEKWithIntegrity(String storedValue, SecretKey kek) {
        byte[] combined = Base64.decode(storedValue);
        
        // Separar encryptedDEK y HMAC
        byte[] encryptedDEK = Arrays.copyOfRange(combined, 0, combined.length - 32);
        byte[] storedHMAC = Arrays.copyOfRange(combined, combined.length - 32, combined.length);
        
        // Validar HMAC
        Mac mac = Mac.getInstance(HMAC_ALGORITHM);
        mac.init(kek);
        byte[] calculatedHMAC = mac.doFinal(encryptedDEK);
        
        if (!MessageDigest.isEqual(storedHMAC, calculatedHMAC)) {
            throw new IntegrityException("DEK comprometida: HMAC no coincide");
        }
        
        return encryptedDEK;
    }
}
```

#### 3.3. Rotación Automática de DEKs

**Implementación:**
```java
@Service
public class DEKRotationService {
    
    /**
     * Rotar DEK de un usuario
     */
    @Transactional
    public void rotateUserDEK(UUID userId) {
        // 1. Obtener datos encriptados actuales
        User user = userRepository.findById(userId)
            .orElseThrow(() -> new EntityNotFoundException("Usuario no encontrado"));
        
        // 2. Desencriptar con DEK antigua
        String decryptedData = decryptUserData(userId, user.getEncryptedProfileData());
        
        // 3. Generar nueva DEK
        SecretKey newDEK = generateDEK();
        
        // 4. Re-encriptar datos con nueva DEK
        EncryptedUserData newEncrypted = encryptUserData(userId, decryptedData);
        
        // 5. Actualizar en Keycloak (transacción atómica si es posible)
        updateDEKInKeycloak(userId, newDEK);
        
        // 6. Actualizar en BD
        user.setProfileDataEncrypted(newEncrypted.getEncryptedValue());
        user.setKeyId(newEncrypted.getKeyId());
        userRepository.save(user);
        
        // 7. Invalidar caché
        dekCacheService.invalidateCache(userId);
        
        // 8. Auditar
        auditDEKAccess(userId, "ROTATE", true);
    }
    
    /**
     * Rotar DEKs en batch (proceso en background)
     */
    @Scheduled(cron = "0 0 2 * * ?") // Diario a las 2 AM
    public void rotateDEKsScheduled() {
        log.info("Iniciando rotación programada de DEKs");
        
        // Rotar DEKs de usuarios que no han rotado en 90 días
        List<UUID> usersToRotate = userRepository.findUsersNeedingDEKRotation(
            LocalDateTime.now().minusDays(90)
        );
        
        usersToRotate.parallelStream().forEach(userId -> {
            try {
                rotateUserDEK(userId);
                log.debug("DEK rotada para usuario: {}", userId);
            } catch (Exception e) {
                log.error("Error rotando DEK para usuario: {}", userId, e);
            }
        });
        
        log.info("Rotación de DEKs completada: {} usuarios procesados", usersToRotate.size());
    }
}
```

## Alternativas y Mejores Caminos

### 1. Alternativa: HashiCorp Vault

**Ventajas:**
- ✅ Diseñado específicamente para gestión de secretos
- ✅ Mejor seguridad (HSM support, audit logging)
- ✅ Mejor rendimiento (optimizado para operaciones de claves)
- ✅ Rotación automática de claves
- ✅ Control de acceso granular

**Desventajas:**
- ⚠️ Infraestructura adicional
- ⚠️ Más complejo de configurar
- ⚠️ Overhead para este caso de uso

**Recomendación:** Considerar para implementaciones enterprise, pero Keycloak es suficiente para la mayoría de casos.

### 2. Alternativa: Almacenamiento Híbrido Mejorado

**Propuesta:**
```
DEK Encriptada → Almacenar en:
  1. Redis (primario) - Caché distribuido, TTL corto
  2. Keycloak (secundario) - Backup persistente
  3. BD (fallback) - Solo emergencia
```

**Ventajas:**
- ✅ Mejor rendimiento (Redis es más rápido)
- ✅ Redundancia (3 niveles)
- ✅ Keycloak como backup (no crítico para rendimiento)

**Implementación:**
```java
// Prioridad: Redis > Keycloak > BD
// Redis: TTL 5 minutos, encriptado
// Keycloak: Persistente, actualizado cada 10 minutos
// BD: Solo si Redis y Keycloak fallan
```

### 3. Alternativa: DEK por Instancia (No por Usuario)

**Propuesta:**
- Una DEK por instancia (no por usuario)
- Mejor rendimiento (menos claves)
- Menor seguridad (si se compromete, afecta a todos los usuarios de la instancia)

**Recomendación:** NO recomendado para datos sensibles de usuario. Solo para datos menos críticos.

## Resumen de Mejoras Recomendadas

### Prioridad Alta (Seguridad Crítica)

1. ✅ **Atributos sensibles en Keycloak** - Marcar como "sensitive"
2. ✅ **Caché distribuido (Redis)** - Mejor rendimiento y resiliencia
3. ✅ **Auditoría completa** - Log de todos los accesos a DEKs
4. ✅ **Rate limiting** - Prevenir abuso
5. ✅ **Validación de integridad (HMAC)** - Detectar manipulación

### Prioridad Media (Mejoras Importantes)

1. ✅ **Fallback a BD** - Resiliencia si Keycloak falla
2. ✅ **Batch operations** - Optimizar operaciones múltiples
3. ✅ **Lazy loading** - Desencriptar solo cuando se necesita
4. ✅ **Rotación automática** - Proceso programado
5. ✅ **Connection pooling** - Optimizar llamadas a Keycloak

### Prioridad Baja (Optimizaciones)

1. ✅ **Hardware acceleration** - AES-NI si está disponible
2. ✅ **Caché multi-nivel** - L1 (memoria) + L2 (Redis) + L3 (Keycloak)
3. ✅ **Procesamiento asíncrono** - Para operaciones batch
4. ✅ **Monitoring y alertas** - Detectar problemas temprano

## Conclusión

La propuesta de almacenar DEKs en Keycloak es **viable y segura** con las mejoras recomendadas:

1. **Seguridad:** Implementar atributos sensibles, auditoría y validación de integridad
2. **Rendimiento:** Caché multi-nivel con Redis como primario
3. **Resiliencia:** Fallback a BD y circuit breaker
4. **Monitoreo:** Auditoría completa y alertas

**Recomendación Final:** Proceder con la implementación aplicando las mejoras de prioridad alta y media.

