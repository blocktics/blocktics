# ADR-0047: Revisión de Resiliencia y Manejo de Fallos

## Estado

Aceptado

## Fecha

2025-01-11

## Contexto

Con la implementación de encriptación de datos de usuario (ADR-0045) y optimizaciones de búsquedas (ADR-0046), es crítico revisar que todos los componentes estén preparados para responder frente a fallos de manera robusta y resiliente.

**Requisitos de Resiliencia:**
- Manejo de errores en todos los servicios
- Circuit Breaker para servicios externos (Keycloak)
- Retry Logic con backoff exponencial
- Fallbacks cuando sea posible
- Validaciones en todas las capas
- Logging y monitoreo adecuado
- Timeouts configurados
- Manejo de casos edge

## Revisión de Componentes

### 1. UserEncryptionService

#### ✅ Fortalezas Actuales

1. **Caché en memoria local**:
   - ✅ TTL de 1 minuto (evita datos obsoletos)
   - ✅ Limpieza automática de entradas expiradas
   - ✅ Manejo de caché expirado

2. **Rate Limiting**:
   - ✅ Límite de 100 desencriptaciones/minuto por usuario
   - ✅ Prevención de abuso
   - ✅ Auditoría de rate limit excedido

3. **Estrategia Multi-Nivel**:
   - ✅ Caché local → Keycloak → BD (fallback)
   - ✅ Manejo de excepciones en cada nivel
   - ✅ Logging de fallos

4. **Validación de Integridad**:
   - ✅ HMAC para validar integridad de DEKs
   - ✅ Validación de keyId
   - ✅ Detección de manipulación

5. **Auditoría**:
   - ✅ Logging de todas las operaciones
   - ✅ Eventos de seguridad
   - ✅ Registro de accesos exitosos y fallidos

#### ⚠️ Mejoras Necesarias

1. **Manejo de Fallos de Keycloak**:
   - ⚠️ **MEJORA**: Agregar Circuit Breaker para llamadas a Keycloak
   - ⚠️ **MEJORA**: Implementar retry con backoff exponencial
   - ⚠️ **MEJORA**: Timeout configurable para llamadas a Keycloak

2. **Fallback a BD**:
   - ⚠️ **MEJORA**: Implementar fallback real a BD (actualmente retorna null)
   - ⚠️ **MEJORA**: Validar que fallback funciona correctamente

3. **Manejo de Datos Corruptos**:
   - ⚠️ **MEJORA**: Validar datos antes de desencriptar
   - ⚠️ **MEJORA**: Manejar casos donde datos están corruptos
   - ⚠️ **MEJORA**: Recuperación de datos corruptos

4. **Validaciones de Entrada**:
   - ⚠️ **MEJORA**: Validar userId no null
   - ⚠️ **MEJORA**: Validar datos encriptados no vacíos
   - ⚠️ **MEJORA**: Validar formato de datos encriptados

5. **Límites de Recursos**:
   - ⚠️ **MEJORA**: Límite de tamaño de caché
   - ⚠️ **MEJORA**: Límite de memoria para DEKs
   - ⚠️ **MEJORA**: Monitoreo de uso de memoria

### 2. KeycloakUserService

#### ✅ Fortalezas Actuales

1. **Circuit Breaker**:
   - ✅ Implementado para llamadas a Keycloak
   - ✅ Prevención de cascading failures
   - ✅ Fallback cuando Keycloak está caído

2. **Retry Logic**:
   - ✅ Implementado con máximo de 3 reintentos
   - ✅ Manejo de errores transitorios
   - ✅ Logging de reintentos

3. **Manejo de Errores**:
   - ✅ Try-catch en operaciones críticas
   - ✅ Logging de errores
   - ✅ Excepciones descriptivas

4. **Validaciones**:
   - ✅ Validación de unicidad de username y email
   - ✅ Validación de existencia de instancia
   - ✅ Validación de datos de entrada

5. **Cierre de Recursos**:
   - ✅ Cierre de clientes Keycloak en finally
   - ✅ Manejo de excepciones en cierre

#### ⚠️ Mejoras Necesarias

1. **Timeouts**:
   - ⚠️ **MEJORA**: Timeout configurable para llamadas a Keycloak
   - ⚠️ **MEJORA**: Timeout para operaciones de sincronización
   - ⚠️ **MEJORA**: Timeout para operaciones batch

2. **Validaciones Adicionales**:
   - ⚠️ **MEJORA**: Validar formato de email
   - ⚠️ **MEJORA**: Validar formato de username
   - ⚠️ **MEJORA**: Validar longitud de campos

3. **Manejo de Sincronización**:
   - ⚠️ **MEJORA**: Manejar casos donde Keycloak y BD están desincronizados
   - ⚠️ **MEJORA**: Proceso de reconciliación
   - ⚠️ **MEJORA**: Detección de inconsistencias

4. **Operaciones Batch**:
   - ⚠️ **MEJORA**: Manejo de errores parciales en operaciones batch
   - ⚠️ **MEJORA**: Rollback de operaciones batch fallidas
   - ⚠️ **MEJORA**: Retry de operaciones individuales en batch

5. **Manejo de Datos Encriptados**:
   - ⚠️ **MEJORA**: Manejo de errores de desencriptación en findDetailById
   - ⚠️ **MEJORA**: Fallback cuando desencriptación falla
   - ⚠️ **MEJORA**: Validación de datos encriptados antes de desencriptar

### 3. Servicios de Búsqueda Optimizados

#### ✅ Fortalezas Actuales

1. **Proyecciones JPA**:
   - ✅ No cargan datos encriptados innecesariamente
   - ✅ Consultas optimizadas
   - ✅ Menor uso de memoria

2. **Manejo de Errores**:
   - ✅ Try-catch en operaciones de búsqueda
   - ✅ Logging de errores
   - ✅ Excepciones descriptivas

#### ⚠️ Mejoras Necesarias

1. **Validaciones de Entrada**:
   - ⚠️ **MEJORA**: Validar instanceId no null
   - ⚠️ **MEJORA**: Validar pageable no null
   - ⚠️ **MEJORA**: Validar límites de paginación

2. **Manejo de Resultados Vacíos**:
   - ⚠️ **MEJORA**: Manejar casos donde no hay resultados
   - ⚠️ **MEJORA**: Retornar página vacía en lugar de error
   - ⚠️ **MEJORA**: Logging de búsquedas sin resultados

3. **Timeouts de Consultas**:
   - ⚠️ **MEJORA**: Timeout configurable para consultas largas
   - ⚠️ **MEJORA**: Cancelación de consultas lentas
   - ⚠️ **MEJORA**: Monitoreo de consultas lentas

4. **Caché de Resultados**:
   - ⚠️ **MEJORA**: Caché de resultados de búsqueda
   - ⚠️ **MEJORA**: Invalidación de caché al actualizar usuarios
   - ⚠️ **MEJORA**: TTL para caché de búsquedas

## Mejoras Propuestas

### 1. Circuit Breaker para UserEncryptionService

```java
@Service
public class UserEncryptionService {
    
    private final CircuitBreakerService circuitBreakerService;
    private static final String KEYCLOAK_SERVICE_NAME = "keycloak";
    
    private SecretKey getDEKFromKeycloak(UUID userId, String keyId) {
        return circuitBreakerService.execute(KEYCLOAK_SERVICE_NAME, () -> {
            try {
                // Lógica de obtención de DEK desde Keycloak
                return getDEKFromKeycloakInternal(userId, keyId);
            } catch (Exception e) {
                log.warn("Error obteniendo DEK desde Keycloak, usando fallback: {}", e.getMessage());
                // Fallback a BD
                return getDEKFromDatabase(userId, keyId);
            }
        });
    }
}
```

### 2. Retry con Backoff Exponencial

```java
@Service
public class UserEncryptionService {
    
    private final RetryService retryService;
    private static final int MAX_RETRIES = 3;
    
    private SecretKey getDEKFromKeycloakWithRetry(UUID userId, String keyId) {
        return retryService.executeWithRetry(
            () -> getDEKFromKeycloakInternal(userId, keyId),
            MAX_RETRIES,
            Duration.ofSeconds(1), // Initial delay
            Duration.ofSeconds(10) // Max delay
        );
    }
}
```

### 3. Timeouts Configurables

```java
@Configuration
public class KeycloakConfig {
    
    @Value("${keycloak.timeout.connect:5000}")
    private int connectTimeout;
    
    @Value("${keycloak.timeout.read:10000}")
    private int readTimeout;
    
    @Bean
    public Keycloak keycloakClient() {
        return KeycloakBuilder.builder()
            .serverUrl(serverUrl)
            .realm(realm)
            .clientId(clientId)
            .clientSecret(clientSecret)
            .connectTimeout(connectTimeout)
            .readTimeout(readTimeout)
            .build();
    }
}
```

### 4. Validaciones Mejoradas

```java
@Service
public class UserEncryptionService {
    
    public EncryptedUserData encryptUserData(UUID userId, String plainText) {
        // Validaciones de entrada
        if (userId == null) {
            throw new IllegalArgumentException("userId no puede ser null");
        }
        if (plainText == null || plainText.trim().isEmpty()) {
            throw new IllegalArgumentException("plainText no puede ser null o vacío");
        }
        if (plainText.length() > MAX_PLAINTEXT_LENGTH) {
            throw new IllegalArgumentException("plainText excede longitud máxima: " + MAX_PLAINTEXT_LENGTH);
        }
        
        // Resto de la lógica...
    }
    
    public String decryptUserData(UUID userId, EncryptedUserData encryptedData) {
        // Validaciones de entrada
        if (userId == null) {
            throw new IllegalArgumentException("userId no puede ser null");
        }
        if (encryptedData == null) {
            throw new IllegalArgumentException("encryptedData no puede ser null");
        }
        if (encryptedData.getEncryptedValue() == null || encryptedData.getEncryptedValue().length == 0) {
            throw new IllegalArgumentException("encryptedValue no puede ser null o vacío");
        }
        if (encryptedData.getIv() == null || encryptedData.getIv().length == 0) {
            throw new IllegalArgumentException("iv no puede ser null o vacío");
        }
        
        // Resto de la lógica...
    }
}
```

### 5. Fallback Real a BD

```java
@Service
public class UserEncryptionService {
    
    private final EncryptedFieldRepository encryptedFieldRepository;
    
    private SecretKey getDEKFromDatabase(UUID userId, String keyId) {
        try {
            log.debug("Intentando obtener DEK desde BD (fallback) para usuario: {}", userId);
            
            // Buscar DEK en tabla encrypted_fields
            Optional<EncryptedField> field = encryptedFieldRepository
                .findByEntityTypeAndEntityIdAndFieldName("USER", userId, "dek");
            
            if (field.isEmpty()) {
                log.debug("DEK no encontrada en BD para usuario: {}", userId);
                return null;
            }
            
            EncryptedField encryptedField = field.get();
            
            // Validar keyId si se proporciona
            if (keyId != null && !keyId.equals(encryptedField.getKeyId())) {
                throw new EncryptionException("KeyId no coincide para usuario: " + userId);
            }
            
            // Desencriptar DEK con KEK
            SecretKey kek = keyManagementService.getActiveMasterKey();
            SecretKey dek = decryptDEK(encryptedField.getEncryptedDEK(), kek);
            
            log.info("DEK obtenida desde BD (fallback) para usuario: {}", userId);
            return dek;
            
        } catch (Exception e) {
            log.error("Error obteniendo DEK desde BD para usuario: {}", userId, e);
            throw new EncryptionException("Error obteniendo DEK desde BD: " + e.getMessage(), e);
        }
    }
}
```

### 6. Manejo de Datos Corruptos

```java
@Service
public class UserEncryptionService {
    
    public String decryptUserData(UUID userId, EncryptedUserData encryptedData) {
        try {
            // Validar formato de datos encriptados
            validateEncryptedData(encryptedData);
            
            // Obtener DEK
            SecretKey dek = getDEK(userId, encryptedData.getKeyId());
            
            // Desencriptar con manejo de errores
            try {
                return decryptWithDEK(encryptedData.getEncryptedValue(), dek, encryptedData.getIv());
            } catch (javax.crypto.AEADBadTagException e) {
                log.error("Error de autenticación al desencriptar datos para usuario: {}", userId, e);
                throw new IntegrityException("Datos corruptos o manipulados para usuario: " + userId, e);
            } catch (javax.crypto.BadPaddingException e) {
                log.error("Error de padding al desencriptar datos para usuario: {}", userId, e);
                throw new IntegrityException("Datos corruptos para usuario: " + userId, e);
            }
            
        } catch (IntegrityException e) {
            // Re-lanzar excepciones de integridad
            throw e;
        } catch (Exception e) {
            log.error("Error desencriptando datos para usuario: {}", userId, e);
            throw new EncryptionException("Error desencriptando datos: " + e.getMessage(), e);
        }
    }
    
    private void validateEncryptedData(EncryptedUserData encryptedData) {
        if (encryptedData.getEncryptedValue() == null || encryptedData.getEncryptedValue().length == 0) {
            throw new IllegalArgumentException("encryptedValue no puede ser null o vacío");
        }
        if (encryptedData.getIv() == null || encryptedData.getIv().length != 12) {
            throw new IllegalArgumentException("iv debe ser de 12 bytes para GCM");
        }
        if (encryptedData.getKeyId() == null || encryptedData.getKeyId().trim().isEmpty()) {
            throw new IllegalArgumentException("keyId no puede ser null o vacío");
        }
    }
}
```

### 7. Límites de Recursos

```java
@Service
public class UserEncryptionService {
    
    private static final int MAX_CACHE_SIZE = 10000; // Máximo 10,000 usuarios en caché
    private static final long MAX_MEMORY_BYTES = 100 * 1024 * 1024; // 100 MB máximo
    
    private final ConcurrentHashMap<UUID, CachedDEK> localCache = new ConcurrentHashMap<>();
    
    private SecretKey getDEK(UUID userId, String keyId) {
        // Limpiar caché si excede tamaño máximo
        if (localCache.size() >= MAX_CACHE_SIZE) {
            log.warn("Caché de DEKs excede tamaño máximo, limpiando entradas expiradas");
            cleanExpiredCache();
            
            // Si aún excede, remover entradas más antiguas
            if (localCache.size() >= MAX_CACHE_SIZE) {
                evictOldestEntries(MAX_CACHE_SIZE / 10); // Remover 10% más antiguas
            }
        }
        
        // Resto de la lógica...
    }
    
    private void evictOldestEntries(int count) {
        localCache.entrySet().stream()
            .sorted(Comparator.comparing(e -> e.getValue().getCachedAt()))
            .limit(count)
            .forEach(e -> localCache.remove(e.getKey()));
    }
}
```

### 8. Monitoreo y Alertas

```java
@Service
public class UserEncryptionService {
    
    private final MeterRegistry meterRegistry;
    
    public String decryptUserData(UUID userId, EncryptedUserData encryptedData) {
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            // Lógica de desencriptación
            String result = decryptUserDataInternal(userId, encryptedData);
            
            // Métricas de éxito
            meterRegistry.counter("user.encryption.decrypt.success", "userId", userId.toString()).increment();
            sample.stop(meterRegistry.timer("user.encryption.decrypt.duration", "status", "success"));
            
            return result;
            
        } catch (Exception e) {
            // Métricas de error
            meterRegistry.counter("user.encryption.decrypt.error", 
                "userId", userId.toString(), 
                "error", e.getClass().getSimpleName()).increment();
            sample.stop(meterRegistry.timer("user.encryption.decrypt.duration", "status", "error"));
            
            // Alertar si es crítico
            if (e instanceof IntegrityException) {
                alertSecurityTeam("Integrity violation detected for user: " + userId);
            }
            
            throw e;
        }
    }
}
```

## Plan de Implementación

### Fase 1: Validaciones y Manejo de Errores (Prioridad Alta)
1. ✅ Agregar validaciones de entrada en UserEncryptionService
2. ✅ Agregar validaciones de entrada en KeycloakUserService
3. ✅ Mejorar manejo de excepciones
4. ✅ Agregar logging detallado

### Fase 2: Circuit Breaker y Retry (Prioridad Alta)
1. ✅ Agregar Circuit Breaker para llamadas a Keycloak en UserEncryptionService
2. ✅ Agregar Retry con backoff exponencial
3. ✅ Configurar timeouts

### Fase 3: Fallbacks (Prioridad Media)
1. ✅ Implementar fallback real a BD
2. ✅ Validar que fallback funciona correctamente
3. ✅ Agregar tests de fallback

### Fase 4: Límites y Monitoreo (Prioridad Media)
1. ✅ Agregar límites de recursos
2. ✅ Implementar monitoreo y métricas
3. ✅ Agregar alertas

### Fase 5: Manejo de Datos Corruptos (Prioridad Baja)
1. ✅ Validar datos antes de desencriptar
2. ✅ Manejar casos de datos corruptos
3. ✅ Proceso de recuperación

## Conclusión

Los componentes implementados tienen una base sólida de resiliencia, pero requieren mejoras en:

1. **Validaciones**: Agregar validaciones más exhaustivas
2. **Circuit Breaker**: Extender a UserEncryptionService
3. **Retry**: Mejorar con backoff exponencial
4. **Fallbacks**: Implementar fallback real a BD
5. **Timeouts**: Configurar timeouts apropiados
6. **Monitoreo**: Agregar métricas y alertas
7. **Límites**: Implementar límites de recursos

**Prioridad**: Implementar mejoras de Fase 1 y Fase 2 primero (críticas para producción).

