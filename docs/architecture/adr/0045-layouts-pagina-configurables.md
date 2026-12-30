# ADR-0045: Layouts de Página Configurables

## Estado

Aceptado

## Fecha

2024

> **Actualización (diciembre de 2026):** el diseño vive en `pages.layout_data` como secciones con columnas y, dentro de
> cada columna, filas opcionales. Se retiraron las plantillas de página. Reglas vigentes: RULE-PAGE-003 y RULE-PAGE-004
> en [`docs/apps/cms/RULES.md`](../../apps/cms/RULES.md).

## Contexto

BlockTics necesita permitir que los administradores configuren la disposición del body de cada página desde el panel de administración. Cada página debe poder tener su propio layout configurable (áreas de contenido, columnas, widgets, etc.) independientemente de la plantilla de sitio aplicada.

Requisitos:
- Layout de página configurable por página
- Configuración desde panel de administración
- Independiente de plantilla de sitio
- Áreas de contenido configurables
- Widgets y componentes configurables
- Preview en tiempo real

## Decisión

Implementar **sistema de layouts de página configurables** que permite definir la disposición del body de cada página individualmente desde el panel de administración.

### Arquitectura de Layouts de Página

```
┌─────────────────────────────────────────────────────────┐
│          Layout de Página                                │
│  ┌────────────────────────────────────────────────────┐ │
│  │  Áreas de Contenido (Configurables)               │ │
│  │  - Columnas (1, 2, 3, 4)                          │ │
│  │  - Áreas personalizadas                            │ │
│  │  - Widgets y componentes                           │ │
│  └────────────────────────────────────────────────────┘ │
│  ┌────────────────────────────────────────────────────┐ │
│  │  Componentes Integrados                            │ │
│  │  - Navegación, Buscador, etc.                     │ │
│  └────────────────────────────────────────────────────┘ │
└─────────────────────────────────────────────────────────┘
```

### Tipos de Layout

#### 1. Layouts Predefinidos

**Single Column (1 Columna):**
```
┌─────────────────────────┐
│     Content Area         │
│                          │
│                          │
└─────────────────────────┘
```

**Two Columns (2 Columnas):**
```
┌──────────┬──────────────┐
│  Left    │   Right      │
│  Column  │   Column     │
│          │              │
└──────────┴──────────────┘
```

**Three Columns (3 Columnas):**
```
┌──────┬──────────┬──────┐
│ Left │  Center  │Right │
│      │          │      │
└──────┴──────────┴──────┘
```

**Sidebar Layout (Con Sidebar):**
```
┌──────────┬──────────────┐
│ Sidebar  │   Content    │
│          │   Area        │
│          │               │
└──────────┴──────────────┘
```

**Grid Layout (Grid):**
```
┌──────┬──────┬──────┐
│ Cell │ Cell │ Cell │
├──────┼──────┼──────┤
│ Cell │ Cell │ Cell │
└──────┴──────┴──────┘
```

#### 2. Layouts Personalizados

**Áreas Personalizadas:**
- Administrador define áreas personalizadas
- Cada área puede contener contenido o componentes
- Áreas con tamaños configurables
- Áreas con posiciones configurables

### Modelo de Datos

#### Tabla de Layouts de Página

```sql
CREATE TABLE page_layouts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE,
    organization_id UUID REFERENCES organizations(id) ON DELETE SET NULL,
    site_id UUID REFERENCES sites(id) ON DELETE SET NULL,
    name VARCHAR(255) NOT NULL,
    code VARCHAR(100) NOT NULL,
    description TEXT,
    layout_type VARCHAR(50) NOT NULL DEFAULT 'CUSTOM', -- SINGLE_COLUMN, TWO_COLUMNS, THREE_COLUMNS, SIDEBAR, GRID, CUSTOM
    structure JSONB NOT NULL, -- Estructura completa del layout
    -- Ejemplo para Two Columns:
    -- {
    --   "type": "two-columns",
    --   "columns": [
    --     {
    --       "id": "left",
    --       "width": "30%",
    --       "order": 1,
    --       "areas": [
    --         {
    --           "id": "left-content",
    --           "type": "content",
    --           "component": null
    --         }
    --       ]
    --     },
    --     {
    --       "id": "right",
    --       "width": "70%",
    --       "order": 2,
    --       "areas": [
    --         {
    --           "id": "right-content",
    --           "type": "content",
    --           "component": null
    --         }
    --       ]
    --     }
    --   ]
    -- }
    -- Ejemplo para Custom:
    -- {
    --   "type": "custom",
    --   "grid": {
    --     "rows": 2,
    --     "columns": 3,
    --     "gap": "20px"
    --   },
    --   "areas": [
    --     {
    --       "id": "area-1",
    --       "row": 1,
    --       "column": 1,
    --       "rowSpan": 1,
    --       "columnSpan": 2,
    --       "type": "content",
    --       "component": null
    --     },
    --     {
    --       "id": "area-2",
    --       "row": 1,
    --       "column": 3,
    --       "rowSpan": 2,
    --       "columnSpan": 1,
    --       "type": "component",
    --       "component": "navigation"
    --     }
    --   ]
    -- }
    styles JSONB, -- Estilos CSS específicos del layout
    -- Ejemplo:
    -- {
    --   "container": {
    --     "maxWidth": "1200px",
    --     "margin": "0 auto",
    --     "padding": "20px"
    --   },
    --   "columns": {
    --     "gap": "20px"
    --   },
    --   "customCSS": ".page-layout { ... }"
    -- }
    is_public BOOLEAN NOT NULL DEFAULT true, -- Layout público o privado
    is_reusable BOOLEAN NOT NULL DEFAULT true, -- Reutilizable entre páginas
    is_active BOOLEAN NOT NULL DEFAULT true,
    usage_count INTEGER NOT NULL DEFAULT 0, -- Contador de uso
    metadata JSONB,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version_number INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT page_layouts_code_unique UNIQUE (instance_id, organization_id, site_id, code),
    CONSTRAINT page_layouts_type_check CHECK (layout_type IN ('SINGLE_COLUMN', 'TWO_COLUMNS', 'THREE_COLUMNS', 'SIDEBAR', 'GRID', 'CUSTOM'))
);

CREATE INDEX idx_page_layouts_instance ON page_layouts(instance_id);
CREATE INDEX idx_page_layouts_organization ON page_layouts(organization_id);
CREATE INDEX idx_page_layouts_site ON page_layouts(site_id);
CREATE INDEX idx_page_layouts_type ON page_layouts(layout_type);
CREATE INDEX idx_page_layouts_public ON page_layouts(is_public);
CREATE INDEX idx_page_layouts_reusable ON page_layouts(is_reusable);
CREATE INDEX idx_page_layouts_active ON page_layouts(is_active);
CREATE INDEX idx_page_layouts_structure_gin ON page_layouts USING GIN (structure);
CREATE INDEX idx_page_layouts_metadata_gin ON page_layouts USING GIN (metadata);
```

#### Relación con Páginas

```sql
-- Agregar campo a tabla pages
ALTER TABLE pages ADD COLUMN page_layout_id UUID REFERENCES page_layouts(id) ON DELETE SET NULL;
CREATE INDEX idx_pages_layout ON pages(page_layout_id);
```

#### Tabla de Áreas de Layout

```sql
CREATE TABLE layout_areas (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    page_layout_id UUID NOT NULL REFERENCES page_layouts(id) ON DELETE CASCADE,
    area_id VARCHAR(100) NOT NULL, -- ID del área en el layout
    area_type VARCHAR(50) NOT NULL DEFAULT 'CONTENT', -- CONTENT, COMPONENT, WIDGET
    component_code VARCHAR(100), -- Código del componente si es tipo COMPONENT
    order_index INTEGER NOT NULL DEFAULT 0,
    config JSONB, -- Configuración específica del área
    -- Ejemplo:
    -- {
    --   "width": "100%",
    --   "height": "auto",
    --   "padding": "20px",
    --   "backgroundColor": "#ffffff",
    --   "componentConfig": {
    --     "navigation": {
    --       "startLevel": 1,
    --       "maxDepth": 3
    --     }
    --   }
    -- }
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    CONSTRAINT layout_areas_unique UNIQUE (page_layout_id, area_id)
);

CREATE INDEX idx_layout_areas_layout ON layout_areas(page_layout_id);
CREATE INDEX idx_layout_areas_type ON layout_areas(area_type);
CREATE INDEX idx_layout_areas_component ON layout_areas(component_code);
CREATE INDEX idx_layout_areas_config_gin ON layout_areas USING GIN (config);
```

### Panel de Administración

#### Editor de Layout de Página

**Interfaz Visual:**
```html
<div id="page-layout-editor">
    <!-- Selector de Layout Predefinido -->
    <div class="layout-selector">
        <label>Layout Predefinido:</label>
        <select id="layout-type">
            <option value="SINGLE_COLUMN">1 Columna</option>
            <option value="TWO_COLUMNS">2 Columnas</option>
            <option value="THREE_COLUMNS">3 Columnas</option>
            <option value="SIDEBAR">Con Sidebar</option>
            <option value="GRID">Grid</option>
            <option value="CUSTOM">Personalizado</option>
        </select>
    </div>
    
    <!-- Preview del Layout -->
    <div class="layout-preview" id="layout-preview">
        <!-- Estructura dinámica según tipo de layout -->
    </div>
    
    <!-- Configuración de Áreas -->
    <div class="area-config-panel" id="area-config">
        <!-- Configuración dinámica según área seleccionada -->
    </div>
    
    <!-- Configuración Avanzada -->
    <div class="advanced-config">
        <h3>Configuración Avanzada</h3>
        <textarea id="layout-structure-json" rows="20"></textarea>
        <button onclick="applyCustomLayout()">Aplicar Layout Personalizado</button>
    </div>
</div>
```

#### Configuración de Áreas

**Configuración de Área de Contenido:**
```javascript
{
    id: "content-area",
    type: "content",
    width: "100%",
    padding: "20px",
    backgroundColor: "#ffffff",
    component: null
}
```

**Configuración de Área de Componente:**
```javascript
{
    id: "sidebar-navigation",
    type: "component",
    componentCode: "navigation",
    width: "250px",
    config: {
        startLevel: 1,
        maxDepth: 3,
        showChildren: true
    }
}
```

### API REST

#### Endpoints para Layouts de Página

```java
@RestController
@RequestMapping("/api/v1/page-layouts")
public class PageLayoutController {
    
    @PostMapping
    public ResponseEntity<PageLayoutDTO> createLayout(
        @RequestBody PageLayoutDTO dto
    ) {
        // Crear layout de página
    }
    
    @GetMapping
    public ResponseEntity<List<PageLayoutDTO>> listLayouts(
        @RequestParam(required = false) UUID instanceId,
        @RequestParam(required = false) UUID organizationId,
        @RequestParam(required = false) UUID siteId,
        @RequestParam(required = false) Boolean isPublic,
        @RequestParam(required = false) Boolean isReusable
    ) {
        // Listar layouts disponibles
    }
    
    @GetMapping("/{id}")
    public ResponseEntity<PageLayoutDTO> getLayout(@PathVariable UUID id) {
        // Obtener layout
    }
    
    @PutMapping("/{id}")
    public ResponseEntity<PageLayoutDTO> updateLayout(
        @PathVariable UUID id,
        @RequestBody PageLayoutDTO dto
    ) {
        // Actualizar layout
    }
    
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteLayout(@PathVariable UUID id) {
        // Eliminar layout
    }
    
    @PostMapping("/{id}/apply")
    public ResponseEntity<Void> applyLayout(
        @PathVariable UUID id,
        @RequestParam UUID pageId
    ) {
        // Aplicar layout a una página
    }
    
    @PostMapping("/{id}/duplicate")
    public ResponseEntity<PageLayoutDTO> duplicateLayout(
        @PathVariable UUID id
    ) {
        // Duplicar layout
    }
}
```

### Renderizado de Layout

#### Renderizado en Frontend

```javascript
class PageLayoutRenderer {
    constructor(layout, page) {
        this.layout = layout;
        this.page = page;
    }
    
    render() {
        const container = document.getElementById('page-content');
        container.innerHTML = '';
        
        switch (this.layout.layoutType) {
            case 'SINGLE_COLUMN':
                return this.renderSingleColumn();
            case 'TWO_COLUMNS':
                return this.renderTwoColumns();
            case 'THREE_COLUMNS':
                return this.renderThreeColumns();
            case 'SIDEBAR':
                return this.renderSidebar();
            case 'GRID':
                return this.renderGrid();
            case 'CUSTOM':
                return this.renderCustom();
        }
    }
    
    renderTwoColumns() {
        const structure = this.layout.structure;
        const html = `
            <div class="page-layout two-columns">
                ${structure.columns.map(col => `
                    <div class="column" style="width: ${col.width}">
                        ${this.renderAreas(col.areas)}
                    </div>
                `).join('')}
            </div>
        `;
        return html;
    }
    
    renderAreas(areas) {
        return areas.map(area => {
            if (area.type === 'content') {
                return `<div class="area content-area" id="${area.id}">${this.page.content}</div>`;
            } else if (area.type === 'component') {
                return `<div class="area component-area" id="${area.id}" data-component="${area.component}"></div>`;
            }
        }).join('');
    }
}
```

### Integración con Plantillas de Sitio

**Jerarquía:**
1. **Plantilla de Sitio**: Define estructura general (header, footer, navegación)
2. **Layout de Página**: Define disposición del body de cada página
3. **Plantilla de Componente**: Define renderizado de componentes específicos

**Ejemplo:**
```
Site Template (Corporate)
  └── Header (fijo)
  └── Navigation (horizontal)
  └── Page Layout (Two Columns)
        └── Left Column (Sidebar)
        └── Right Column (Content)
  └── Footer (fijo)
```

## Consecuencias

### Positivas

- **Flexibilidad**: Cada página puede tener su propio layout
- **Personalización**: Configuración completa desde panel de administración
- **Reutilización**: Layouts reutilizables entre páginas
- **Preview**: Preview en tiempo real de layouts
- **Independencia**: Independiente de plantilla de sitio

### Negativas

- **Complejidad**: Sistema más complejo de mantener
- **Rendimiento**: Renderizado puede ser costoso
- **Aprendizaje**: Curva de aprendizaje para usuarios
- **Consistencia**: Puede afectar consistencia visual

### Mitigaciones

- **Layouts Predefinidos**: Layouts predefinidos para casos comunes
- **Editor Visual**: Editor visual para facilitar configuración
- **Validación**: Validación de layouts antes de aplicar
- **Documentación**: Documentación clara de layouts

## Implementación

### Fase 1: Estructura Base

- [ ] Tabla `page_layouts` en base de datos
- [ ] Tabla `layout_areas` en base de datos
- [ ] Relación con tabla `pages`
- [ ] API REST básica
- [ ] Layouts predefinidos

### Fase 2: Editor Visual

- [ ] Editor visual de layouts
- [ ] Configuración de áreas
- [ ] Preview en tiempo real
- [ ] Aplicación de layouts a páginas

### Fase 3: Renderizado

- [ ] Renderizado de layouts en frontend
- [ ] Integración con componentes
- [ ] Optimización de rendimiento
- [ ] Caché de layouts

## Notas

- Layouts definen disposición del body, no estructura completa
- Cada página puede tener su propio layout
- Layouts pueden ser reutilizables entre páginas
- Compatible con plantillas de sitio (ADR-0044)
- Compatible con plantillas de componentes (ADR-0042)

