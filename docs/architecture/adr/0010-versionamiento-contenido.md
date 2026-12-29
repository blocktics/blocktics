# ADR-0010: Versionamiento de Contenido

## Estado

Aceptado

## Fecha

2024

## Contexto

Un CMS headless necesita versionamiento de contenido para permitir:
- Historial de cambios
- Revertir a versiones anteriores
- Auditoría de quién hizo qué cambios y cuándo
- Comparación entre versiones
- Publicación de versiones específicas
- Workflow de aprobación

Necesitamos decidir la mejor estrategia de versionamiento que sea robusta, escalable y fácil de usar.

## Decisión

Implementar **versionamiento de contenido** usando una estrategia híbrida: **auditoría temporal + versionado explícito** con soporte para publicación de versiones específicas.

### Estrategia de Versionamiento

#### 1. Auditoría Temporal (Temporal Tables / Audit Log)

**Implementación:**
- **Hibernate Envers**: Para auditoría automática de cambios
- **Spring Data JPA Auditing**: Para timestamps automáticos
- Registro de todas las modificaciones en tabla de auditoría
- Preservación de estado completo en cada cambio

**Características:**
- Automático: No requiere código adicional en cada entidad
- Completo: Guarda estado completo de cada versión
- Historial: Acceso a historial completo de cambios
- Metadatos: Quién, cuándo, qué tipo de cambio

#### 2. Versionado Explícito (Version Numbers)

**Implementación:**
- Campo `version` en entidades de contenido
- Incremento automático en cada modificación
- Versiones numeradas: 1, 2, 3, etc.
- Versión actual siempre accesible

**Características:**
- Referencias claras: Versión 1, 2, 3, etc.
- Comparación fácil: Comparar versión N vs M
- Publishing: Publicar versión específica
- Draft vs Published: Versiones en borrador vs publicadas

#### 3. Estrategia de Almacenamiento

**Opción A: Tabla Principal + Tabla de Historial**
- Tabla principal: Solo versión actual (optimizada para lectura)
- Tabla de historial: Todas las versiones (auditoría completa)
- Ventaja: Lectura rápida, historial completo
- Desventaja: Más complejidad en queries

**Opción B: Todas las Versiones en Tabla Principal**
- Todas las versiones en misma tabla con `version` y `is_current`
- Ventaja: Simplicidad
- Desventaja: Más datos en tabla principal

**Decisión: Opción A (Tabla Principal + Historial)**

- Tabla principal optimizada para queries de versión actual
- Tabla de historial para auditoría y acceso a versiones antiguas
- Índices optimizados para ambos casos de uso

#### 4. Modelo de Datos

```sql
-- Tabla principal de contenido
CREATE TABLE content (
    id UUID PRIMARY KEY,
    title VARCHAR(255),
    body TEXT,
    version INTEGER,
    is_current BOOLEAN DEFAULT true,
    status VARCHAR(50), -- DRAFT, PUBLISHED, ARCHIVED
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by UUID,
    updated_by UUID
);

-- Tabla de historial (auditoría)
CREATE TABLE content_audit (
    id UUID PRIMARY KEY,
    content_id UUID,
    version INTEGER,
    title VARCHAR(255),
    body TEXT,
    status VARCHAR(50),
    changed_at TIMESTAMP,
    changed_by UUID,
    change_type VARCHAR(20), -- INSERT, UPDATE, DELETE
    -- Estado completo serializado como JSON
    state JSONB
);
```

#### 5. Features de Versionamiento

1. **Comparación de Versiones**
   - API para comparar dos versiones
   - Diferencias lado a lado
   - Highlight de cambios

2. **Revertir Versión**
   - Restaurar versión anterior
   - Crear nueva versión basada en versión antigua

3. **Publicación de Versión**
   - Marcar versión específica como publicada
   - Version actual vs versión publicada
   - Workflow de aprobación

4. **Historial Completo**
   - Lista de todas las versiones
   - Metadatos: quién, cuándo, qué cambió
   - Búsqueda en historial

5. **Etiquetas/Snapshots**
   - Etiquetar versiones importantes
   - Snapshots para releases
   - Restaurar desde snapshot

### Implementación Técnica

#### Spring Boot + Hibernate

**Hibernate Envers:**
```java
@Entity
@Audited
public class Content {
    @Id
    private UUID id;
    
    @Version
    private Integer version;
    
    private String title;
    private String body;
    
    @CreatedDate
    private LocalDateTime createdAt;
    
    @LastModifiedDate
    private LocalDateTime updatedAt;
    
    @CreatedBy
    private UUID createdBy;
    
    @LastModifiedBy
    private UUID updatedBy;
}
```

**Repository con Auditoría:**
```java
public interface ContentRepository extends JpaRepository<Content, UUID>, RevisionRepository<Content, UUID, Integer> {
    // Acceso a versiones históricas
    List<Revision<Integer, Content>> findRevisions(UUID id);
    
    // Versión específica
    Content findByIdAndVersion(UUID id, Integer version);
}
```

### APIs de Versionamiento

#### REST API

```
GET    /api/v1/content/{id}/versions          # Lista todas las versiones
GET    /api/v1/content/{id}/versions/{version} # Versión específica
POST   /api/v1/content/{id}/versions/{version}/restore  # Restaurar versión
GET    /api/v1/content/{id}/versions/{v1}/compare/{v2}  # Comparar versiones
POST   /api/v1/content/{id}/versions/{version}/publish  # Publicar versión
```

#### GraphQL API

```graphql
type Query {
    content(id: ID!): Content
    contentVersion(id: ID!, version: Int!): Content
    contentVersions(id: ID!): [ContentVersion!]!
    compareVersions(id: ID!, version1: Int!, version2: Int!): VersionDiff
}

type Mutation {
    restoreContentVersion(id: ID!, version: Int!): Content
    publishContentVersion(id: ID!, version: Int!): Content
}
```

### Políticas de Retención

- **Versiones ilimitadas**: Guardar todas las versiones (recomendado)
- **Configurable**: Permitir configurar retención por tipo de contenido
- **Archivado**: Mover versiones antiguas a almacenamiento frío si es necesario

## Consecuencias

### Positivas
- **Auditoría completa**: Historial completo de cambios
- **Flexibilidad**: Revertir, comparar, publicar versiones específicas
- **Cumplimiento**: Meets requirements de auditoría y compliance
- **Workflow**: Soporte para workflows de aprobación
- **Debugging**: Fácil identificar qué cambió y cuándo

### Negativas
- **Almacenamiento**: Más datos a almacenar (mitigado con archivado)
- **Complejidad**: Más código y lógica de versionamiento
- **Performance**: Queries más complejas (mitigado con índices)

### Mitigaciones
- Índices optimizados para queries de versionamiento
- Archivado de versiones antiguas
- Caché para versiones frecuentemente accedidas
- Limpieza automática de versiones muy antiguas (configurable)

## Implementación

### Herramientas

- **Hibernate Envers**: Para auditoría automática
- **Spring Data JPA Auditing**: Para timestamps y usuarios
- **Flyway/Liquibase**: Para migraciones de esquema

### Configuración

```yaml
spring:
  jpa:
    properties:
      hibernate:
        envers:
          audit_table_suffix: _audit
          revision_field_name: revision
          revision_type_field_name: revision_type
```

## Notas

- Considerar versionamiento de relaciones (contenido relacionado)
- Versionamiento de assets/media asociados
- Soporte para versionamiento de schema/modelo de contenido
- Performance testing con grandes cantidades de versiones

