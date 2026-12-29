# ADR-0044: Plantillas de Sitio y Estructura Básica

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita un sistema de plantillas de sitio que permita definir la apariencia y estructura básica de los sitios. Las plantillas deben permitir configurar la estructura visual del sitio (header, footer, navegación, áreas de contenido) y ser aplicables a sitios completos, facilitando la creación rápida de sitios con apariencia profesional.

Requisitos:
- Plantillas de sitio configurables
- Estructura básica del sitio (header, footer, navegación, áreas de contenido)
- Aplicable a sitios completos
- Configurable desde panel de administración
- Personalizable por sitio
- Reutilizables entre sitios

## Decisión

Implementar **sistema de plantillas de sitio** que permite definir la estructura básica y apariencia de sitios completos, configurable desde el panel de administración.

### Arquitectura de Plantillas de Sitio

```
┌─────────────────────────────────────────────────────────┐
│          Plantilla de Sitio                              │
│  ┌────────────────────────────────────────────────────┐ │
│  │  Estructura Básica (HTML/CSS)                       │ │
│  │  - Header                                           │ │
│  │  - Navegación                                       │ │
│  │  - Áreas de Contenido (configurables)              │ │
│  │  - Footer                                           │ │
│  └────────────────────────────────────────────────────┘ │
│  ┌────────────────────────────────────────────────────┐ │
│  │  Componentes Integrados                            │ │
│  │  - Navegación, Buscador, etc.                      │ │
│  └────────────────────────────────────────────────────┘ │
│  ┌────────────────────────────────────────────────────┐ │
│  │  Estilos y Temas                                   │ │
│  │  - CSS Variables                                   │ │
│  │  - Temas configurables                            │ │
│  └────────────────────────────────────────────────────┘ │
└─────────────────────────────────────────────────────────┘
```

### Componentes de Plantilla de Sitio

#### 1. Estructura Básica

**Áreas Principales:**
- **Header**: Cabecera del sitio (logo, menú principal, etc.)
- **Navigation**: Navegación principal (horizontal, vertical, sidebar)
- **Content Areas**: Áreas de contenido configurables (1, 2, 3 columnas, etc.)
- **Sidebar**: Barra lateral opcional (izquierda, derecha, o ambas)
- **Footer**: Pie de página (enlaces, información, etc.)

**Estructura HTML Básica:**
```html
<!DOCTYPE html>
<html lang="es">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>{{site.title}}</title>
    <link rel="stylesheet" href="{{site.theme.css}}">
</head>
<body>
    <header id="site-header">
        {{header.content}}
    </header>
    
    <nav id="site-navigation">
        {{navigation.content}}
    </nav>
    
    <main id="site-main">
        <aside id="sidebar-left" class="{{sidebar.left.visible}}">
            {{sidebar.left.content}}
        </aside>
        
        <section id="content-area">
            {{page.content}}
        </section>
        
        <aside id="sidebar-right" class="{{sidebar.right.visible}}">
            {{sidebar.right.content}}
        </aside>
    </main>
    
    <footer id="site-footer">
        {{footer.content}}
    </footer>
</body>
</html>
```

#### 2. Configuración de Áreas

**Áreas Configurables:**
- **Header**: Visible/oculto, altura, posición fija
- **Navigation**: Posición (top, left, right), estilo (horizontal, vertical)
- **Content Layout**: 1 columna, 2 columnas, 3 columnas, sidebar
- **Sidebar Left/Right**: Visible/oculto, ancho, contenido
- **Footer**: Visible/oculto, altura, contenido

### Modelo de Datos

#### Tabla de Plantillas de Sitio

```sql
CREATE TABLE site_templates (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE,
    organization_id UUID REFERENCES organizations(id) ON DELETE SET NULL,
    name VARCHAR(255) NOT NULL,
    code VARCHAR(100) NOT NULL,
    description TEXT,
    version VARCHAR(50) NOT NULL DEFAULT '1.0.0',
    is_public BOOLEAN NOT NULL DEFAULT true, -- Plantilla pública o privada
    is_default BOOLEAN NOT NULL DEFAULT false, -- Plantilla por defecto
    is_active BOOLEAN NOT NULL DEFAULT true,
    structure JSONB NOT NULL, -- Estructura completa de la plantilla
    -- Ejemplo:
    -- {
    --   "header": {
    --     "visible": true,
    --     "height": "80px",
    --     "fixed": false,
    --     "content": "<div>Header content</div>"
    --   },
    --   "navigation": {
    --     "position": "top",
    --     "style": "horizontal",
    --     "component": "navigation"
    --   },
    --   "contentLayout": {
    --     "type": "2-columns",
    --     "sidebarLeft": {
    --       "visible": true,
    --       "width": "250px",
    --       "component": "sidebar-left"
    --     },
    --     "sidebarRight": {
    --       "visible": false
    --     }
    --   },
    --   "footer": {
    --     "visible": true,
    --     "height": "auto",
    --     "content": "<div>Footer content</div>"
    --   }
    -- }
    styles JSONB, -- Estilos CSS (variables, clases, etc.)
    -- Ejemplo:
    -- {
    --   "variables": {
    --     "--primary-color": "#007bff",
    --     "--secondary-color": "#6c757d",
    --     "--font-family": "Arial, sans-serif"
    --   },
    --   "customCSS": ".custom-class { ... }"
    -- }
    components JSONB, -- Componentes integrados en la plantilla
    -- Ejemplo:
    -- {
    --   "header": ["logo", "navigation", "search"],
    --   "sidebar": ["menu", "widget"],
    --   "footer": ["links", "copyright"]
    -- }
    metadata JSONB, -- Metadata adicional
    -- Ejemplo:
    -- {
    --   "author": "BlockTics Team",
    --   "category": "corporate",
    --   "tags": ["modern", "responsive", "clean"],
    --   "previewImage": "/images/templates/corporate-preview.png"
    -- }
    usage_count INTEGER NOT NULL DEFAULT 0, -- Contador de uso
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version_number INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT site_templates_code_unique UNIQUE (instance_id, organization_id, code),
    CONSTRAINT site_templates_structure_check CHECK (jsonb_typeof(structure) = 'object')
);

CREATE INDEX idx_site_templates_instance ON site_templates(instance_id);
CREATE INDEX idx_site_templates_organization ON site_templates(organization_id);
CREATE INDEX idx_site_templates_code ON site_templates(code);
CREATE INDEX idx_site_templates_public ON site_templates(is_public);
CREATE INDEX idx_site_templates_default ON site_templates(is_default);
CREATE INDEX idx_site_templates_active ON site_templates(is_active);
CREATE INDEX idx_site_templates_structure_gin ON site_templates USING GIN (structure);
CREATE INDEX idx_site_templates_metadata_gin ON site_templates USING GIN (metadata);
```

#### Relación con Sitios

```sql
-- Agregar campo a tabla sites
ALTER TABLE sites ADD COLUMN site_template_id UUID REFERENCES site_templates(id) ON DELETE SET NULL;
CREATE INDEX idx_sites_template ON sites(site_template_id);
```

### Panel de Administración

#### Editor de Plantillas de Sitio

**Interfaz Visual:**
```html
<div id="site-template-editor">
    <!-- Estructura Visual -->
    <div class="template-preview">
        <div class="template-area" data-area="header">
            <span class="area-label">Header</span>
            <button class="configure-btn">Configurar</button>
        </div>
        
        <div class="template-area" data-area="navigation">
            <span class="area-label">Navigation</span>
            <button class="configure-btn">Configurar</button>
        </div>
        
        <div class="template-layout">
            <div class="template-area sidebar-left" data-area="sidebar-left">
                <span class="area-label">Sidebar Left</span>
                <button class="configure-btn">Configurar</button>
            </div>
            
            <div class="template-area content-area" data-area="content">
                <span class="area-label">Content Area</span>
                <button class="configure-btn">Configurar</button>
            </div>
            
            <div class="template-area sidebar-right" data-area="sidebar-right">
                <span class="area-label">Sidebar Right</span>
                <button class="configure-btn">Configurar</button>
            </div>
        </div>
        
        <div class="template-area" data-area="footer">
            <span class="area-label">Footer</span>
            <button class="configure-btn">Configurar</button>
        </div>
    </div>
    
    <!-- Configuración de Áreas -->
    <div class="area-config-panel" id="area-config">
        <!-- Configuración dinámica según área seleccionada -->
    </div>
</div>
```

#### Configuración de Áreas

**Configuración de Header:**
```javascript
{
    visible: true,
    height: "80px",
    fixed: false,
    background: "#ffffff",
    content: {
        type: "components",
        components: ["logo", "navigation", "search"]
    }
}
```

**Configuración de Layout:**
```javascript
{
    type: "2-columns", // "1-column", "2-columns", "3-columns", "sidebar-left", "sidebar-right"
    sidebarLeft: {
        visible: true,
        width: "250px",
        component: "sidebar-left"
    },
    sidebarRight: {
        visible: false
    },
    contentWidth: "auto" // "auto", "fixed", "fluid"
}
```

### API REST

#### Endpoints para Plantillas de Sitio

```java
@RestController
@RequestMapping("/api/v1/site-templates")
public class SiteTemplateController {
    
    @PostMapping
    public ResponseEntity<SiteTemplateDTO> createTemplate(
        @RequestBody SiteTemplateDTO dto
    ) {
        // Crear plantilla de sitio
    }
    
    @GetMapping
    public ResponseEntity<List<SiteTemplateDTO>> listTemplates(
        @RequestParam(required = false) UUID instanceId,
        @RequestParam(required = false) UUID organizationId,
        @RequestParam(required = false) Boolean isPublic
    ) {
        // Listar plantillas disponibles
    }
    
    @GetMapping("/{id}")
    public ResponseEntity<SiteTemplateDTO> getTemplate(@PathVariable UUID id) {
        // Obtener plantilla
    }
    
    @PutMapping("/{id}")
    public ResponseEntity<SiteTemplateDTO> updateTemplate(
        @PathVariable UUID id,
        @RequestBody SiteTemplateDTO dto
    ) {
        // Actualizar plantilla
    }
    
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteTemplate(@PathVariable UUID id) {
        // Eliminar plantilla
    }
    
    @PostMapping("/{id}/apply")
    public ResponseEntity<Void> applyTemplate(
        @PathVariable UUID id,
        @RequestParam UUID siteId
    ) {
        // Aplicar plantilla a un sitio
    }
    
    @PostMapping("/{id}/duplicate")
    public ResponseEntity<SiteTemplateDTO> duplicateTemplate(
        @PathVariable UUID id
    ) {
        // Duplicar plantilla
    }
}
```

### Plantillas Predefinidas

#### 1. Corporate (Corporativa)

**Estructura:**
- Header fijo con logo y navegación horizontal
- Content area full-width
- Footer con información corporativa

**Uso:** Sitios corporativos, landing pages

#### 2. Blog (Blog)

**Estructura:**
- Header con logo y navegación
- Content area con sidebar derecho
- Sidebar con categorías, tags, widgets
- Footer minimalista

**Uso:** Blogs, sitios de noticias

#### 3. Portfolio (Portafolio)

**Estructura:**
- Header minimalista
- Content area full-width con grid
- Footer con redes sociales

**Uso:** Portafolios, sitios personales

#### 4. Documentation (Documentación)

**Estructura:**
- Header con logo y búsqueda
- Sidebar izquierdo con navegación
- Content area con documentación
- Footer con enlaces

**Uso:** Sitios de documentación, wikis

### Personalización por Sitio

**Sitios pueden:**
- Seleccionar plantilla de sitio
- Personalizar áreas de la plantilla
- Sobrescribir estilos
- Agregar componentes personalizados

**Ejemplo:**
```java
@Service
public class SiteTemplateService {
    
    public SiteTemplate applyTemplateToSite(UUID templateId, UUID siteId) {
        SiteTemplate template = templateRepository.findById(templateId);
        Site site = siteRepository.findById(siteId);
        
        // Aplicar estructura base
        site.setStructure(template.getStructure());
        
        // Aplicar estilos base
        site.setStyles(template.getStyles());
        
        // Permitir personalización
        site.setCustomConfig(site.getCustomConfig());
        
        return siteRepository.save(site);
    }
}
```

## Consecuencias

### Positivas

- **Rapidez**: Creación rápida de sitios con apariencia profesional
- **Consistencia**: Estructura consistente entre sitios
- **Reutilización**: Plantillas reutilizables entre sitios
- **Personalización**: Personalizable por sitio
- **Flexibilidad**: Configuración flexible de áreas

### Negativas

- **Complejidad**: Sistema más complejo de mantener
- **Limitaciones**: Plantillas pueden limitar creatividad
- **Mantenimiento**: Requiere mantenimiento de plantillas
- **Aprendizaje**: Curva de aprendizaje para usuarios

### Mitigaciones

- **Plantillas Predefinidas**: Plantillas predefinidas para casos comunes
- **Editor Visual**: Editor visual para facilitar creación
- **Personalización**: Permite personalización completa
- **Documentación**: Documentación clara de plantillas

## Implementación

### Fase 1: Estructura Base

- [ ] Tabla `site_templates` en base de datos
- [ ] Relación con tabla `sites`
- [ ] API REST básica
- [ ] Plantillas predefinidas

### Fase 2: Editor Visual

- [ ] Editor visual de plantillas
- [ ] Configuración de áreas
- [ ] Preview en tiempo real
- [ ] Aplicación de plantillas a sitios

### Fase 3: Personalización

- [ ] Personalización por sitio
- [ ] Sobrescritura de estilos
- [ ] Componentes personalizados
- [ ] Exportación/importación de plantillas

## Notas

- Plantillas definen estructura básica, no contenido
- Cada sitio puede personalizar su plantilla
- Plantillas pueden ser públicas o privadas
- Compatible con temas configurables (ADR-0020)
- Compatible con plantillas de componentes (ADR-0042)

