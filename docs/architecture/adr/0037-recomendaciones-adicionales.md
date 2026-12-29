# ADR-0037: Recomendaciones Adicionales de Arquitectura

## Estado

Aceptado

## Fecha

2024

## Contexto

Este documento recopila recomendaciones adicionales importantes para la arquitectura de BlockTics que complementan las decisiones ya documentadas.

## Recomendaciones Adicionales

### 1. API Versioning Strategy

**Estrategia:**
- **URL Versioning**: `/api/v1/`, `/api/v2/`
- **Header Versioning**: `Accept: application/vnd.blocktics.v1+json`
- **Backward Compatibility**: Mantener versiones anteriores durante deprecación
- **Deprecation Policy**: 6 meses de aviso antes de deprecar

**Ejemplo:**
```java
@RestController
@RequestMapping("/api/v1")
public class ContentControllerV1 {
    // ...
}

@RestController
@RequestMapping("/api/v2")
public class ContentControllerV2 {
    // ...
}
```

### 2. CORS y Seguridad de APIs

**Estrategia:**
- **CORS Configurado**: Permitir solo dominios específicos
- **CORS Preflight**: Cachear preflight requests
- **Origin Validation**: Validar origen en cada request
- **Credentials**: Soporte para cookies y headers de autenticación

**Ejemplo:**
```java
@Configuration
public class CorsConfig {
    
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(Arrays.asList("https://example.com"));
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE"));
        configuration.setAllowedHeaders(Arrays.asList("*"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);
        
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }
}
```

### 3. Gestión de Secretos

**Estrategia:**
- **Environment Variables**: Variables de entorno para secretos
- **Key Vault**: HashiCorp Vault o similar para secretos
- **Rotación**: Rotación periódica de secretos
- **Separación**: Secretos separados por ambiente

**Ejemplo:**
```java
@Configuration
public class SecretsConfig {
    
    @Value("${app.database.password}")
    private String dbPassword;
    
    @Value("${app.api.key}")
    private String apiKey;
    
    // Obtener desde Vault
    @Autowired
    private VaultTemplate vaultTemplate;
    
    public String getSecret(String path) {
        return vaultTemplate.read(path).getData().get("value");
    }
}
```

### 4. Estrategia de Deployment

**Estrategias:**
- **Blue-Green Deployment**: Para zero-downtime
- **Canary Deployment**: Para rollout gradual
- **Rollback**: Rollback rápido si hay problemas
- **Health Checks**: Health checks antes de marcar como ready

**Ejemplo:**
```yaml
# Kubernetes deployment
apiVersion: apps/v1
kind: Deployment
metadata:
  name: blocktics-api
spec:
  replicas: 3
  strategy:
    type: RollingUpdate
    rollingUpdate:
      maxSurge: 1
      maxUnavailable: 0
  template:
    spec:
      containers:
      - name: api
        image: blocktics/api:latest
        livenessProbe:
          httpGet:
            path: /actuator/health
            port: 8080
          initialDelaySeconds: 30
          periodSeconds: 10
        readinessProbe:
          httpGet:
            path: /actuator/health/readiness
            port: 8080
          initialDelaySeconds: 5
          periodSeconds: 5
```

### 5. Paginación y Límites de Queries

**Estrategia:**
- **Paginación Estándar**: Offset y limit
- **Cursor-based Pagination**: Para grandes datasets
- **Límites de Query**: Límites máximos de resultados
- **Default Limits**: Límites por defecto razonables

**Ejemplo:**
```java
@GetMapping("/contents")
public Page<Content> getContents(
    @RequestParam(defaultValue = "0") int page,
    @RequestParam(defaultValue = "20") int size,
    @RequestParam(required = false) String cursor
) {
    if (size > 100) {
        throw new ValidationException("Size cannot exceed 100");
    }
    
    if (cursor != null) {
        return contentService.getContentsByCursor(cursor, size);
    } else {
        return contentService.getContents(PageRequest.of(page, size));
    }
}
```

### 6. Internacionalización (i18n)

**Estrategia:**
- **Content i18n**: Contenidos multiidioma
- **UI i18n**: Interfaz multiidioma
- **Locale Detection**: Detección automática de locale
- **Fallback**: Fallback a idioma por defecto

**Ejemplo:**
```java
@Entity
public class Content {
    @Id
    private UUID id;
    
    private String locale; // es, en, zh-CN
    private String title;
    private String body;
    
    @ManyToOne
    private Content parent; // Contenido original
}
```

### 7. Gestión de Dependencias y Actualizaciones

**Estrategia:**
- **Dependency Updates**: Actualizaciones regulares de dependencias
- **Security Patches**: Aplicar patches de seguridad inmediatamente
- **Version Pinning**: Pinning de versiones para estabilidad
- **Dependency Scanning**: Escaneo de vulnerabilidades

**Herramientas:**
- **Dependabot**: Para actualizaciones automáticas
- **OWASP Dependency-Check**: Para escaneo de vulnerabilidades
- **Snyk**: Para monitoreo de dependencias

### 8. Performance Testing Strategy

**Estrategia:**
- **Load Testing**: Pruebas de carga regulares
- **Stress Testing**: Pruebas de estrés
- **Performance Baselines**: Líneas base de performance
- **Continuous Monitoring**: Monitoreo continuo de performance

**Herramientas:**
- **JMeter**: Para load testing
- **Gatling**: Para performance testing
- **k6**: Para load testing moderno

### 9. Estrategia de Queue y Procesamiento Asíncrono

**Estrategia:**
- **Message Queue**: Para procesamiento asíncrono
- **Job Processing**: Procesamiento de trabajos en background
- **Retry Logic**: Retry automático para trabajos fallidos
- **Dead Letter Queue**: Cola para trabajos fallidos

**Herramientas:**
- **Cola de mensajes enterprise**: Message broker para procesamiento asíncrono
- **Redis Queue**: Para queues simples

### 10. Documentación de APIs

**Estrategia:**
- **OpenAPI/Swagger**: Documentación automática de REST APIs
- **GraphQL Schema**: Documentación de GraphQL schema
- **API Examples**: Ejemplos de uso de APIs
- **Changelog**: Changelog de cambios en APIs

**Herramientas:**
- **Springdoc OpenAPI**: Para documentación automática
- **GraphQL Playground**: Para explorar GraphQL

### 11. Estrategia de Rollback

**Estrategia:**
- **Versioned Deployments**: Deployments versionados
- **Quick Rollback**: Rollback rápido en caso de problemas
- **Database Migrations**: Migraciones reversibles
- **Backup Before Deploy**: Backup antes de deploy

### 12. Gestión de Sesiones y Tokens

**Estrategia:**
- **JWT Tokens**: Tokens JWT para autenticación
- **Token Refresh**: Refresh tokens para renovación
- **Session Management**: Gestión de sesiones
- **Token Revocation**: Revocación de tokens

**Ejemplo:**
```java
@Service
public class TokenService {
    
    public String generateAccessToken(User user) {
        return Jwts.builder()
            .setSubject(user.getId().toString())
            .setExpiration(Date.from(Instant.now().plus(Duration.ofHours(1))))
            .signWith(SignatureAlgorithm.HS256, secretKey)
            .compact();
    }
    
    public String generateRefreshToken(User user) {
        return Jwts.builder()
            .setSubject(user.getId().toString())
            .setExpiration(Date.from(Instant.now().plus(Duration.ofDays(30))))
            .signWith(SignatureAlgorithm.HS256, refreshSecretKey)
            .compact();
    }
}
```

### 13. Estrategia de Búsqueda y Filtrado Avanzado

**Estrategia:**
- **Full-Text Search**: Búsqueda full-text en OpenSearch
- **Faceted Search**: Búsqueda con facetas
- **Filtering**: Filtrado avanzado
- **Sorting**: Ordenamiento flexible

**Ejemplo:**
```java
@Service
public class AdvancedSearchService {
    
    public SearchResult<Content> search(SearchQuery query) {
        NativeSearchQueryBuilder builder = new NativeSearchQueryBuilder();
        
        // Full-text search
        if (query.getTerm() != null) {
            builder.withQuery(QueryBuilders.multiMatchQuery(
                query.getTerm(), "title", "body"
            ));
        }
        
        // Filtering
        if (query.getFilters() != null) {
            query.getFilters().forEach((key, value) -> {
                builder.withFilter(QueryBuilders.termQuery(key, value));
            });
        }
        
        // Sorting
        if (query.getSort() != null) {
            builder.withSort(SortBuilders.fieldSort(query.getSort()));
        }
        
        return elasticsearchTemplate.search(builder.build(), Content.class);
    }
}
```

### 14. Disaster Recovery

**Estrategia:**
- **Backup Strategy**: Estrategia de backups
- **Recovery Plan**: Plan de recuperación documentado
- **Recovery Testing**: Pruebas de recuperación regulares
- **RTO/RPO**: Objetivos de tiempo y punto de recuperación

### 15. Rate Limiting Detallado

**Estrategia:**
- **Per-User Rate Limiting**: Rate limiting por usuario
- **Per-IP Rate Limiting**: Rate limiting por IP
- **Per-Endpoint Rate Limiting**: Rate limiting por endpoint
- **Burst Protection**: Protección contra bursts

**Ejemplo:**
```java
@Component
public class DetailedRateLimiter {
    
    private final Map<String, RateLimitInfo> rateLimits = new ConcurrentHashMap<>();
    
    public void checkRateLimit(String userId, String ipAddress, String endpoint) {
        // Rate limiting por usuario
        String userKey = "user:" + userId + ":" + endpoint;
        checkRateLimit(userKey, 100, Duration.ofMinutes(1));
        
        // Rate limiting por IP
        String ipKey = "ip:" + ipAddress + ":" + endpoint;
        checkRateLimit(ipKey, 200, Duration.ofMinutes(1));
    }
}
```

## Consecuencias

### Positivas
- **Arquitectura Completa**: Cobertura completa de aspectos importantes
- **Mejores Prácticas**: Implementación de mejores prácticas
- **Escalabilidad**: Preparado para escalar
- **Mantenibilidad**: Fácil de mantener

### Negativas
- **Complejidad**: Sistema más complejo
- **Overhead**: Algunos aspectos pueden agregar overhead

### Mitigaciones
- Implementación gradual
- Priorización de aspectos críticos
- Monitoreo y ajuste continuo

## Notas

- Estas recomendaciones complementan las decisiones ya documentadas
- Implementación gradual según necesidades
- Priorización basada en requisitos del proyecto
- Revisión y actualización periódica

