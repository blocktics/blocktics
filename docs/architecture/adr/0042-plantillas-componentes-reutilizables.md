# ADR-0042: Plantillas de Componentes Reutilizables (Application Display Templates)

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita un sistema de plantillas para componentes que permita:
1. **Modificar comportamiento de componentes**: Cada componente debe poder modificar su comportamiento desde plantillas
2. **Atributos configurables**: Cada componente debe exponer atributos clave que puedan ser referenciados desde plantillas
3. **Plantillas reutilizables**: Las plantillas deben ser reutilizables y estar almacenadas en base de datos
4. **Sistema de plantillas de componentes**: Similar a sistemas de plantillas de componentes existentes en plataformas enterprise, pero usando JSON en lugar de XML
5. **Flexibilidad**: Permitir personalizar cómo se renderizan los componentes sin modificar código

Requisitos:
- Plantillas en JSON (no XML)
- Plantillas reutilizables en base de datos
- Atributos configurables por componente
- Sistema de herencia de plantillas
- Validación de plantillas contra esquemas de componentes

## Decisión

Implementar un **sistema de plantillas de componentes reutilizables** basado en JSON, similar a sistemas de plantillas de componentes existentes en plataformas enterprise, donde cada componente define sus atributos configurables y las plantillas pueden modificar su comportamiento.

### Arquitectura del Sistema de Plantillas

```
┌─────────────────────────────────────────────────────────┐
│              Componente (Navigation, Content, etc.)    │
│                                                           │
│  ┌───────────────────────────────────────────────────┐  │
│  │  Component Attributes (Atributos Configurables)  │  │
│  │  - startLevel: "site" | "organization" | ...      │  │
│  │  - maxDepth: number                                │  │
│  │  - displayType: "tree" | "menu" | "breadcrumb"    │  │
│  │  - showHidden: boolean                             │  │
│  │  - ...                                             │  │
│  └───────────────────────────────────────────────────┘  │
│                       │                                   │
│                       ▼                                   │
│  ┌───────────────────────────────────────────────────┐  │
│  │  Template Engine (Motor de Plantillas)            │  │
│  │  - Carga template desde BD                        │  │
│  │  - Valida template contra schema                  │  │
│  │  - Aplica template a componente                   │  │
│  └───────────────────────────────────────────────────┘  │
│                       │                                   │
│                       ▼                                   │
│  ┌───────────────────────────────────────────────────┐  │
│  │  Template (JSON) - Desde Base de Datos           │  │
│  │  - Configura atributos                           │  │
│  │  - Define estructura HTML                         │  │
│  │  - Define estilos CSS                             │  │
│  │  - Define comportamiento JS                       │  │
│  └───────────────────────────────────────────────────┘  │
│                       │                                   │
│                       ▼                                   │
│  ┌───────────────────────────────────────────────────┐  │
│  │  Rendered Component (Componente Renderizado)     │  │
│  │  - HTML generado                                 │  │
│  │  - CSS aplicado                                  │  │
│  │  - JS ejecutado                                  │  │
│  └───────────────────────────────────────────────────┘  │
└─────────────────────────────────────────────────────────┘
```

### Definición de Atributos por Componente

**Cada componente define sus atributos configurables:**

```java
@Component
public class NavigationComponent implements TemplateableComponent {
    
    @Override
    public ComponentAttributeSchema getAttributeSchema() {
        return ComponentAttributeSchema.builder()
            .componentCode("navigation")
            .attributes(List.of(
                ComponentAttribute.builder()
                    .name("startLevel")
                    .type(AttributeType.STRING)
                    .description("Nivel desde donde empezar a listar")
                    .defaultValue("site")
                    .options(List.of("instance", "organization", "site", "page"))
                    .required(false)
                    .build(),
                ComponentAttribute.builder()
                    .name("maxDepth")
                    .type(AttributeType.INTEGER)
                    .description("Profundidad máxima de navegación")
                    .defaultValue(3)
                    .min(1)
                    .max(10)
                    .required(false)
                    .build(),
                ComponentAttribute.builder()
                    .name("displayType")
                    .type(AttributeType.STRING)
                    .description("Tipo de visualización")
                    .defaultValue("menu")
                    .options(List.of("tree", "menu", "breadcrumb", "dropdown"))
                    .required(false)
                    .build(),
                ComponentAttribute.builder()
                    .name("showHidden")
                    .type(AttributeType.BOOLEAN)
                    .description("Mostrar páginas ocultas")
                    .defaultValue(false)
                    .required(false)
                    .build()
            ))
            .build();
    }
    
    @Override
    public ComponentData render(ComponentContext context, Map<String, Object> attributes) {
        // Obtener template
        ComponentTemplate template = getTemplate(context.getTemplateId());
        
        // Aplicar atributos desde template
        Map<String, Object> templateAttributes = template.getAttributes();
        attributes.putAll(templateAttributes);
        
        // Renderizar componente
        return renderComponent(context, attributes);
    }
}
```

### Formato JSON de Plantillas

**Estructura de plantilla JSON:**

```json
{
  "id": "uuid",
  "code": "navigation-menu-default",
  "name": "Navigation Menu Default",
  "description": "Plantilla por defecto para navegación en menú",
  "componentCode": "navigation",
  "version": "1.0.0",
  "attributes": {
    "startLevel": "site",
    "maxDepth": 3,
    "displayType": "menu",
    "showHidden": false,
    "cssClass": "nav-menu",
    "itemClass": "nav-item",
    "linkClass": "nav-link"
  },
  "structure": {
    "html": "<nav class=\"{{cssClass}}\">\n  <ul class=\"nav-list\">\n    {{#items}}\n    <li class=\"{{itemClass}}\">\n      <a href=\"{{url}}\" class=\"{{linkClass}}\">{{title}}</a>\n      {{#children}}\n      <ul class=\"nav-submenu\">\n        {{>navigation-item}}\n      </ul>\n      {{/children}}\n    </li>\n    {{/items}}\n  </ul>\n</nav>",
    "partials": {
      "navigation-item": "<li class=\"{{itemClass}}\">\n  <a href=\"{{url}}\" class=\"{{linkClass}}\">{{title}}</a>\n  {{#children}}\n  <ul class=\"nav-submenu\">\n    {{>navigation-item}}\n  </ul>\n  {{/children}}\n</li>"
    }
  },
  "styles": {
    "css": ".nav-menu {\n  display: flex;\n  list-style: none;\n  margin: 0;\n  padding: 0;\n}\n\n.nav-item {\n  margin: 0 10px;\n}\n\n.nav-link {\n  text-decoration: none;\n  color: #333;\n  transition: color 0.3s;\n}\n\n.nav-link:hover {\n  color: #007bff;\n}\n\n.nav-submenu {\n  display: none;\n  position: absolute;\n  list-style: none;\n  margin: 0;\n  padding: 0;\n}\n\n.nav-item:hover .nav-submenu {\n  display: block;\n}",
    "cssVariables": {
      "primary-color": "#007bff",
      "hover-color": "#0056b3",
      "spacing": "10px"
    }
  },
  "behavior": {
    "javascript": "class NavigationMenu {\n  constructor(element, config) {\n    this.element = element;\n    this.config = config;\n    this.init();\n  }\n\n  init() {\n    this.setupEventListeners();\n    this.setupAccessibility();\n  }\n\n  setupEventListeners() {\n    const items = this.element.querySelectorAll('.nav-item');\n    items.forEach(item => {\n      item.addEventListener('mouseenter', () => {\n        this.showSubmenu(item);\n      });\n      item.addEventListener('mouseleave', () => {\n        this.hideSubmenu(item);\n      });\n    });\n  }\n\n  setupAccessibility() {\n    const items = this.element.querySelectorAll('.nav-item');\n    items.forEach(item => {\n      const link = item.querySelector('.nav-link');\n      const submenu = item.querySelector('.nav-submenu');\n      if (submenu) {\n        link.setAttribute('aria-haspopup', 'true');\n        link.setAttribute('aria-expanded', 'false');\n      }\n    });\n  }\n\n  showSubmenu(item) {\n    const submenu = item.querySelector('.nav-submenu');\n    if (submenu) {\n      submenu.style.display = 'block';\n      const link = item.querySelector('.nav-link');\n      link.setAttribute('aria-expanded', 'true');\n    }\n  }\n\n  hideSubmenu(item) {\n    const submenu = item.querySelector('.nav-submenu');\n    if (submenu) {\n      submenu.style.display = 'none';\n      const link = item.querySelector('.nav-link');\n      link.setAttribute('aria-expanded', 'false');\n    }\n  }\n}\n\n// Inicializar\nconst navMenus = document.querySelectorAll('.nav-menu');\nnavMenus.forEach(menu => {\n  new NavigationMenu(menu, {\n    startLevel: '{{attributes.startLevel}}',\n    maxDepth: {{attributes.maxDepth}},\n    displayType: '{{attributes.displayType}}'\n  });\n});"
  },
  "metadata": {
    "author": "BlockTics Team",
    "createdAt": "2024-01-01T00:00:00Z",
    "updatedAt": "2024-01-01T00:00:00Z",
    "tags": ["navigation", "menu", "default"],
    "isPublic": true,
    "isDefault": true
  }
}
```

### Ejemplo: Plantilla de Navegación con startLevel

**Plantilla JSON para navegación desde "organization":**

```json
{
  "code": "navigation-org-level",
  "name": "Navigation from Organization Level",
  "componentCode": "navigation",
  "attributes": {
    "startLevel": "organization",
    "maxDepth": 5,
    "displayType": "tree",
    "showHidden": false,
    "cssClass": "org-nav",
    "itemClass": "org-nav-item"
  },
  "structure": {
    "html": "<nav class=\"{{cssClass}}\">\n  <div class=\"nav-tree\">\n    {{#items}}\n    <div class=\"{{itemClass}}\" data-level=\"{{level}}\">\n      <a href=\"{{url}}\">{{title}}</a>\n      {{#children}}\n      <div class=\"nav-children\">\n        {{>navigation-item}}\n      </div>\n      {{/children}}\n    </div>\n    {{/items}}\n  </div>\n</nav>"
  },
  "styles": {
    "css": ".org-nav {\n  padding: 20px;\n}\n\n.nav-tree {\n  display: flex;\n  flex-direction: column;\n}\n\n.org-nav-item {\n  padding: 8px 0;\n  border-bottom: 1px solid #eee;\n}\n\n.org-nav-item[data-level=\"1\"] {\n  font-weight: bold;\n}\n\n.org-nav-item[data-level=\"2\"] {\n  padding-left: 20px;\n}\n\n.org-nav-item[data-level=\"3\"] {\n  padding-left: 40px;\n}"
  }
}
```

### Modelo de Datos

**Tabla de Plantillas de Componentes:**

```sql
CREATE TABLE component_templates (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE,
    organization_id UUID REFERENCES organizations(id) ON DELETE SET NULL,
    site_id UUID REFERENCES sites(id) ON DELETE SET NULL,
    code VARCHAR(100) NOT NULL, -- Código único de la plantilla
    name VARCHAR(255) NOT NULL,
    description TEXT,
    component_code VARCHAR(100) NOT NULL, -- Código del componente (navigation, content, etc.)
    version VARCHAR(50) NOT NULL DEFAULT '1.0.0',
    template_data JSONB NOT NULL, -- Datos completos de la plantilla (JSON)
    -- Ejemplo: {"attributes": {...}, "structure": {...}, "styles": {...}, "behavior": {...}}
    attribute_schema JSONB, -- Schema de atributos validado contra el componente
    is_public BOOLEAN NOT NULL DEFAULT true, -- Plantilla pública o privada
    is_default BOOLEAN NOT NULL DEFAULT false, -- Plantilla por defecto para el componente
    is_active BOOLEAN NOT NULL DEFAULT true, -- Plantilla activa
    usage_count INTEGER NOT NULL DEFAULT 0, -- Contador de uso
    metadata JSONB, -- Metadata adicional
    -- Ejemplo: {"author": "...", "tags": [...], "createdAt": "...", "updatedAt": "..."}
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version_number INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT component_templates_code_unique UNIQUE (instance_id, organization_id, site_id, component_code, code),
    CONSTRAINT component_templates_component_check CHECK (component_code IN ('navigation', 'content', 'search', 'user-profile', 'etc'))
);

CREATE INDEX idx_component_templates_instance ON component_templates(instance_id);
CREATE INDEX idx_component_templates_organization ON component_templates(organization_id);
CREATE INDEX idx_component_templates_site ON component_templates(site_id);
CREATE INDEX idx_component_templates_component ON component_templates(component_code);
CREATE INDEX idx_component_templates_code ON component_templates(code);
CREATE INDEX idx_component_templates_default ON component_templates(is_default);
CREATE INDEX idx_component_templates_active ON component_templates(is_active);
CREATE INDEX idx_component_templates_template_data_gin ON component_templates USING GIN (template_data);
CREATE INDEX idx_component_templates_attribute_schema_gin ON component_templates USING GIN (attribute_schema);
```

### Sistema de Registro de Componentes

**Interfaz para Componentes con Plantillas:**

```java
public interface TemplateableComponent {
    
    /**
     * Obtiene el código del componente
     */
    String getComponentCode();
    
    /**
     * Obtiene el schema de atributos configurables del componente
     */
    ComponentAttributeSchema getAttributeSchema();
    
    /**
     * Renderiza el componente usando una plantilla
     */
    ComponentData render(ComponentContext context, Map<String, Object> attributes);
    
    /**
     * Valida los atributos contra el schema
     */
    boolean validateAttributes(Map<String, Object> attributes);
}
```

**Servicio de Plantillas:**

```java
@Service
public class ComponentTemplateService {
    
    @Autowired
    private ComponentTemplateRepository templateRepository;
    
    @Autowired
    private ComponentRegistry componentRegistry;
    
    /**
     * Obtiene plantilla por código
     */
    public ComponentTemplate getTemplate(String componentCode, String templateCode, UUID instanceId) {
        return templateRepository.findByCode(componentCode, templateCode, instanceId)
            .orElseThrow(() -> new TemplateNotFoundException("Template not found: " + templateCode));
    }
    
    /**
     * Obtiene plantilla por defecto para un componente
     */
    public ComponentTemplate getDefaultTemplate(String componentCode, UUID instanceId) {
        return templateRepository.findDefaultByComponentCode(componentCode, instanceId)
            .orElseThrow(() -> new TemplateNotFoundException("Default template not found for: " + componentCode));
    }
    
    /**
     * Crea nueva plantilla
     */
    public ComponentTemplate createTemplate(ComponentTemplateCreateRequest request) {
        // Validar que el componente existe
        TemplateableComponent component = componentRegistry.getComponent(request.getComponentCode());
        if (component == null) {
            throw new ComponentNotFoundException("Component not found: " + request.getComponentCode());
        }
        
        // Validar atributos contra schema del componente
        ComponentAttributeSchema schema = component.getAttributeSchema();
        validateAttributes(request.getTemplateData().getAttributes(), schema);
        
        // Crear plantilla
        ComponentTemplate template = new ComponentTemplate();
        template.setCode(request.getCode());
        template.setName(request.getName());
        template.setDescription(request.getDescription());
        template.setComponentCode(request.getComponentCode());
        template.setTemplateData(request.getTemplateData());
        template.setAttributeSchema(schema.toJson());
        template.setIsPublic(request.getIsPublic());
        template.setIsDefault(request.getIsDefault());
        
        return templateRepository.save(template);
    }
    
    /**
     * Valida atributos contra schema
     */
    private void validateAttributes(Map<String, Object> attributes, ComponentAttributeSchema schema) {
        for (ComponentAttribute attribute : schema.getAttributes()) {
            Object value = attributes.get(attribute.getName());
            
            if (attribute.isRequired() && value == null) {
                throw new ValidationException("Required attribute missing: " + attribute.getName());
            }
            
            if (value != null) {
                validateAttributeType(value, attribute);
                if (attribute.getOptions() != null && !attribute.getOptions().contains(value)) {
                    throw new ValidationException("Invalid value for attribute: " + attribute.getName());
                }
            }
        }
    }
}
```

### API REST

**API de Plantillas:**

```java
@RestController
@RequestMapping("/api/v1/component-templates")
public class ComponentTemplateController {
    
    @Autowired
    private ComponentTemplateService templateService;
    
    /**
     * Listar plantillas por componente
     */
    @GetMapping("/{componentCode}")
    public ResponseEntity<List<ComponentTemplateDTO>> getTemplates(
            @PathVariable String componentCode,
            @RequestParam(required = false) UUID instanceId) {
        
        List<ComponentTemplate> templates = templateService.getTemplatesByComponent(componentCode, instanceId);
        return ResponseEntity.ok(templates.stream()
            .map(this::toDTO)
            .collect(Collectors.toList()));
    }
    
    /**
     * Obtener plantilla específica
     */
    @GetMapping("/{componentCode}/{templateCode}")
    public ResponseEntity<ComponentTemplateDTO> getTemplate(
            @PathVariable String componentCode,
            @PathVariable String templateCode,
            @RequestParam(required = false) UUID instanceId) {
        
        ComponentTemplate template = templateService.getTemplate(componentCode, templateCode, instanceId);
        return ResponseEntity.ok(toDTO(template));
    }
    
    /**
     * Crear nueva plantilla
     */
    @PostMapping
    public ResponseEntity<ComponentTemplateDTO> createTemplate(
            @RequestBody ComponentTemplateCreateRequest request) {
        
        ComponentTemplate template = templateService.createTemplate(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(toDTO(template));
    }
    
    /**
     * Actualizar plantilla
     */
    @PutMapping("/{componentCode}/{templateCode}")
    public ResponseEntity<ComponentTemplateDTO> updateTemplate(
            @PathVariable String componentCode,
            @PathVariable String templateCode,
            @RequestBody ComponentTemplateUpdateRequest request) {
        
        ComponentTemplate template = templateService.updateTemplate(componentCode, templateCode, request);
        return ResponseEntity.ok(toDTO(template));
    }
    
    /**
     * Obtener schema de atributos de un componente
     */
    @GetMapping("/{componentCode}/schema")
    public ResponseEntity<ComponentAttributeSchemaDTO> getAttributeSchema(
            @PathVariable String componentCode) {
        
        TemplateableComponent component = componentRegistry.getComponent(componentCode);
        if (component == null) {
            return ResponseEntity.notFound().build();
        }
        
        ComponentAttributeSchema schema = component.getAttributeSchema();
        return ResponseEntity.ok(toSchemaDTO(schema));
    }
}
```

### Frontend - Editor de Plantillas

**Editor visual de plantillas:**

```javascript
class ComponentTemplateEditor {
    constructor(componentCode) {
        this.componentCode = componentCode;
        this.template = null;
        this.schema = null;
    }
    
    async loadSchema() {
        const response = await fetch(`/api/v1/component-templates/${this.componentCode}/schema`);
        this.schema = await response.json();
        this.renderEditor();
    }
    
    renderEditor() {
        return `
            <div class="template-editor">
                <h2>Editor de Plantilla: ${this.componentCode}</h2>
                
                <div class="editor-tabs">
                    <button class="tab active" data-tab="attributes">Atributos</button>
                    <button class="tab" data-tab="structure">Estructura HTML</button>
                    <button class="tab" data-tab="styles">Estilos CSS</button>
                    <button class="tab" data-tab="behavior">Comportamiento JS</button>
                    <button class="tab" data-tab="preview">Vista Previa</button>
                </div>
                
                <div class="editor-content">
                    <div class="tab-panel active" data-panel="attributes">
                        ${this.renderAttributesEditor()}
                    </div>
                    
                    <div class="tab-panel" data-panel="structure">
                        ${this.renderStructureEditor()}
                    </div>
                    
                    <div class="tab-panel" data-panel="styles">
                        ${this.renderStylesEditor()}
                    </div>
                    
                    <div class="tab-panel" data-panel="behavior">
                        ${this.renderBehaviorEditor()}
                    </div>
                    
                    <div class="tab-panel" data-panel="preview">
                        ${this.renderPreview()}
                    </div>
                </div>
            </div>
        `;
    }
    
    renderAttributesEditor() {
        return `
            <div class="attributes-editor">
                <h3>Atributos Configurables</h3>
                ${this.schema.attributes.map(attr => `
                    <div class="attribute-field">
                        <label>${attr.name}</label>
                        <span class="attribute-type">${attr.type}</span>
                        ${attr.description ? `<p class="attribute-description">${attr.description}</p>` : ''}
                        
                        ${this.renderAttributeInput(attr)}
                        
                        ${attr.defaultValue ? `<span class="default-value">Default: ${attr.defaultValue}</span>` : ''}
                    </div>
                `).join('')}
            </div>
        `;
    }
    
    renderAttributeInput(attribute) {
        switch (attribute.type) {
            case 'STRING':
                if (attribute.options) {
                    return `<select name="${attribute.name}">
                        ${attribute.options.map(opt => `
                            <option value="${opt}">${opt}</option>
                        `).join('')}
                    </select>`;
                }
                return `<input type="text" name="${attribute.name}" value="${attribute.defaultValue || ''}">`;
            
            case 'INTEGER':
                return `<input type="number" name="${attribute.name}" 
                    min="${attribute.min || ''}" 
                    max="${attribute.max || ''}" 
                    value="${attribute.defaultValue || ''}">`;
            
            case 'BOOLEAN':
                return `<input type="checkbox" name="${attribute.name}" ${attribute.defaultValue ? 'checked' : ''}>`;
            
            default:
                return `<input type="text" name="${attribute.name}" value="${attribute.defaultValue || ''}">`;
        }
    }
}
```

### Ejemplos de Plantillas

#### 1. Navegación - Menú Horizontal

```json
{
  "code": "navigation-horizontal-menu",
  "name": "Navigation Horizontal Menu",
  "componentCode": "navigation",
  "attributes": {
    "startLevel": "site",
    "maxDepth": 2,
    "displayType": "menu",
    "showHidden": false,
    "cssClass": "nav-horizontal",
    "itemClass": "nav-item",
    "linkClass": "nav-link"
  },
  "structure": {
    "html": "<nav class=\"{{cssClass}}\">\n  <ul class=\"nav-list\">\n    {{#items}}\n    <li class=\"{{itemClass}}\">\n      <a href=\"{{url}}\" class=\"{{linkClass}}\">{{title}}</a>\n    </li>\n    {{/items}}\n  </ul>\n</nav>"
  }
}
```

#### 2. Navegación - Breadcrumb

```json
{
  "code": "navigation-breadcrumb",
  "name": "Navigation Breadcrumb",
  "componentCode": "navigation",
  "attributes": {
    "startLevel": "site",
    "maxDepth": 10,
    "displayType": "breadcrumb",
    "showHidden": false,
    "separator": " > ",
    "cssClass": "breadcrumb"
  },
  "structure": {
    "html": "<nav class=\"{{cssClass}}\">\n  <ol class=\"breadcrumb-list\">\n    {{#items}}\n    <li class=\"breadcrumb-item\">\n      <a href=\"{{url}}\">{{title}}</a>\n      {{#unless @last}}<span class=\"separator\">{{separator}}</span>{{/unless}}\n    </li>\n    {{/items}}\n  </ol>\n</nav>"
  }
}
```

#### 3. Contenido - Lista de Artículos

```json
{
  "code": "content-article-list",
  "name": "Content Article List",
  "componentCode": "content",
  "attributes": {
    "contentType": "article",
    "pageSize": 10,
    "sortBy": "createdAt",
    "sortOrder": "desc",
    "showExcerpt": true,
    "excerptLength": 150,
    "showAuthor": true,
    "showDate": true,
    "cssClass": "article-list"
  },
  "structure": {
    "html": "<div class=\"{{cssClass}}\">\n  {{#items}}\n  <article class=\"article-item\">\n    <h2><a href=\"{{url}}\">{{title}}</a></h2>\n    {{#showExcerpt}}<p class=\"excerpt\">{{excerpt}}</p>{{/showExcerpt}}\n    {{#showAuthor}}<span class=\"author\">{{author}}</span>{{/showAuthor}}\n    {{#showDate}}<span class=\"date\">{{createdAt}}</span>{{/showDate}}\n  </article>\n  {{/items}}\n</div>"
  }
}
```

## Consecuencias

### Positivas
- **Flexibilidad**: Personalizar componentes sin modificar código
- **Reutilización**: Plantillas reutilizables en múltiples sitios
- **Mantenibilidad**: Separación entre lógica y presentación
- **Extensibilidad**: Fácil agregar nuevos atributos a componentes
- **Consistencia**: Similar a sistemas de plantillas de componentes enterprise pero con JSON

### Negativas
- **Complejidad**: Sistema más complejo de implementar
- **Validación**: Necesita validación robusta de plantillas
- **Performance**: Validación y renderizado pueden ser costosos

### Mitigaciones
- Caché de plantillas compiladas
- Validación estricta contra schemas
- Editor visual para facilitar creación
- Plantillas predefinidas incluidas

## Implementación

### Fase 1: Sistema Base
- Interfaz TemplateableComponent
- Servicio de plantillas
- Modelo de datos

### Fase 2: Componentes Core
- Navegación con plantillas
- Contenido con plantillas
- Búsqueda con plantillas

### Fase 3: Editor Visual
- Editor de plantillas
- Preview en tiempo real
- Validación de atributos

### Fase 4: Plantillas Predefinidas
- Plantillas por defecto para cada componente
- Plantillas de ejemplo
- Documentación de plantillas

## Notas

- Similar a sistemas de plantillas de componentes enterprise pero con JSON
- Atributos configurables por componente
- Plantillas reutilizables en base de datos
- Validación contra schemas de componentes
- Editor visual para facilitar creación

