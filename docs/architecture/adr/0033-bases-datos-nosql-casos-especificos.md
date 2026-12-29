# ADR-0033: Bases de Datos NoSQL para Casos Específicos de Performance

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita optimizar el rendimiento en casos específicos donde las bases de datos relacionales pueden no ser la mejor opción. Aunque la base de datos principal (PostgreSQL, MySQL, MariaDB) es relacional, podemos usar bases de datos NoSQL independientemente cuando aporten mejor rendimiento en casos específicos.

**Nota Importante:** Las bases de datos NoSQL **NO están en el estado inicial** del proyecto. Se implementarán solo cuando se identifique que aportan mejor rendimiento en casos específicos, según recomendaciones durante el desarrollo.

Requisitos:
- Usar NoSQL solo cuando aporte mejor rendimiento
- No incluir en estado inicial del proyecto
- Evaluar caso por caso durante el desarrollo
- Independiente de la BD relacional escogida en instalación
- Mantener consistencia cuando sea necesario
- Optimizar consultas frecuentes y complejas cuando sea necesario

## Decisión

Implementar **bases de datos NoSQL como complemento opcional** a la base de datos relacional principal, **solo cuando se identifique que aportan mejor rendimiento** en casos específicos. No están incluidas en el estado inicial del proyecto, sino que se implementarán según recomendaciones durante el desarrollo.

### Estrategia Híbrida

#### 1. Base de Datos Relacional (Fuente de Verdad)

**Propósito:**
- Datos transaccionales
- Integridad referencial
- Consistencia fuerte
- ACID compliance
- Datos estructurados complejos

**Uso:**
- Entidades principales (instances, organizations, sites, pages, contents)
- Relaciones entre entidades
- Datos que requieren transacciones
- Datos que requieren integridad referencial

#### 2. Bases de Datos NoSQL (Optimización de Performance)

**Propósito:**
- Cache persistente
- Datos de lectura frecuente
- Datos no estructurados o semi-estructurados
- Búsquedas complejas
- Datos de sesión
- Logs y auditoría
- Datos temporales

**Casos de Uso Específicos:**

##### a. Redis (Cache Persistente y Datos Temporales)

**Uso:**
- Cache de sesiones
- Cache de datos frecuentes
- Rate limiting
- Colas de mensajes
- Locks distribuidos
- Datos temporales (TTL)

**Ejemplo:**
```java
@Service
public class ContentCacheService {
    
    @Autowired
    private RedisTemplate<String, Content> redisTemplate;
    
    @Autowired
    private ContentRepository contentRepository;
    
    public Content getContent(UUID id) {
        // 1. Intentar desde Redis
        String key = "content:" + id;
        Content cached = redisTemplate.opsForValue().get(key);
        if (cached != null) {
            return cached;
        }
        
        // 2. Obtener desde BD relacional
        Content content = contentRepository.findById(id)
            .orElseThrow(() -> new EntityNotFoundException("CONTENT", id));
        
        // 3. Caché en Redis (TTL: 1 hora)
        redisTemplate.opsForValue().set(key, content, Duration.ofHours(1));
        
        return content;
    }
}
```

##### b. Base de Datos NoSQL para Datos No Estructurados y Búsquedas

**Uso:**
- Datos JSON complejos
- Búsquedas full-text avanzadas
- Datos de configuración
- Logs estructurados
- Datos de analytics
- Contenidos con estructura flexible

**Ejemplo:**
```java
@Service
public class ContentSearchService {
    
    @Autowired
    private MongoTemplate mongoTemplate;
    
    @Autowired
    private ContentRepository contentRepository;
    
    public List<Content> searchContent(ContentSearchCriteria criteria) {
        // 1. Búsqueda en base de datos NoSQL (más rápido para búsquedas complejas)
        Query query = new Query();
        query.addCriteria(Criteria.where("title").regex(criteria.getTitle(), "i"));
        query.addCriteria(Criteria.where("tags").in(criteria.getTags()));
        
        List<Content> results = noSQLTemplate.find(query, Content.class);
        
        // 2. Sincronizar con BD relacional si es necesario
        if (needsSync(results)) {
            syncWithRelationalDB(results);
        }
        
        return results;
    }
}
```

##### c. Elasticsearch/OpenSearch (Búsquedas y Analytics)

**Uso:**
- Búsquedas full-text avanzadas
- Analytics y agregaciones
- Búsquedas geográficas
- Búsquedas en tiempo real
- Datos de logs y auditoría
- Datos de métricas

**Ejemplo:**
```java
@Service
public class ContentSearchService {
    
    @Autowired
    private ElasticsearchTemplate elasticsearchTemplate;
    
    @Autowired
    private ContentRepository contentRepository;
    
    public SearchResult<Content> searchContent(ContentSearchQuery query) {
        // 1. Búsqueda en OpenSearch (optimizado para búsquedas)
        SearchQuery searchQuery = new NativeSearchQueryBuilder()
            .withQuery(QueryBuilders.multiMatchQuery(query.getTerm(), "title", "body"))
            .withFilter(QueryBuilders.termQuery("status", "PUBLISHED"))
            .withPageable(PageRequest.of(query.getPage(), query.getSize()))
            .build();
        
        SearchHits<Content> searchHits = elasticsearchTemplate.search(
            searchQuery, 
            Content.class
        );
        
        return SearchResult.from(searchHits);
    }
}
```

##### d. Base de Datos NoSQL para Datos de Escritura Intensiva

**Uso:**
- Datos de auditoría y logs
- Datos de métricas
- Datos de eventos
- Datos time-series
- Datos de alta escritura

**Ejemplo:**
```java
@Service
public class AuditLogService {
    
    @Autowired
    private CassandraTemplate cassandraTemplate;
    
    public void logAuditEvent(AuditEvent event) {
        // 1. Escribir en Cassandra (optimizado para alta escritura)
        AuditLog log = new AuditLog();
        log.setId(UUID.randomUUID());
        log.setTimestamp(LocalDateTime.now());
        log.setEventType(event.getType());
        log.setUserId(event.getUserId());
        log.setDetails(event.getDetails());
        
        noSQLTemplate.insert(log);
        
        // 2. Opcionalmente sincronizar con BD relacional para queries complejas
        if (needsRelationalSync()) {
            syncToRelationalDB(log);
        }
    }
}
```

### Sincronización de Datos

#### 1. Estrategia de Sincronización

**Event-Driven Sync:**
```java
@Component
public class DataSyncListener {
    
    @EventListener
    public void onContentCreated(ContentCreatedEvent event) {
        Content content = event.getContent();
        
        // 1. Guardar en BD relacional (fuente de verdad)
        contentRepository.save(content);
        
        // 2. Sincronizar con NoSQL de forma asíncrona
        asyncSyncToNoSQL(content);
    }
    
    @Async
    private void asyncSyncToNoSQL(Content content) {
        // Sincronizar con Redis
        redisTemplate.opsForValue().set(
            "content:" + content.getId(), 
            content, 
            Duration.ofHours(1)
        );
        
        // Sincronizar con MongoDB
        mongoTemplate.save(content);
        
        // Indexar en OpenSearch
        elasticsearchTemplate.save(content);
    }
}
```

**Read-Through Cache:**
```java
@Service
public class ContentService {
    
    public Content getContent(UUID id) {
        // 1. Intentar desde Redis (más rápido)
        Content cached = redisTemplate.opsForValue().get("content:" + id);
        if (cached != null) {
            return cached;
        }
        
        // 2. Obtener desde BD relacional (fuente de verdad)
        Content content = contentRepository.findById(id)
            .orElseThrow(() -> new EntityNotFoundException("CONTENT", id));
        
        // 3. Caché en Redis
        redisTemplate.opsForValue().set(
            "content:" + id, 
            content, 
            Duration.ofHours(1)
        );
        
        return content;
    }
}
```

**Write-Through Cache:**
```java
@Service
public class ContentService {
    
    @Transactional
    public Content saveContent(Content content) {
        // 1. Guardar en BD relacional (fuente de verdad)
        Content saved = contentRepository.save(content);
        
        // 2. Actualizar cache de forma síncrona
        redisTemplate.opsForValue().set(
            "content:" + saved.getId(), 
            saved, 
            Duration.ofHours(1)
        );
        
        // 3. Sincronizar con NoSQL de forma asíncrona
        asyncSyncToNoSQL(saved);
        
        return saved;
    }
}
```

#### 2. Consistencia Eventual

**Estrategia:**
- **Base de Datos Relacional**: Consistencia fuerte (ACID)
- **NoSQL**: Consistencia eventual
- **Sincronización Asíncrona**: Para mejorar performance
- **Invalidación de Cache**: Para mantener consistencia

**Ejemplo:**
```java
@Service
public class ContentCacheInvalidationService {
    
    @Transactional
    public Content updateContent(UUID id, ContentUpdate update) {
        // 1. Actualizar en BD relacional
        Content content = contentRepository.findById(id)
            .orElseThrow(() -> new EntityNotFoundException("CONTENT", id));
        
        content.update(update);
        Content saved = contentRepository.save(content);
        
        // 2. Invalidar cache
        redisTemplate.delete("content:" + id);
        
        // 3. Sincronizar con NoSQL de forma asíncrona
        asyncSyncToNoSQL(saved);
        
        return saved;
    }
}
```

### Casos de Uso Específicos

#### 1. Cache de Sesiones

**Redis:**
```java
@Service
public class SessionService {
    
    @Autowired
    private RedisTemplate<String, Session> redisTemplate;
    
    public Session getSession(String sessionId) {
        return redisTemplate.opsForValue().get("session:" + sessionId);
    }
    
    public void saveSession(Session session) {
        redisTemplate.opsForValue().set(
            "session:" + session.getId(), 
            session, 
            Duration.ofMinutes(30)
        );
    }
}
```

#### 2. Búsquedas Full-Text

**OpenSearch:**
```java
@Service
public class ContentSearchService {
    
    @Autowired
    private ElasticsearchTemplate elasticsearchTemplate;
    
    public SearchResult<Content> searchFullText(String query) {
        // Búsqueda optimizada en OpenSearch
        SearchQuery searchQuery = new NativeSearchQueryBuilder()
            .withQuery(QueryBuilders.multiMatchQuery(query, "title", "body"))
            .withHighlightFields(new HighlightBuilder.Field("title"), new HighlightBuilder.Field("body"))
            .build();
        
        return elasticsearchTemplate.search(searchQuery, Content.class);
    }
}
```

#### 3. Logs y Auditoría

**Base de Datos NoSQL para Escritura Intensiva:**
```java
@Service
public class AuditLogService {
    
    @Autowired
    private CassandraTemplate cassandraTemplate;
    
    public void logEvent(AuditEvent event) {
        // Escribir en Cassandra (optimizado para alta escritura)
        AuditLog log = new AuditLog();
        log.setId(UUID.randomUUID());
        log.setTimestamp(LocalDateTime.now());
        log.setEventType(event.getType());
        log.setDetails(event.getDetails());
        
        noSQLTemplate.insert(log);
    }
}
```

#### 4. Datos de Configuración

**Base de Datos NoSQL para Datos No Estructurados:**
```java
@Service
public class ConfigurationService {
    
    @Autowired
    private MongoTemplate mongoTemplate;
    
    public Configuration getConfiguration(String key) {
        // Configuración flexible en MongoDB
        Query query = new Query(Criteria.where("key").is(key));
        return mongoTemplate.findOne(query, Configuration.class);
    }
}
```

### Configuración

#### 1. Selección de Base de Datos NoSQL

**Por Caso de Uso:**
- **Cache y Sesiones**: Redis
- **Búsquedas Full-Text**: OpenSearch/Elasticsearch
- **Datos No Estructurados**: MongoDB
- **Logs y Auditoría**: Cassandra
- **Time-Series**: InfluxDB (opcional)

#### 2. Configuración de Docker

```yaml
services:
  redis:
    image: redis:7-alpine
    ports:
      - "6379:6379"
    volumes:
      - redis-data:/data
  
  mongodb:
    image: mongo:7
    ports:
      - "27017:27017"
    volumes:
      - nosql-data:/data/db
  
  opensearch:
    image: opensearchproject/opensearch:latest
    ports:
      - "9200:9200"
    volumes:
      - opensearch-data:/usr/share/opensearch/data
  
  nosql-write:
    image: nosql:latest
    ports:
      - "9042:9042"
    volumes:
      - nosql-write-data:/var/lib/nosql
```

### Performance

#### 1. Optimizaciones

**Cache:**
- TTL apropiado
- Estrategia de invalidación
- Cache warming
- Cache sharding

**Búsquedas:**
- Índices optimizados
- Queries optimizadas
- Paginación eficiente
- Resultados cacheados

**Escritura:**
- Batch writes
- Async writes
- Write buffering
- Connection pooling

#### 2. Métricas

**Objetivos:**
- **Cache Hit Rate**: > 80%
- **Search Latency**: < 100ms
- **Write Latency**: < 50ms
- **Read Latency**: < 10ms (desde cache)

## Consecuencias

### Positivas
- **Performance Mejorado**: Rendimiento optimizado para casos específicos
- **Escalabilidad**: Escalabilidad horizontal mejorada
- **Flexibilidad**: Uso de la mejor herramienta para cada caso
- **Optimización**: Optimización específica por caso de uso

### Negativas
- **Complejidad**: Sistema más complejo con múltiples bases de datos
- **Sincronización**: Requiere sincronización entre bases de datos
- **Consistencia**: Consistencia eventual en algunos casos
- **Mantenimiento**: Requiere mantenimiento de múltiples bases de datos

### Mitigaciones
- Base de datos relacional como fuente de verdad
- Sincronización asíncrona para performance
- Invalidación de cache para consistencia
- Monitoreo de sincronización
- Documentación clara de estrategia de sincronización

## Implementación

### Herramientas

**NoSQL:**
- **Redis**: Cache y datos temporales
- **MongoDB**: Datos no estructurados
- **OpenSearch/Elasticsearch**: Búsquedas full-text
- **Cassandra**: Logs y auditoría
- **InfluxDB**: Time-series (opcional)

**Integración:**
- **Spring Data Redis**: Para Redis
- **Spring Data NoSQL**: Para bases de datos NoSQL
- **Spring Data Elasticsearch**: Para OpenSearch

## Notas

- Base de datos relacional siempre como fuente de verdad
- NoSQL solo para optimización de performance
- Sincronización asíncrona para mantener performance
- Invalidación de cache para mantener consistencia
- Monitoreo de sincronización y performance
- Documentación clara de estrategia de sincronización

