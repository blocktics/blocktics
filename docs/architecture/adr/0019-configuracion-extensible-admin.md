# ADR-0019: Sistema de Configuración Extensible desde Administración

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita que el comportamiento por defecto sea fácilmente escalable desde configuración, sin necesidad de desarrollo complejo. Los usuarios administrativos deben poder personalizar y extender el comportamiento del sistema solo con temas y configuración a nivel de administración.

Requisitos:
- Configuración extensible sin código
- Personalización desde interfaz de administración
- Temas configurables por usuarios administrativos
- Escalabilidad a través de configuración
- Sin necesidad de desarrollo complejo
- Fácil de usar para usuarios no técnicos

## Decisión

Implementar un **sistema de configuración extensible** con **panel de administración** que permita personalizar y escalar el comportamiento del sistema sin código.

### Arquitectura de Configuración

#### 1. Sistema de Configuración Multi-Nivel

```
┌─────────────────────────────────────┐
│   Instance Level Configuration      │
│   - Configuración global             │
│   - Valores por defecto              │
└─────────────────────────────────────┘
           │
           ▼
┌─────────────────────────────────────┐
│   Organization Level Configuration  │
│   - Override de instancia           │
│   - Configuración por organización  │
└─────────────────────────────────────┘
           │
           ▼
┌─────────────────────────────────────┐
│   Site Level Configuration          │
│   - Override de organización        │
│   - Configuración por sitio         │
└─────────────────────────────────────┘
           │
           ▼
┌─────────────────────────────────────┐
│   Page Level Configuration          │
│   - Override de sitio               │
│   - Configuración por página        │
└─────────────────────────────────────┘
```

#### 2. Modelo de Datos de Configuración

```sql
CREATE TABLE configurations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE,
    organization_id UUID REFERENCES organizations(id) ON DELETE CASCADE,
    site_id UUID REFERENCES sites(id) ON DELETE CASCADE,
    page_id UUID REFERENCES pages(id) ON DELETE CASCADE,
    category VARCHAR(100) NOT NULL, -- UI, BEHAVIOR, INTEGRATION, etc.
    key VARCHAR(255) NOT NULL,
    value JSONB NOT NULL, -- Valor flexible
    type VARCHAR(50) NOT NULL, -- STRING, NUMBER, BOOLEAN, JSON, ARRAY, etc.
    description TEXT,
    is_active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT configurations_level_check CHECK (
        (instance_id IS NOT NULL AND organization_id IS NULL AND site_id IS NULL AND page_id IS NULL) OR
        (organization_id IS NOT NULL AND site_id IS NULL AND page_id IS NULL) OR
        (site_id IS NOT NULL AND page_id IS NULL) OR
        (page_id IS NOT NULL)
    ),
    CONSTRAINT configurations_unique_key CHECK (
        (instance_id IS NOT NULL AND organization_id IS NULL AND site_id IS NULL AND page_id IS NULL) OR
        (organization_id IS NOT NULL AND site_id IS NULL AND page_id IS NULL) OR
        (site_id IS NOT NULL AND page_id IS NULL) OR
        (page_id IS NOT NULL)
    )
);

CREATE INDEX idx_configurations_instance ON configurations(instance_id);
CREATE INDEX idx_configurations_organization ON configurations(organization_id);
CREATE INDEX idx_configurations_site ON configurations(site_id);
CREATE INDEX idx_configurations_page ON configurations(page_id);
CREATE INDEX idx_configurations_category ON configurations(category);
CREATE INDEX idx_configurations_key ON configurations(key);
CREATE INDEX idx_configurations_active ON configurations(is_active);
```

#### 3. Sistema de Temas

```sql
CREATE TABLE themes (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE,
    organization_id UUID REFERENCES organizations(id) ON DELETE CASCADE,
    site_id UUID REFERENCES sites(id) ON DELETE CASCADE,
    name VARCHAR(255) NOT NULL,
    code VARCHAR(100) NOT NULL,
    description TEXT,
    is_default BOOLEAN NOT NULL DEFAULT false,
    css_variables JSONB NOT NULL, -- Variables CSS personalizables
    -- Ejemplo: {"primary-color": "#007bff", "secondary-color": "#6c757d", ...}
    custom_css TEXT, -- CSS personalizado adicional
    config JSONB, -- Configuración del tema
    is_active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT themes_code_unique UNIQUE (instance_id, organization_id, site_id, code)
);

CREATE INDEX idx_themes_instance ON themes(instance_id);
CREATE INDEX idx_themes_organization ON themes(organization_id);
CREATE INDEX idx_themes_site ON themes(site_id);
CREATE INDEX idx_themes_default ON themes(is_default);
CREATE INDEX idx_themes_active ON themes(is_active);
```

#### 4. Configuraciones Predefinidas (Schemas)

```sql
CREATE TABLE configuration_schemas (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    category VARCHAR(100) NOT NULL,
    key VARCHAR(255) NOT NULL,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    type VARCHAR(50) NOT NULL, -- STRING, NUMBER, BOOLEAN, JSON, ARRAY, SELECT, etc.
    default_value JSONB,
    validation JSONB, -- Reglas de validación
    -- Ejemplo: {"min": 0, "max": 100, "pattern": "^[a-zA-Z]+$"}
    options JSONB, -- Opciones para tipo SELECT
    -- Ejemplo: [{"value": "option1", "label": "Option 1"}, ...]
    is_required BOOLEAN NOT NULL DEFAULT false,
    is_user_configurable BOOLEAN NOT NULL DEFAULT true, -- Si puede ser configurado por usuario
    level VARCHAR(50) NOT NULL, -- INSTANCE, ORGANIZATION, SITE, PAGE
    ui_component VARCHAR(50), -- INPUT, TEXTAREA, SELECT, COLOR_PICKER, etc.
    ui_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT configuration_schemas_unique UNIQUE (category, key)
);

CREATE INDEX idx_configuration_schemas_category ON configuration_schemas(category);
CREATE INDEX idx_configuration_schemas_level ON configuration_schemas(level);
CREATE INDEX idx_configuration_schemas_user_configurable ON configuration_schemas(is_user_configurable);
```

### Panel de Administración

#### 1. Interfaz de Configuración

**Características:**
- Configuración por categorías (UI, Behavior, Integration, etc.)
- Formularios dinámicos generados desde schemas
- Validación en tiempo real
- Vista previa de cambios
- Historial de cambios
- Exportar/Importar configuración

**Estructura:**
```
Admin Panel
├── Configuration
│   ├── Instance Settings
│   ├── Organization Settings
│   ├── Site Settings
│   └── Page Settings
├── Themes
│   ├── Theme Manager
│   ├── Theme Editor
│   └── Theme Preview
├── Customization
│   ├── UI Customization
│   ├── Behavior Customization
│   └── Integration Settings
└── Extensions
    ├── Plugin Configuration
    └── Custom Fields
```

#### 2. Editor de Temas

**Características:**
- Editor visual de variables CSS
- Color picker para colores
- Vista previa en tiempo real
- Templates de temas
- Exportar/Importar temas
- Aplicar tema a diferentes niveles

**Variables CSS Predefinidas:**
```json
{
  "colors": {
    "primary": "#007bff",
    "secondary": "#6c757d",
    "success": "#28a745",
    "danger": "#dc3545",
    "warning": "#ffc107",
    "info": "#17a2b8"
  },
  "typography": {
    "font-family": "Arial, sans-serif",
    "font-size-base": "16px",
    "font-weight-normal": "400",
    "font-weight-bold": "700"
  },
  "spacing": {
    "spacing-unit": "8px",
    "padding-small": "8px",
    "padding-medium": "16px",
    "padding-large": "24px"
  },
  "layout": {
    "container-max-width": "1200px",
    "border-radius": "4px",
    "box-shadow": "0 2px 4px rgba(0,0,0,0.1)"
  }
}
```

#### 3. Configuración de Comportamiento

**Categorías de Configuración:**

1. **UI Configuration**
   - Layouts
   - Componentes
   - Navegación
   - Responsive breakpoints

2. **Behavior Configuration**
   - Acciones de usuario
   - Validaciones
   - Notificaciones
   - Workflows

3. **Integration Configuration**
   - APIs externas
   - Webhooks
   - SSO
   - Integraciones

4. **Performance Configuration**
   - Caching
   - Lazy loading
   - Asset optimization

5. **Security Configuration**
   - Permisos
   - Autenticación
   - Rate limiting

### API de Configuración

#### REST API

```java
@RestController
@RequestMapping("/api/v1/configurations")
public class ConfigurationController {
    
    @GetMapping("/instance/{instanceId}")
    public ResponseEntity<Map<String, Object>> getInstanceConfig(
            @PathVariable UUID instanceId) {
        // Obtener configuración de instancia
    }
    
    @GetMapping("/organization/{organizationId}")
    public ResponseEntity<Map<String, Object>> getOrganizationConfig(
            @PathVariable UUID organizationId) {
        // Obtener configuración de organización (con override de instancia)
    }
    
    @GetMapping("/site/{siteId}")
    public ResponseEntity<Map<String, Object>> getSiteConfig(
            @PathVariable UUID siteId) {
        // Obtener configuración de sitio (con override de organización)
    }
    
    @GetMapping("/page/{pageId}")
    public ResponseEntity<Map<String, Object>> getPageConfig(
            @PathVariable UUID pageId) {
        // Obtener configuración de página (con override de sitio)
    }
    
    @PostMapping
    public ResponseEntity<Configuration> createConfiguration(
            @Valid @RequestBody ConfigurationDTO dto) {
        // Crear configuración
    }
    
    @PutMapping("/{id}")
    public ResponseEntity<Configuration> updateConfiguration(
            @PathVariable UUID id,
            @Valid @RequestBody ConfigurationDTO dto) {
        // Actualizar configuración
    }
    
    @GetMapping("/schemas")
    public ResponseEntity<List<ConfigurationSchema>> getSchemas(
            @RequestParam(required = false) String category) {
        // Obtener schemas de configuración
    }
}
```

#### Configuración Resuelta (Merged)

```java
@Service
public class ConfigurationService {
    
    public Map<String, Object> getResolvedConfiguration(
            UUID instanceId,
            UUID organizationId,
            UUID siteId,
            UUID pageId) {
        
        // Obtener configuración en cada nivel
        Map<String, Object> instanceConfig = getInstanceConfig(instanceId);
        Map<String, Object> orgConfig = getOrganizationConfig(organizationId);
        Map<String, Object> siteConfig = getSiteConfig(siteId);
        Map<String, Object> pageConfig = getPageConfig(pageId);
        
        // Merge con override (page > site > org > instance)
        Map<String, Object> resolved = new HashMap<>();
        resolved.putAll(instanceConfig);
        resolved.putAll(orgConfig);
        resolved.putAll(siteConfig);
        resolved.putAll(pageConfig);
        
        return resolved;
    }
}
```

### Sistema de Temas

#### Aplicación de Temas

```javascript
// Aplicar tema en frontend
class ThemeManager {
    constructor() {
        this.currentTheme = null;
        this.themeVariables = new Map();
    }
    
    async loadTheme(themeId) {
        const theme = await api.getTheme(themeId);
        this.applyTheme(theme);
    }
    
    applyTheme(theme) {
        const root = document.documentElement;
        
        // Aplicar variables CSS
        Object.entries(theme.css_variables).forEach(([key, value]) => {
            root.style.setProperty(`--${key}`, value);
        });
        
        // Aplicar CSS personalizado
        if (theme.custom_css) {
            this.applyCustomCSS(theme.custom_css);
        }
        
        this.currentTheme = theme;
    }
    
    applyCustomCSS(css) {
        let styleElement = document.getElementById('custom-theme-css');
        if (!styleElement) {
            styleElement = document.createElement('style');
            styleElement.id = 'custom-theme-css';
            document.head.appendChild(styleElement);
        }
        styleElement.textContent = css;
    }
}
```

### Extensibilidad sin Código

#### 1. Configuraciones Personalizadas

- Usuarios pueden crear configuraciones personalizadas
- Schemas definen qué es configurable
- Validación automática según schemas
- Sin necesidad de código

#### 2. Temas Personalizados

- Editor visual de temas
- Variables CSS configurables
- CSS personalizado adicional
- Templates de temas

#### 3. Comportamiento Extensible

- Configuración de workflows
- Configuración de validaciones
- Configuración de notificaciones
- Configuración de integraciones

## Consecuencias

### Positivas
- **Flexibilidad**: Personalización sin código
- **Escalabilidad**: Extensión a través de configuración
- **Usabilidad**: Fácil para usuarios no técnicos
- **Mantenibilidad**: Cambios sin deploy
- **Rapidez**: Cambios inmediatos sin desarrollo

### Negativas
- **Complejidad**: Sistema de configuración más complejo
- **Validación**: Necesita validación robusta
- **Testing**: Más casos de prueba para configuraciones
- **Documentación**: Necesita documentación clara de opciones

### Mitigaciones
- Schemas bien definidos para validación
- UI intuitiva para configuración
- Documentación clara de opciones
- Templates y ejemplos
- Validación en tiempo real

## Implementación

### Herramientas

**Backend:**
- **Spring Boot Configuration**: Para gestión de configuración
- **JSONB**: Para valores flexibles
- **Validation**: Validación según schemas

**Frontend:**
- **Admin Panel**: Interfaz de administración
- **Theme Editor**: Editor visual de temas
- **Dynamic Forms**: Formularios generados desde schemas

## Notas

- Configuración debe ser validada según schemas
- Temas deben ser compatibles con diferentes navegadores
- Documentar todas las opciones de configuración
- Proporcionar templates y ejemplos
- Mantener compatibilidad hacia atrás

