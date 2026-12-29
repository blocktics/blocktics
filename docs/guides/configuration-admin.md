# Guía de Configuración desde Administración - BlockTics

Esta guía explica cómo configurar y personalizar BlockTics desde la interfaz de administración sin necesidad de código.

## Visión General

BlockTics permite personalizar y escalar el comportamiento del sistema solo con configuración desde la interfaz de administración, sin necesidad de desarrollo complejo.

## Niveles de Configuración

### 1. Configuración de Instancia
- Configuración global para toda la instancia
- Valores por defecto para organizaciones y sitios
- Configuración a nivel de sistema

### 2. Configuración de Organización
- Override de configuración de instancia
- Configuración específica por organización
- Aplica a todos los sitios de la organización

### 3. Configuración de Sitio
- Override de configuración de organización
- Configuración específica por sitio
- Aplica a todas las páginas del sitio

### 4. Configuración de Página
- Override de configuración de sitio
- Configuración específica por página
- Aplica solo a esa página

## Categorías de Configuración

### 1. UI Configuration
- Layouts y estructuras
- Componentes y estilos
- Navegación y menús
- Responsive breakpoints

### 2. Behavior Configuration
- Acciones de usuario
- Validaciones
- Notificaciones
- Workflows

### 3. Integration Configuration
- APIs externas
- Webhooks
- SSO
- Integraciones

### 4. Performance Configuration
- Caching
- Lazy loading
- Asset optimization

### 5. Security Configuration
- Permisos
- Autenticación
- Rate limiting

## Sistema de Temas

### Editor Visual de Temas

El editor visual de temas permite personalizar la apariencia del sistema:

1. **Variables CSS**
   - Colores (primary, secondary, success, danger, warning, info)
   - Tipografía (font-family, font-size, font-weight)
   - Espaciado (padding, margin, spacing-unit)
   - Layout (container-width, border-radius, box-shadow)

2. **CSS Personalizado**
   - CSS adicional para personalización avanzada
   - Validación automática
   - Vista previa en tiempo real

3. **Configuración de Tema**
   - Configuración específica del tema
   - Comportamiento del tema
   - Responsive breakpoints

### Aplicación de Temas

Los temas se aplican en orden de prioridad:
1. Tema de página (más específico)
2. Tema de sitio
3. Tema de organización
4. Tema de instancia (más general)

### Templates de Temas

Templates predefinidos disponibles:
- Light Theme
- Dark Theme
- Minimal Theme
- Corporate Theme
- Colorful Theme

## Configuración sin Código

### Crear Configuración Personalizada

1. Ir a Admin Panel → Configuration
2. Seleccionar nivel (Instance, Organization, Site, Page)
3. Seleccionar categoría
4. Agregar nueva configuración
5. Completar formulario (generado desde schema)
6. Guardar configuración

### Crear Tema Personalizado

1. Ir a Admin Panel → Themes
2. Crear nuevo tema
3. Usar editor visual para personalizar:
   - Colores
   - Tipografía
   - Espaciado
   - Layout
4. Agregar CSS personalizado si es necesario
5. Vista previa en tiempo real
6. Guardar tema

### Aplicar Tema

1. Ir a Admin Panel → Themes
2. Seleccionar tema
3. Seleccionar nivel de aplicación
4. Aplicar tema

## Referencias

- [ADR-0019: Sistema de Configuración Extensible](../architecture/adr/0019-configuracion-extensible-admin.md)
- [ADR-0020: Sistema de Temas Configurables](../architecture/adr/0020-sistema-temas-configurables.md)

