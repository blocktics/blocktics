# ADR-0025: Resiliencia con Caché como Capa de Fallback

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita máxima resiliencia. El sistema debe poder responder incluso cuando los servicios estén caídos. Una capa de caché intermedia entre la capa que conecta con la persistencia permite seguir trabajando en consultas mientras el servicio es restaurado.

Requisitos:
- Resiliencia máxima
- Capacidad de responder cuando servicios están caídos
- Caché como capa de fallback
- Continuidad de servicio durante fallos
- Recuperación automática

## Decisión

Implementar **sistema de resiliencia** con **caché como capa de fallback** y **circuit breakers** para manejar fallos de servicios.

### Arquitectura de Resiliencia

```
┌─────────────────────────────────────┐
│   Frontend                           │
└──────────────┬──────────────────────┘
               │
               ▼
┌─────────────────────────────────────┐
│   API Layer                          │
│   - Circuit Breaker                  │
│   - Retry Logic                      │
└──────────────┬──────────────────────┘
               │
               ▼
┌─────────────────────────────────────┐
│   Cache Layer (Fallback)            │
│   - Redis (Primary)                 │
│   - Local Cache (Secondary)         │
└──────────────┬──────────────────────┘
               │
               ▼
┌─────────────────────────────────────┐
│   Persistence Layer                 │
│   - Database                         │
│   - Fallback Detection               │
└─────────────────────────────────────┘
```

### Capa de Caché Intermedia

#### 1. Caché Multi-Nivel

```java
@Service
public class ResilientContentService {
    
    @Autowired
    private RedisCacheService redisCache;
    
    @Autowired
    private LocalCacheService localCache;
    
    @Autowired
    private ContentRepository contentRepository;
    
    @Autowired
    private CircuitBreakerService circuitBreaker;
    
    public Content getContent(UUID id) {
        // 1. Intentar desde caché local (más rápido)
        Content content = localCache.get("content:" + id);
        if (content != null) {
            return content;
        }
        
        // 2. Intentar desde Redis
        content = redisCache.get("content:" + id);
        if (content != null) {
            // Actualizar caché local
            localCache.put("content:" + id, content);
            return content;
        }
        
        // 3. Intentar desde base de datos con circuit breaker
        try {
            content = circuitBreaker.execute(() -> {
                return contentRepository.findById(id)
                    .orElseThrow(() -> new ContentNotFoundException(id));
            });
            
            // Guardar en caché
            redisCache.put("content:" + id, content, Duration.ofHours(1));
            localCache.put("content:" + id, content, Duration.ofMinutes(5));
            
            return content;
        } catch (CircuitBreakerOpenException e) {
            // Circuit breaker abierto, usar caché stale
            return getStaleContent(id);
        } catch (Exception e) {
            // Error, intentar caché stale
            return getStaleContent(id);
        }
    }
    
    private Content getStaleContent(UUID id) {
        // Intentar obtener versión stale desde caché
        Content staleContent = redisCache.getStale("content:" + id);
        if (staleContent != null) {
            // Marcar como stale
            staleContent.setStale(true);
            return staleContent;
        }
        
        throw new ServiceUnavailableException("Content service unavailable");
    }
}
```

#### 2. Circuit Breaker

```java
@Service
public class CircuitBreakerService {
    
    private final Map<String, CircuitBreakerState> circuitBreakers = new ConcurrentHashMap<>();
    
    public <T> T execute(String serviceName, Supplier<T> operation) {
        CircuitBreakerState state = circuitBreakers.computeIfAbsent(
            serviceName,
            k -> new CircuitBreakerState()
        );
        
        // Verificar estado del circuit breaker
        if (state.isOpen()) {
            if (state.shouldAttemptReset()) {
                state.setHalfOpen();
            } else {
                throw new CircuitBreakerOpenException(serviceName);
            }
        }
        
        try {
            T result = operation.get();
            
            // Operación exitosa
            state.recordSuccess();
            return result;
            
        } catch (Exception e) {
            // Operación fallida
            state.recordFailure();
            throw e;
        }
    }
    
    private static class CircuitBreakerState {
        private State state = State.CLOSED;
        private int failureCount = 0;
        private long lastFailureTime = 0;
        private static final int FAILURE_THRESHOLD = 5;
        private static final long TIMEOUT_MS = 60000; // 1 minuto
        
        enum State {
            CLOSED,   // Normal operation
            OPEN,     // Circuit breaker open, reject requests
            HALF_OPEN // Testing if service recovered
        }
        
        public boolean isOpen() {
            return state == State.OPEN;
        }
        
        public void setHalfOpen() {
            state = State.HALF_OPEN;
            failureCount = 0;
        }
        
        public void recordSuccess() {
            if (state == State.HALF_OPEN) {
                state = State.CLOSED;
            }
            failureCount = 0;
        }
        
        public void recordFailure() {
            failureCount++;
            lastFailureTime = System.currentTimeMillis();
            
            if (failureCount >= FAILURE_THRESHOLD) {
                state = State.OPEN;
            }
        }
        
        public boolean shouldAttemptReset() {
            return System.currentTimeMillis() - lastFailureTime > TIMEOUT_MS;
        }
    }
}
```

#### 3. Caché con TTL y Stale-While-Revalidate

```java
@Service
public class ResilientCacheService {
    
    @Autowired
    private RedisTemplate<String, Object> redisTemplate;
    
    public <T> T get(String key, Class<T> type) {
        // Intentar obtener valor fresco
        T value = getFresh(key, type);
        if (value != null) {
            return value;
        }
        
        // Intentar obtener valor stale
        return getStale(key, type);
    }
    
    private <T> T getFresh(String key, Class<T> type) {
        CacheEntry entry = getCacheEntry(key);
        if (entry == null) {
            return null;
        }
        
        // Verificar si está fresco
        if (entry.isFresh()) {
            return entry.getValue(type);
        }
        
        // Si está stale pero aún válido, intentar revalidar en background
        if (entry.isStaleButValid()) {
            revalidateInBackground(key);
            return entry.getValue(type);
        }
        
        return null;
    }
    
    private <T> T getStale(String key, Class<T> type) {
        CacheEntry entry = getCacheEntry(key);
        if (entry != null && entry.isStaleButValid()) {
            return entry.getValue(type);
        }
        return null;
    }
    
    public void put(String key, Object value, Duration ttl, Duration staleTtl) {
        CacheEntry entry = new CacheEntry(
            value,
            System.currentTimeMillis(),
            ttl.toMillis(),
            staleTtl.toMillis()
        );
        
        redisTemplate.opsForValue().set(
            key,
            serialize(entry),
            Duration.ofMillis(ttl.toMillis() + staleTtl.toMillis())
        );
    }
    
    private void revalidateInBackground(String key) {
        // Revalidar en background sin bloquear
        CompletableFuture.runAsync(() -> {
            try {
                // Obtener datos frescos desde fuente
                Object freshValue = refreshValue(key);
                
                // Actualizar caché
                put(key, freshValue, Duration.ofHours(1), Duration.ofHours(1));
            } catch (Exception e) {
                // Log error pero no fallar
                log.error("Error revalidating cache for key: " + key, e);
            }
        });
    }
}
```

#### 4. Health Checks y Auto-Recovery

```java
@Component
public class ServiceHealthMonitor {
    
    @Autowired
    private CircuitBreakerService circuitBreaker;
    
    @Scheduled(fixedDelay = 30000) // Cada 30 segundos
    public void checkServiceHealth() {
        // Verificar salud de servicios
        checkDatabaseHealth();
        checkRedisHealth();
        checkExternalServicesHealth();
    }
    
    private void checkDatabaseHealth() {
        try {
            // Health check simple
            databaseRepository.count();
            circuitBreaker.recordSuccess("database");
        } catch (Exception e) {
            circuitBreaker.recordFailure("database");
            log.error("Database health check failed", e);
        }
    }
    
    private void checkRedisHealth() {
        try {
            redisTemplate.hasKey("health:check");
            circuitBreaker.recordSuccess("redis");
        } catch (Exception e) {
            circuitBreaker.recordFailure("redis");
            log.error("Redis health check failed", e);
        }
    }
}
```

#### 5. Retry Logic con Exponential Backoff

```java
@Service
public class ResilientApiClient {
    
    public <T> T executeWithRetry(Supplier<T> operation, int maxRetries) {
        int retries = 0;
        long delay = 100; // 100ms inicial
        
        while (retries < maxRetries) {
            try {
                return operation.get();
            } catch (Exception e) {
                retries++;
                
                if (retries >= maxRetries) {
                    throw new MaxRetriesExceededException(e);
                }
                
                // Exponential backoff
                delay = delay * 2;
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException(ie);
                }
            }
        }
        
        throw new MaxRetriesExceededException();
    }
}
```

### Estrategia de Fallback

#### 1. Fallback Levels

```
Level 1: Fresh Cache (Redis)
  ↓ (if unavailable)
Level 2: Stale Cache (Redis with stale-while-revalidate)
  ↓ (if unavailable)
Level 3: Local Cache (In-memory)
  ↓ (if unavailable)
Level 4: Database (with circuit breaker)
  ↓ (if unavailable)
Level 5: Stale Data from Cache (last resort)
```

#### 2. Graceful Degradation

```java
@Service
public class ResilientContentService {
    
    public Content getContent(UUID id) {
        try {
            // Intentar obtener contenido normal
            return getContentNormal(id);
        } catch (ServiceUnavailableException e) {
            // Servicio no disponible, usar modo degradado
            return getContentDegraded(id);
        }
    }
    
    private Content getContentDegraded(UUID id) {
        // Intentar obtener desde caché stale
        Content staleContent = cacheService.getStale("content:" + id, Content.class);
        
        if (staleContent != null) {
            // Marcar como modo degradado
            staleContent.setDegradedMode(true);
            staleContent.setWarning("Showing cached content. Service may be temporarily unavailable.");
            return staleContent;
        }
        
        // Último recurso: contenido genérico
        return createGenericContent(id);
    }
}
```

## Consecuencias

### Positivas
- **Máxima Resiliencia**: Sistema sigue funcionando durante fallos
- **Continuidad**: Servicio continúa con caché durante fallos
- **Recuperación Automática**: Auto-recuperación cuando servicios se restablecen
- **Experiencia de Usuario**: Usuarios no perciben fallos

### Negativas
- **Complejidad**: Sistema más complejo con múltiples capas
- **Caché Stale**: Puede mostrar datos no actualizados
- **Almacenamiento**: Requiere espacio para caché

### Mitigaciones
- Caché con TTL apropiado
- Stale-while-revalidate para actualización en background
- Monitoring de salud de servicios
- Documentación clara de comportamiento

## Implementación

### Herramientas

**Caché:**
- **Redis**: Para caché distribuida
- **Caffeine**: Para caché local (opcional)

**Resiliencia:**
- **Circuit Breaker**: Implementación propia o Resilience4j
- **Retry Logic**: Implementación propia
- **Health Checks**: Spring Boot Actuator

## Notas

- Caché debe tener TTL apropiado
- Stale-while-revalidate para mejor UX
- Circuit breakers deben ser configurables
- Health checks deben ser regulares
- Documentar comportamiento de fallback

