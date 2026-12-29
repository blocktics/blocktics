# Esquema de Base de Datos - BlockTics

## Visión General

Este documento describe el esquema de base de datos para BlockTics, un sistema multi-tenant con jerarquía de instancias, organizaciones, sitios y páginas.

## Estructura Jerárquica

```
Instance (Instancia)
  └── Organization (Organización)
        └── Site (Sitio)
              └── Page (Página)
                    └── Content (Contenido)
```

## Tablas Principales

### 1. Instancias (instances)

Almacena las instancias del sistema (multi-tenancy).

```sql
CREATE TABLE instances (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(255) NOT NULL,
    domain VARCHAR(255) UNIQUE NOT NULL,
    status VARCHAR(50) NOT NULL DEFAULT 'ACTIVE', -- ACTIVE, INACTIVE, SUSPENDED
    config JSONB, -- Configuración específica de la instancia
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT instances_domain_unique UNIQUE (domain)
);

CREATE INDEX idx_instances_status ON instances(status);
CREATE INDEX idx_instances_domain ON instances(domain);
```

### 2. Organizaciones (organizations)

Organizaciones dentro de una instancia. Soporta jerarquía (organizaciones padre-hijo).

```sql
CREATE TABLE organizations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID NOT NULL REFERENCES instances(id) ON DELETE CASCADE,
    parent_organization_id UUID REFERENCES organizations(id) ON DELETE SET NULL,
    name VARCHAR(255) NOT NULL,
    code VARCHAR(100) NOT NULL, -- Código único dentro de la instancia
    description TEXT,
    type VARCHAR(50) NOT NULL DEFAULT 'STANDARD', -- STANDARD, DEPARTMENT, TEAM, etc.
    status VARCHAR(50) NOT NULL DEFAULT 'ACTIVE',
    config JSONB, -- Configuración específica de la organización
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT organizations_instance_code_unique UNIQUE (instance_id, code),
    CONSTRAINT organizations_parent_check CHECK (parent_organization_id IS NULL OR instance_id = (SELECT instance_id FROM organizations WHERE id = parent_organization_id))
);

CREATE INDEX idx_organizations_instance ON organizations(instance_id);
CREATE INDEX idx_organizations_parent ON organizations(parent_organization_id);
CREATE INDEX idx_organizations_status ON organizations(status);
CREATE INDEX idx_organizations_instance_code ON organizations(instance_id, code);
```

### 3. Sitios (sites)

Sitios web dentro de una organización.

```sql
CREATE TABLE sites (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id UUID NOT NULL REFERENCES organizations(id) ON DELETE CASCADE,
    name VARCHAR(255) NOT NULL,
    code VARCHAR(100) NOT NULL, -- Código único dentro de la organización
    domain VARCHAR(255), -- Dominio del sitio (opcional)
    description TEXT,
    theme VARCHAR(100), -- Tema del sitio
    locale VARCHAR(10) NOT NULL DEFAULT 'es', -- Idioma principal
    status VARCHAR(50) NOT NULL DEFAULT 'ACTIVE',
    config JSONB, -- Configuración específica del sitio
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT sites_organization_code_unique UNIQUE (organization_id, code),
    CONSTRAINT sites_domain_unique UNIQUE (domain) WHERE domain IS NOT NULL
);

CREATE INDEX idx_sites_organization ON sites(organization_id);
CREATE INDEX idx_sites_status ON sites(status);
CREATE INDEX idx_sites_domain ON sites(domain) WHERE domain IS NOT NULL;
CREATE INDEX idx_sites_organization_code ON sites(organization_id, code);
```

### 4. Tipos de Página (page_types)

Tipos de página configurables (Blog, Contenidos, Wiki, Personal, etc.).

```sql
CREATE TABLE page_types (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE, -- NULL = global
    code VARCHAR(100) NOT NULL, -- BLOG, CONTENT, WIKI, PERSONAL, etc.
    name VARCHAR(255) NOT NULL,
    description TEXT,
    icon VARCHAR(100),
    default_structure_id UUID REFERENCES content_structures(id), -- Estructura por defecto
    default_template_id UUID REFERENCES templates(id), -- Plantilla por defecto
    config JSONB, -- Configuración específica del tipo
    is_active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT page_types_code_unique UNIQUE (instance_id, code)
);

CREATE INDEX idx_page_types_instance ON page_types(instance_id);
CREATE INDEX idx_page_types_active ON page_types(is_active);
CREATE INDEX idx_page_types_code ON page_types(code);
```

### 5. Páginas (pages)

Páginas dentro de un sitio.

```sql
CREATE TABLE pages (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    site_id UUID NOT NULL REFERENCES sites(id) ON DELETE CASCADE,
    parent_page_id UUID REFERENCES pages(id) ON DELETE SET NULL, -- Para jerarquía de páginas
    page_type_id UUID NOT NULL REFERENCES page_types(id),
    title VARCHAR(255) NOT NULL,
    slug VARCHAR(255) NOT NULL, -- URL slug
    description TEXT,
    is_public BOOLEAN NOT NULL DEFAULT false, -- Página pública o privada
    is_published BOOLEAN NOT NULL DEFAULT false, -- Estado de publicación
    published_at TIMESTAMP, -- Fecha de publicación
    template_id UUID REFERENCES templates(id), -- Plantilla específica
    structure_id UUID REFERENCES content_structures(id), -- Estructura de contenido
    order_index INTEGER NOT NULL DEFAULT 0, -- Orden de visualización
    metadata JSONB, -- Metadatos adicionales (SEO, etc.)
    config JSONB, -- Configuración específica de la página
    status VARCHAR(50) NOT NULL DEFAULT 'DRAFT', -- DRAFT, PUBLISHED, ARCHIVED
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT pages_site_slug_unique UNIQUE (site_id, slug),
    CONSTRAINT pages_parent_check CHECK (parent_page_id IS NULL OR site_id = (SELECT site_id FROM pages WHERE id = parent_page_id))
);

CREATE INDEX idx_pages_site ON pages(site_id);
CREATE INDEX idx_pages_parent ON pages(parent_page_id);
CREATE INDEX idx_pages_type ON pages(page_type_id);
CREATE INDEX idx_pages_status ON pages(status);
CREATE INDEX idx_pages_public ON pages(is_public);
CREATE INDEX idx_pages_published ON pages(is_published);
CREATE INDEX idx_pages_site_slug ON pages(site_id, slug);
CREATE INDEX idx_pages_site_status ON pages(site_id, status);
```

### 6. Estructuras de Contenido (content_structures)

Define la estructura de campos para contenidos.

```sql
CREATE TABLE content_structures (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE, -- NULL = global
    site_id UUID REFERENCES sites(id) ON DELETE CASCADE, -- NULL = compartida
    name VARCHAR(255) NOT NULL,
    code VARCHAR(100) NOT NULL,
    description TEXT,
    fields JSONB NOT NULL, -- Array de definiciones de campos
    -- Ejemplo: [{"name": "title", "type": "text", "required": true}, {"name": "body", "type": "rich_text", "required": true}]
    is_active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT content_structures_code_unique UNIQUE (instance_id, site_id, code)
);

CREATE INDEX idx_content_structures_instance ON content_structures(instance_id);
CREATE INDEX idx_content_structures_site ON content_structures(site_id);
CREATE INDEX idx_content_structures_active ON content_structures(is_active);
```

**Ejemplo de fields JSONB:**
```json
[
  {
    "name": "title",
    "type": "text",
    "label": "Título",
    "required": true,
    "maxLength": 255
  },
  {
    "name": "body",
    "type": "rich_text",
    "label": "Contenido",
    "required": true
  },
  {
    "name": "author",
    "type": "reference",
    "label": "Autor",
    "referenceType": "user",
    "required": false
  },
  {
    "name": "tags",
    "type": "array",
    "label": "Tags",
    "itemType": "text",
    "required": false
  },
  {
    "name": "featured_image",
    "type": "image",
    "label": "Imagen destacada",
    "required": false
  },
  {
    "name": "publish_date",
    "type": "date",
    "label": "Fecha de publicación",
    "required": false
  }
]
```

### 7. Plantillas (templates)

Plantillas de visualización para páginas y contenidos.

```sql
CREATE TABLE templates (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE, -- NULL = global
    site_id UUID REFERENCES sites(id) ON DELETE CASCADE, -- NULL = compartida
    name VARCHAR(255) NOT NULL,
    code VARCHAR(100) NOT NULL,
    description TEXT,
    type VARCHAR(50) NOT NULL, -- PAGE, CONTENT, COMPONENT
    content TEXT NOT NULL, -- Template content (HTML, etc.)
    css TEXT, -- CSS específico de la plantilla
    js TEXT, -- JavaScript específico de la plantilla
    variables JSONB, -- Variables configurables de la plantilla
    is_active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT templates_code_unique UNIQUE (instance_id, site_id, code)
);

CREATE INDEX idx_templates_instance ON templates(instance_id);
CREATE INDEX idx_templates_site ON templates(site_id);
CREATE INDEX idx_templates_type ON templates(type);
CREATE INDEX idx_templates_active ON templates(is_active);
```

### 8. Contenidos (contents)

Contenidos asociados a páginas.

```sql
CREATE TABLE contents (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    page_id UUID NOT NULL REFERENCES pages(id) ON DELETE CASCADE,
    structure_id UUID NOT NULL REFERENCES content_structures(id),
    title VARCHAR(255) NOT NULL,
    slug VARCHAR(255) NOT NULL, -- URL slug del contenido
    data JSONB NOT NULL, -- Datos del contenido según estructura
    -- Ejemplo: {"title": "Mi artículo", "body": "<p>Contenido...</p>", "author": "user-uuid", "tags": ["tech", "blog"]}
    is_published BOOLEAN NOT NULL DEFAULT false,
    published_at TIMESTAMP,
    order_index INTEGER NOT NULL DEFAULT 0,
    metadata JSONB, -- Metadatos adicionales (SEO, etc.)
    status VARCHAR(50) NOT NULL DEFAULT 'DRAFT', -- DRAFT, PUBLISHED, ARCHIVED
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT contents_page_slug_unique UNIQUE (page_id, slug)
);

CREATE INDEX idx_contents_page ON contents(page_id);
CREATE INDEX idx_contents_structure ON contents(structure_id);
CREATE INDEX idx_contents_status ON contents(status);
CREATE INDEX idx_contents_published ON contents(is_published);
CREATE INDEX idx_contents_page_slug ON contents(page_id, slug);
CREATE INDEX idx_contents_page_status ON contents(page_id, status);
CREATE INDEX idx_contents_data_gin ON contents USING GIN (data); -- Para búsquedas en JSONB
```

### 9. Tabla de Auditoría (instances_audit)

Tabla de auditoría para versionamiento (Hibernate Envers).

```sql
CREATE TABLE instances_audit (
    id UUID NOT NULL,
    rev INTEGER NOT NULL,
    revtype SMALLINT, -- 0: INSERT, 1: UPDATE, 2: DELETE
    name VARCHAR(255),
    domain VARCHAR(255),
    status VARCHAR(50),
    config JSONB,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version INTEGER,
    PRIMARY KEY (id, rev)
);

-- Similar para otras entidades principales
-- organizations_audit, sites_audit, pages_audit, contents_audit, etc.
```

## Tipos de Página Predefinidos

### 1. Blog (BLOG)
- Estructura: título, contenido, autor, fecha, tags, categorías
- Plantilla: layout de blog con lista de posts y detalle
- Comportamiento: orden cronológico, paginación, búsqueda

### 2. Contenidos (CONTENT)
- Estructura: título, contenido, metadatos, SEO
- Plantilla: layout de contenido estático
- Comportamiento: navegación, breadcrumbs

### 3. Wiki (WIKI)
- Estructura: título, contenido, categorías, enlaces internos
- Plantilla: layout de wiki con navegación lateral
- Comportamiento: búsqueda, categorización, enlaces cruzados

### 4. Personal / Hoja de Vida (PERSONAL)
- Estructura: información personal, experiencia, educación, habilidades
- Plantilla: layout tipo CV/portafolio
- Comportamiento: secciones configurables, timeline

## Relaciones y Queries Comunes

### Obtener todos los sitios de una instancia
```sql
SELECT s.* 
FROM sites s
JOIN organizations o ON s.organization_id = o.id
WHERE o.instance_id = :instanceId;
```

### Obtener todas las páginas de un sitio
```sql
SELECT p.* 
FROM pages p
WHERE p.site_id = :siteId
ORDER BY p.order_index;
```

### Obtener contenidos de una página
```sql
SELECT c.* 
FROM contents c
WHERE c.page_id = :pageId
AND c.status = 'PUBLISHED'
ORDER BY c.order_index;
```

### Obtener jerarquía completa de una página
```sql
WITH RECURSIVE page_hierarchy AS (
    SELECT p.*, 1 as level
    FROM pages p
    WHERE p.id = :pageId
    
    UNION ALL
    
    SELECT p.*, ph.level + 1
    FROM pages p
    JOIN page_hierarchy ph ON p.parent_page_id = ph.id
)
SELECT * FROM page_hierarchy ORDER BY level;
```

### 9. Componentes (components)

Componentes del sistema: Core Básico, Core Opcional y Módulos Extensibles.

```sql
CREATE TABLE components (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE,
    organization_id UUID REFERENCES organizations(id) ON DELETE SET NULL,
    site_id UUID REFERENCES sites(id) ON DELETE SET NULL,
    code VARCHAR(100) NOT NULL, -- Código único del componente
    name VARCHAR(255) NOT NULL,
    description TEXT,
    type VARCHAR(50) NOT NULL, -- CORE_BASIC, CORE_OPTIONAL, MODULE
    category VARCHAR(100), -- CONTENT, USER, SEARCH, WORKFLOW, etc.
    version VARCHAR(50) NOT NULL, -- Versión del componente
    is_enabled BOOLEAN NOT NULL DEFAULT true, -- Habilitado/Deshabilitado
    is_required BOOLEAN NOT NULL DEFAULT false, -- Requerido (solo para CORE_BASIC)
    config JSONB, -- Configuración específica del componente
    dependencies JSONB, -- Componentes de los que depende
    -- Ejemplo: {"dependencies": ["content-management", "user-management"]}
    metadata JSONB, -- Metadata adicional
    -- Ejemplo: {"author": "BlockTics Team", "license": "MIT", "homepage": "..."}
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version_number INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT components_code_unique UNIQUE (instance_id, organization_id, site_id, code),
    CONSTRAINT components_type_check CHECK (type IN ('CORE_BASIC', 'CORE_OPTIONAL', 'MODULE')),
    CONSTRAINT components_required_check CHECK (
        (type = 'CORE_BASIC' AND is_required = true) OR
        (type != 'CORE_BASIC')
    )
);

CREATE INDEX idx_components_instance ON components(instance_id);
CREATE INDEX idx_components_organization ON components(organization_id);
CREATE INDEX idx_components_site ON components(site_id);
CREATE INDEX idx_components_type ON components(type);
CREATE INDEX idx_components_enabled ON components(is_enabled);
CREATE INDEX idx_components_code ON components(code);
CREATE INDEX idx_components_category ON components(category);
```

### 10. Campos Encriptados (encrypted_fields)

Campos sensibles encriptados con clave única por registro.

```sql
CREATE TABLE encrypted_fields (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    entity_type VARCHAR(100) NOT NULL, -- CONTENT, USER, CONFIGURATION, etc.
    entity_id UUID NOT NULL, -- ID de la entidad
    field_name VARCHAR(100) NOT NULL, -- Nombre del campo encriptado
    encrypted_value BYTEA NOT NULL, -- Valor encriptado
    encrypted_dek BYTEA NOT NULL, -- DEK encriptado con KEK
    algorithm VARCHAR(50) NOT NULL DEFAULT 'AES-256-GCM', -- Algoritmo usado
    iv BYTEA NOT NULL, -- Initialization Vector (único por registro)
    key_id VARCHAR(255), -- ID de la clave maestra (KEK) usada
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT encrypted_fields_unique UNIQUE (entity_type, entity_id, field_name)
);

CREATE INDEX idx_encrypted_fields_entity ON encrypted_fields(entity_type, entity_id);
CREATE INDEX idx_encrypted_fields_field ON encrypted_fields(field_name);
CREATE INDEX idx_encrypted_fields_key_id ON encrypted_fields(key_id);
```

### 11. Key Vault (key_vault)

Almacenamiento seguro de claves maestras (KEK).

```sql
CREATE TABLE key_vault (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    key_id VARCHAR(255) UNIQUE NOT NULL,
    encrypted_key BYTEA NOT NULL, -- Clave encriptada con clave raíz
    algorithm VARCHAR(50) NOT NULL DEFAULT 'AES-256',
    is_active BOOLEAN NOT NULL DEFAULT false,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    rotated_at TIMESTAMP,
    metadata JSONB,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT key_vault_key_id_unique UNIQUE (key_id)
);

CREATE INDEX idx_key_vault_active ON key_vault(is_active);
CREATE INDEX idx_key_vault_key_id ON key_vault(key_id);
```

### 12. Estados de Componentes (component_states)

Estado de componentes por nivel (instancia, organización, sitio).

```sql
CREATE TABLE component_states (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    component_id UUID NOT NULL REFERENCES components(id) ON DELETE CASCADE,
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE,
    organization_id UUID REFERENCES organizations(id) ON DELETE SET NULL,
    site_id UUID REFERENCES sites(id) ON DELETE SET NULL,
    is_enabled BOOLEAN NOT NULL DEFAULT true,
    config JSONB, -- Configuración específica por nivel
    metadata JSONB,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    CONSTRAINT component_states_unique UNIQUE (component_id, instance_id, organization_id, site_id)
);

CREATE INDEX idx_component_states_component ON component_states(component_id);
CREATE INDEX idx_component_states_instance ON component_states(instance_id);
CREATE INDEX idx_component_states_organization ON component_states(organization_id);
CREATE INDEX idx_component_states_site ON component_states(site_id);
CREATE INDEX idx_component_states_enabled ON component_states(is_enabled);
```

### Componentes Predefinidos

#### Core Básico (siempre presente, innegociable)

```sql
-- Core Básico
INSERT INTO components (code, name, type, is_enabled, is_required, category, version) VALUES
('content-management', 'Content Management', 'CORE_BASIC', true, true, 'CONTENT', '1.0.0'),
('user-management', 'User Management', 'CORE_BASIC', true, true, 'USER', '1.0.0'),
('api-base', 'API Base', 'CORE_BASIC', true, true, 'API', '1.0.0'),
('authentication', 'Authentication', 'CORE_BASIC', true, true, 'SECURITY', '1.0.0'),
('configuration', 'Configuration', 'CORE_BASIC', true, true, 'CONFIG', '1.0.0'),
('hierarchy', 'Hierarchy Management', 'CORE_BASIC', true, true, 'HIERARCHY', '1.0.0');
```

#### Core Opcional (deshabilitable)

```sql
-- Core Opcional
INSERT INTO components (code, name, type, is_enabled, is_required, category, version) VALUES
('versioning', 'Content Versioning', 'CORE_OPTIONAL', true, false, 'CONTENT', '1.0.0'),
('audit', 'Audit and Tracking', 'CORE_OPTIONAL', true, false, 'AUDIT', '1.0.0'),
('advanced-search', 'Advanced Search', 'CORE_OPTIONAL', true, false, 'SEARCH', '1.0.0'),
('workflows', 'Workflows', 'CORE_OPTIONAL', true, false, 'WORKFLOW', '1.0.0'),
('notifications', 'Notifications', 'CORE_OPTIONAL', true, false, 'NOTIFICATION', '1.0.0'),
('export-import', 'Export/Import', 'CORE_OPTIONAL', true, false, 'DATA', '1.0.0'),
('backups', 'Backups', 'CORE_OPTIONAL', true, false, 'DATA', '1.0.0');
```

#### Módulos Extensibles (ejemplos)

```sql
-- Módulos Extensibles
INSERT INTO components (code, name, type, is_enabled, is_required, category, version, dependencies) VALUES
('ecommerce', 'E-commerce', 'MODULE', false, false, 'COMMERCE', '1.0.0', 
 '["content-management", "user-management"]'::jsonb),
('blog', 'Blog', 'MODULE', false, false, 'CONTENT', '1.0.0', 
 '["content-management"]'::jsonb),
('wiki', 'Wiki', 'MODULE', false, false, 'CONTENT', '1.0.0', 
 '["content-management", "versioning"]'::jsonb),
('analytics', 'Analytics', 'MODULE', false, false, 'ANALYTICS', '1.0.0', 
 '["content-management"]'::jsonb);
```

## Índices Críticos

- Índices en claves foráneas para JOINs eficientes
- Índices compuestos para queries comunes (site_id, status)
- Índice GIN en JSONB para búsquedas en datos estructurados
- Índices en campos de búsqueda frecuente (slug, code, name)
- Índices en componentes por tipo y estado

## Consideraciones de Performance

1. **Caching**: Jerarquías y metadatos frecuentemente accedidos
2. **Particionamiento**: Considerar particionamiento por instance_id si es necesario
3. **Índices**: Optimizar índices según queries reales
4. **JSONB**: Usar índices GIN para búsquedas en campos JSONB

## Notas

- Todas las tablas principales tienen campos de auditoría (created_at, updated_at, created_by, updated_by)
- Versionamiento se integra con Hibernate Envers
- Soft deletes se pueden implementar con campo `deleted_at` si es necesario
- Permisos se manejan a través de Keycloak con mapeo a estas entidades

