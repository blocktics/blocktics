# ADR-0020: Sistema de Temas Configurables desde Administración

## Estado

Aceptado. **Implementación parcial** (nota del 2026-12-14): hoy el tema existe solo por sitio, en `sites.config.theme` (`SiteThemeConfig`), y se edita en **Gestión del Sitio → Apariencia** (ADR-0056). Los niveles instancia, organización y página, y la columna `sites.theme_id`, no están en uso.

## Fecha

2024

## Contexto

BlockTics necesita un sistema de temas que sea fácilmente configurable desde la interfaz de administración, permitiendo a usuarios no técnicos personalizar la apariencia y comportamiento del sistema sin código.

Requisitos:
- Temas configurables desde administración
- Editor visual de temas
- Variables CSS personalizables
- CSS personalizado adicional
- Aplicación de temas por nivel (instancia, organización, sitio, página)
- Sin necesidad de código

## Decisión

Implementar un **sistema de temas configurables** con **editor visual** que permita personalización completa desde la interfaz de administración.

### Arquitectura de Temas

#### 1. Jerarquía de Temas

```
Instance Theme (Tema Global)
  └── Organization Theme (Override de instancia)
        └── Site Theme (Override de organización)
              └── Page Theme (Override de sitio)
```

#### 2. Componentes de Tema

**1. Variables CSS**
- Colores (primary, secondary, success, danger, warning, info)
- Tipografía (font-family, font-size, font-weight)
- Espaciado (padding, margin, spacing-unit)
- Layout (container-width, border-radius, box-shadow)
- Componentes específicos (button, input, card, etc.)

**2. CSS Personalizado**
- CSS adicional para personalización avanzada
- Validación de CSS
- Vista previa en tiempo real

**3. Configuración de Tema**
- Configuración específica del tema
- Comportamiento del tema
- Responsive breakpoints

#### 3. Editor Visual de Temas

**Características:**
- Color picker para colores
- Sliders para tamaños y espaciado
- Selectores para tipografía
- Vista previa en tiempo real
- Templates de temas
- Exportar/Importar temas

**Interfaz:**
```
Theme Editor
├── Colors
│   ├── Primary Color
│   ├── Secondary Color
│   ├── Success Color
│   └── ...
├── Typography
│   ├── Font Family
│   ├── Font Sizes
│   └── Font Weights
├── Spacing
│   ├── Spacing Unit
│   ├── Padding
│   └── Margin
├── Layout
│   ├── Container Width
│   ├── Border Radius
│   └── Box Shadow
├── Components
│   ├── Button Styles
│   ├── Input Styles
│   └── Card Styles
└── Custom CSS
    └── Additional CSS
```

#### 4. Aplicación de Temas

**Frontend:**
```javascript
// Theme Manager
class ThemeManager {
    constructor() {
        this.currentTheme = null;
        this.themeVariables = new Map();
        this.customCSS = null;
    }
    
    async loadTheme(themeId) {
        const theme = await api.getTheme(themeId);
        this.applyTheme(theme);
    }
    
    applyTheme(theme) {
        const root = document.documentElement;
        
        // Aplicar variables CSS
        this.applyCSSVariables(theme.css_variables, root);
        
        // Aplicar CSS personalizado
        if (theme.custom_css) {
            this.applyCustomCSS(theme.custom_css);
        }
        
        // Aplicar configuración
        if (theme.config) {
            this.applyThemeConfig(theme.config);
        }
        
        this.currentTheme = theme;
    }
    
    applyCSSVariables(variables, element) {
        Object.entries(variables).forEach(([key, value]) => {
            // Convertir camelCase a kebab-case
            const cssKey = key.replace(/([A-Z])/g, '-$1').toLowerCase();
            element.style.setProperty(`--${cssKey}`, value);
        });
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
    
    applyThemeConfig(config) {
        // Aplicar configuración del tema
        // Por ejemplo: breakpoints, comportamientos, etc.
        Object.entries(config).forEach(([key, value]) => {
            // Aplicar configuración según necesidad
        });
    }
}
```

**CSS Variables:**
```css
:root {
    /* Colors */
    --primary-color: #007bff;
    --secondary-color: #6c757d;
    --success-color: #28a745;
    --danger-color: #dc3545;
    --warning-color: #ffc107;
    --info-color: #17a2b8;
    
    /* Typography */
    --font-family: Arial, sans-serif;
    --font-size-base: 16px;
    --font-weight-normal: 400;
    --font-weight-bold: 700;
    
    /* Spacing */
    --spacing-unit: 8px;
    --padding-small: 8px;
    --padding-medium: 16px;
    --padding-large: 24px;
    
    /* Layout */
    --container-max-width: 1200px;
    --border-radius: 4px;
    --box-shadow: 0 2px 4px rgba(0,0,0,0.1);
}
```

#### 5. Templates de Temas

**Templates Predefinidos:**
- Light Theme (tema claro)
- Dark Theme (tema oscuro)
- Minimal Theme (tema minimalista)
- Corporate Theme (tema corporativo)
- Colorful Theme (tema colorido)

**Estructura de Template:**
```json
{
  "name": "Light Theme",
  "css_variables": {
    "primary-color": "#007bff",
    "secondary-color": "#6c757d",
    "background-color": "#ffffff",
    "text-color": "#212529",
    ...
  },
  "config": {
    "responsive": true,
    "animations": true,
    ...
  }
}
```

#### 6. Vista Previa en Tiempo Real

**Características:**
- Vista previa mientras se edita
- Actualización instantánea de cambios
- Múltiples vistas (desktop, tablet, mobile)
- Preview de componentes

**Implementación:**
```javascript
// Vista previa en tiempo real
class ThemePreview {
    constructor(themeEditor, previewContainer) {
        this.themeEditor = themeEditor;
        this.previewContainer = previewContainer;
        this.previewTheme = null;
    }
    
    updatePreview() {
        // Obtener valores del editor
        const theme = this.themeEditor.getTheme();
        
        // Aplicar tema a preview
        const themeManager = new ThemeManager();
        themeManager.applyTheme(theme);
        
        // Actualizar preview container
        this.previewContainer.innerHTML = this.generatePreviewHTML();
    }
    
    generatePreviewHTML() {
        return `
            <div class="preview-container">
                <button class="btn btn-primary">Primary Button</button>
                <button class="btn btn-secondary">Secondary Button</button>
                <input type="text" class="form-control" placeholder="Input">
                <div class="card">
                    <div class="card-body">Card Content</div>
                </div>
            </div>
        `;
    }
}
```

### Resolución de Temas

#### Orden de Prioridad

```java
@Service
public class ThemeService {
    
    public Theme getResolvedTheme(
            UUID instanceId,
            UUID organizationId,
            UUID siteId,
            UUID pageId) {
        
        // Obtener tema en cada nivel
        Theme instanceTheme = getInstanceTheme(instanceId);
        Theme orgTheme = getOrganizationTheme(organizationId);
        Theme siteTheme = getSiteTheme(siteId);
        Theme pageTheme = getPageTheme(pageId);
        
        // Merge con override (page > site > org > instance)
        Theme resolved = new Theme();
        resolved.merge(instanceTheme);
        resolved.merge(orgTheme);
        resolved.merge(siteTheme);
        resolved.merge(pageTheme);
        
        return resolved;
    }
    
    private Theme merge(Theme base, Theme override) {
        // Merge variables CSS
        Map<String, String> mergedVariables = new HashMap<>(base.getCssVariables());
        mergedVariables.putAll(override.getCssVariables());
        
        // Merge CSS personalizado
        String mergedCustomCSS = base.getCustomCSS() + "\n" + override.getCustomCSS();
        
        // Merge configuración
        Map<String, Object> mergedConfig = new HashMap<>(base.getConfig());
        mergedConfig.putAll(override.getConfig());
        
        return new Theme(mergedVariables, mergedCustomCSS, mergedConfig);
    }
}
```

## Consecuencias

### Positivas
- **Personalización Fácil**: Temas configurables sin código
- **Flexibilidad**: Variables CSS personalizables
- **Rapidez**: Cambios inmediatos sin deploy
- **Usabilidad**: Editor visual intuitivo
- **Escalabilidad**: Temas por nivel jerárquico

### Negativas
- **Complejidad**: Sistema de temas más complejo
- **Validación**: Necesita validación de CSS
- **Testing**: Más casos de prueba para temas
- **Compatibilidad**: Compatibilidad entre navegadores

### Mitigaciones
- Validación de CSS personalizado
- Preview en tiempo real
- Templates predefinidos
- Documentación clara
- Validación de variables CSS

## Implementación

### Herramientas

**Frontend:**
- **CSS Variables**: Para variables personalizables
- **Theme Editor**: Interfaz visual de edición
- **Color Picker**: Para selección de colores
- **CSS Validator**: Para validación de CSS personalizado

**Backend:**
- **Theme Service**: Para gestión de temas
- **Theme Resolution**: Para resolución de temas por nivel
- **CSS Validation**: Para validación de CSS

## Notas

- Variables CSS deben ser compatibles con navegadores
- CSS personalizado debe ser validado
- Temas deben tener fallback a tema por defecto
- Documentar todas las variables CSS disponibles
- Proporcionar templates y ejemplos

