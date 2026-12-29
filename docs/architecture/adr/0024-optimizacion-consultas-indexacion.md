# ADR-0024: Optimización de Consultas e Indexación

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita que las consultas se realicen de forma óptima, por lo que se debe priorizar la indexación de la información. El sistema debe ser capaz de realizar consultas rápidas incluso con grandes volúmenes de datos.

Requisitos:
- Consultas optimizadas
- Indexación prioritaria
- Performance óptima en consultas
- Soporte para grandes volúmenes de datos
- Búsquedas rápidas

## Decisión

Implementar **estrategia de optimización de consultas** con **indexación prioritaria** y **optimización de queries**.

### Estrategia de Indexación

#### 1. Índices Principales

**Índices por Tabla Principal:**

```sql
-- Instances
CREATE INDEX idx_instances_domain ON instances(domain);
CREATE INDEX idx_instances_status ON instances(status);

-- Organizations
CREATE INDEX idx_organizations_instance ON organizations(instance_id);
CREATE INDEX idx_organizations_parent ON organizations(parent_organization_id);
CREATE INDEX idx_organizations_instance_code ON organizations(instance_id, code);
CREATE INDEX idx_organizations_status ON organizations(status);

-- Sites
CREATE INDEX idx_sites_organization ON sites(organization_id);
CREATE INDEX idx_sites_domain ON sites(domain) WHERE domain IS NOT NULL;
CREATE INDEX idx_sites_organization_code ON sites(organization_id, code);
CREATE INDEX idx_sites_status ON sites(status);

-- Pages
CREATE INDEX idx_pages_site ON pages(site_id);
CREATE INDEX idx_pages_parent ON pages(parent_page_id);
CREATE INDEX idx_pages_type ON pages(page_type_id);
CREATE INDEX idx_pages_status ON pages(status);
CREATE INDEX idx_pages_site_slug ON pages(site_id, slug);
CREATE INDEX idx_pages_site_status ON pages(site_id, status);
CREATE INDEX idx_pages_published ON pages(is_published) WHERE is_published = true;
CREATE INDEX idx_pages_site_published ON pages(site_id, is_published) WHERE is_published = true;

-- Contents
CREATE INDEX idx_contents_page ON contents(page_id);
CREATE INDEX idx_contents_structure ON contents(structure_id);
CREATE INDEX idx_contents_status ON contents(status);
CREATE INDEX idx_contents_published ON contents(is_published) WHERE is_published = true;
CREATE INDEX idx_contents_page_slug ON contents(page_id, slug);
CREATE INDEX idx_contents_page_status ON contents(page_id, status);
CREATE INDEX idx_contents_data_gin ON contents USING GIN (data); -- Para búsquedas en JSONB
CREATE INDEX idx_contents_page_published ON contents(page_id, is_published) WHERE is_published = true;

-- Configurations
CREATE INDEX idx_configurations_instance ON configurations(instance_id);
CREATE INDEX idx_configurations_organization ON configurations(organization_id);
CREATE INDEX idx_configurations_site ON configurations(site_id);
CREATE INDEX idx_configurations_page ON configurations(page_id);
CREATE INDEX idx_configurations_category ON configurations(category);
CREATE INDEX idx_configurations_key ON configurations(key);
CREATE INDEX idx_configurations_active ON configurations(is_active);

-- Themes
CREATE INDEX idx_themes_instance ON themes(instance_id);
CREATE INDEX idx_themes_organization ON themes(organization_id);
CREATE INDEX idx_themes_site ON themes(site_id);
CREATE INDEX idx_themes_default ON themes(is_default);
CREATE INDEX idx_themes_active ON themes(is_active);
```

#### 2. Índices Compuestos

**Índices para Queries Comunes:**

```sql
-- Búsqueda de páginas por sitio y estado
CREATE INDEX idx_pages_site_status_published ON pages(site_id, status, is_published);

-- Búsqueda de contenidos por página y estado
CREATE INDEX idx_contents_page_status_published ON contents(page_id, status, is_published);

-- Búsqueda de configuraciones por nivel y categoría
CREATE INDEX idx_configurations_instance_category ON configurations(instance_id, category) 
    WHERE instance_id IS NOT NULL;
CREATE INDEX idx_configurations_organization_category ON configurations(organization_id, category) 
    WHERE organization_id IS NOT NULL;
CREATE INDEX idx_configurations_site_category ON configurations(site_id, category) 
    WHERE site_id IS NOT NULL;
```

#### 3. Índices GIN para JSONB

```sql
-- Búsqueda en contenido JSONB
CREATE INDEX idx_contents_data_gin ON contents USING GIN (data);

-- Búsqueda en configuración JSONB
CREATE INDEX idx_configurations_value_gin ON configurations USING GIN (value);

-- Búsqueda en metadata JSONB
CREATE INDEX idx_pages_metadata_gin ON pages USING GIN (metadata);
CREATE INDEX idx_contents_metadata_gin ON contents USING GIN (metadata);
```

#### 4. Índices Parciales

```sql
-- Solo páginas publicadas
CREATE INDEX idx_pages_published_partial ON pages(site_id, created_at DESC) 
    WHERE is_published = true;

-- Solo contenidos publicados
CREATE INDEX idx_contents_published_partial ON contents(page_id, created_at DESC) 
    WHERE is_published = true;

-- Solo configuraciones activas
CREATE INDEX idx_configurations_active_partial ON configurations(instance_id, category) 
    WHERE is_active = true;
```

### Optimización de Queries

#### 1. Query Optimization

```java
@Repository
public interface ContentRepository extends JpaRepository<Content, UUID> {
    
    // Query optimizada con índices
    @Query(value = """
        SELECT c FROM Content c
        WHERE c.pageId = :pageId
        AND c.status = 'PUBLISHED'
        AND c.isPublished = true
        ORDER BY c.orderIndex ASC, c.createdAt DESC
        """)
    List<Content> findPublishedContentsByPage(
        @Param("pageId") UUID pageId,
        Pageable pageable
    );
    
    // Query con índices compuestos
    @Query(value = """
        SELECT c FROM Content c
        WHERE c.pageId = :pageId
        AND c.status = :status
        AND c.isPublished = :isPublished
        ORDER BY c.createdAt DESC
        """)
    List<Content> findContentsByPageAndStatus(
        @Param("pageId") UUID pageId,
        @Param("status") String status,
        @Param("isPublished") boolean isPublished,
        Pageable pageable
    );
    
    // Búsqueda en JSONB
    @Query(value = """
        SELECT c FROM Content c
        WHERE c.pageId = :pageId
        AND c.data @> :searchData::jsonb
        """)
    List<Content> searchContentsByData(
        @Param("pageId") UUID pageId,
        @Param("searchData") String searchData,
        Pageable pageable
    );
}
```

#### 2. Query Hints

```java
@Service
public class ContentService {
    
    @QueryHints({
        @QueryHint(name = "org.hibernate.fetchSize", value = "50"),
        @QueryHint(name = "org.hibernate.cacheable", value = "true")
    })
    public List<Content> getContentsWithHints(UUID pageId) {
        // Query con hints de optimización
        return contentRepository.findByPageId(pageId);
    }
}
```

#### 3. Paginación Eficiente

```java
@Service
public class ContentService {
    
    public Page<Content> getContents(UUID pageId, Pageable pageable) {
        // Usar índices para paginación eficiente
        return contentRepository.findPublishedContentsByPage(pageId, pageable);
    }
    
    // Cursor-based pagination para mejor performance
    public List<Content> getContentsCursor(
            UUID pageId,
            UUID cursor,
            int size) {
        return contentRepository.findByPageIdAndIdGreaterThan(
            pageId, cursor, PageRequest.of(0, size)
        );
    }
}
```

### Análisis de Queries

#### 1. EXPLAIN ANALYZE

```sql
-- Análizar queries para optimización
EXPLAIN ANALYZE
SELECT * FROM contents
WHERE page_id = 'uuid'
AND status = 'PUBLISHED'
AND is_published = true
ORDER BY created_at DESC
LIMIT 20;
```

#### 2. Query Monitoring

```java
@Component
public class QueryPerformanceMonitor {
    
    @Around("@annotation(MonitoredQuery)")
    public Object monitorQuery(ProceedingJoinPoint joinPoint) throws Throwable {
        long startTime = System.currentTimeMillis();
        
        try {
            Object result = joinPoint.proceed();
            long executionTime = System.currentTimeMillis() - startTime;
            
            // Log si es lento
            if (executionTime > 1000) { // > 1 segundo
                logSlowQuery(joinPoint, executionTime);
            }
            
            return result;
        } catch (Exception e) {
            logQueryError(joinPoint, e);
            throw e;
        }
    }
}
```

### Estrategia de Caché para Consultas

```java
@Service
public class ContentService {
    
    @Cacheable(value = "contents", key = "#pageId + '_' + #status")
    public List<Content> getContents(UUID pageId, String status) {
        // Query con caché
        return contentRepository.findByPageIdAndStatus(pageId, status);
    }
    
    @CacheEvict(value = "contents", key = "#content.pageId + '_*'")
    public Content updateContent(Content content) {
        // Invalidar caché al actualizar
        return contentRepository.save(content);
    }
}
```

## Consecuencias

### Positivas
- **Performance Óptima**: Consultas rápidas incluso con grandes volúmenes
- **Escalabilidad**: Sistema escalable con índices apropiados
- **Búsquedas Rápidas**: Búsquedas en JSONB optimizadas
- **Caché Eficiente**: Caché estratégico para consultas frecuentes

### Negativas
- **Almacenamiento**: Índices requieren espacio adicional
- **Write Performance**: Más índices pueden afectar escritura
- **Mantenimiento**: Índices deben mantenerse actualizados

### Mitigaciones
- Índices selectivos (solo los necesarios)
- Índices parciales para reducir tamaño
- Análisis regular de queries
- Monitoring de performance

## Implementación

### Herramientas

**Database:**
- **PostgreSQL**: Para índices avanzados (GIN, B-tree, etc.)
- **EXPLAIN ANALYZE**: Para análisis de queries

**Application:**
- **Spring Data JPA**: Para queries optimizadas
- **Hibernate Query Hints**: Para optimización
- **Caching**: Redis para caché de consultas

## Notas

- Índices deben ser monitoreados regularmente
- Queries deben ser analizadas con EXPLAIN ANALYZE
- Caché debe ser invalidado apropiadamente
- Documentar índices y su propósito

