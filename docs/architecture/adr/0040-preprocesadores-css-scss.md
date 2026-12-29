# ADR-0040: Preprocesadores CSS - SCSS para Código Más Limpio

## Estado

Aceptado

## Fecha

2024-12-XX

## Contexto

BlockTics usa VanillaJS (HTML, CSS, JavaScript puro) para mantener el código ligero y sin overhead de frameworks. Sin embargo, CSS puro puede volverse verboso y difícil de mantener en proyectos grandes.

Requisitos:
- Código CSS más limpio y mantenible
- Variables, nesting, mixins, funciones
- Compilación que no genere código basura
- Mantener el principio de código limpio y controlado
- Sin overhead innecesario en producción

## Decisión

Usar **SCSS (Sass)** como preprocesador CSS, con compilación limpia que no genere código basura.

### Principios de Uso

#### 1. Compilación Limpia
- **SCSS → CSS**: Compilación directa sin código innecesario
- **Minificación**: Solo en producción (opcional)
- **Sin código basura**: No generar código innecesario o comentarios extra
- **Output optimizado**: CSS compilado debe ser limpio y legible en desarrollo

#### 2. Características Permitidas

**Variables:**
```scss
// Variables para colores, espaciado, tipografía
$primary-color: #007bff;
$spacing-unit: 8px;
$font-family-base: 'Inter', sans-serif;
```

**Nesting (limitado):**
```scss
// Nesting solo cuando mejora legibilidad
.button {
    padding: $spacing-unit * 2;
    
    &:hover {
        background-color: darken($primary-color, 10%);
    }
    
    &--primary {
        background-color: $primary-color;
    }
}
```

**Mixins (para reutilización):**
```scss
// Mixins para código reutilizable
@mixin flex-center {
    display: flex;
    align-items: center;
    justify-content: center;
}

.card {
    @include flex-center;
}
```

**Funciones (para cálculos):**
```scss
// Funciones para cálculos
$spacing-unit: 8px;

@function spacing($multiplier) {
    @return $spacing-unit * $multiplier;
}

.container {
    padding: spacing(2); // 16px
}
```

**Partials e Imports:**
```scss
// Estructura modular
@import 'variables';
@import 'mixins';
@import 'components/button';
@import 'components/card';
```

#### 3. Restricciones

**No permitir:**
- Código innecesario generado por compilación
- Duplicación de código
- Comentarios excesivos en CSS compilado
- Selectores anidados excesivamente (máximo 3 niveles)
- Mixins que generen mucho código innecesario

**Estructura recomendada:**
```
styles/
├── variables.scss      # Variables globales
├── mixins.scss        # Mixins reutilizables
├── functions.scss      # Funciones SCSS
├── base.scss          # Estilos base
├── components/         # Estilos de componentes
│   ├── _button.scss
│   ├── _card.scss
│   └── _form.scss
├── layouts/           # Estilos de layout
│   ├── _header.scss
│   ├── _footer.scss
│   └── _sidebar.scss
└── main.scss          # Archivo principal que importa todo
```

### Build y Compilación

#### Estrategia de Compilación

**Desarrollo:**
- Compilación SCSS → CSS con source maps
- CSS legible y formateado
- Source maps para debugging

**Producción:**
- Compilación SCSS → CSS minificado (opcional)
- Sin source maps
- CSS optimizado y limpio
- Sin comentarios innecesarios

#### Herramientas

**sass (Dart Sass):**
- Compilador oficial de Sass
- Compilación rápida y eficiente
- Output limpio y optimizado
- Sin dependencias pesadas

**Configuración:**
```json
// package.json (solo para desarrollo)
{
  "scripts": {
    "css:build": "sass styles/main.scss:dist/styles/main.css",
    "css:watch": "sass --watch styles/main.scss:dist/styles/main.css",
    "css:build:prod": "sass --style=compressed styles/main.scss:dist/styles/main.css"
  },
  "devDependencies": {
    "sass": "^1.70.0"
  }
}
```

**Nota:** SCSS solo se usa en desarrollo. El CSS compilado se sirve en producción.

### Integración con Microfrontend

**Cada microfrontend puede tener sus propios estilos SCSS:**
```
microfrontends/
├── admin/
│   └── styles/
│       ├── variables.scss
│       ├── components.scss
│       └── main.scss
├── content/
│   └── styles/
│       ├── variables.scss
│       ├── components.scss
│       └── main.scss
└── shared/
    └── styles/
        ├── variables.scss
        ├── mixins.scss
        └── base.scss
```

**Compilación:**
- Cada microfrontend compila su SCSS a CSS
- CSS compilado se incluye en el módulo
- Sin duplicación de estilos

### Validación de Output

**Criterios de calidad:**
- CSS compilado debe ser legible (en desarrollo)
- Sin selectores duplicados innecesarios
- Sin código muerto
- Sin comentarios excesivos
- Selectores optimizados

**Herramientas de validación:**
- PurgeCSS (opcional) para eliminar CSS no usado
- CSS linters para validar calidad
- Herramientas de análisis de tamaño

## Consecuencias

### Positivas
- **Código más limpio**: SCSS permite código más mantenible
- **Reutilización**: Variables, mixins y funciones facilitan reutilización
- **Organización**: Estructura modular con imports
- **Mantenibilidad**: Código más fácil de mantener y actualizar
- **Performance**: CSS compilado sigue siendo óptimo

### Negativas
- **Build step**: Requiere compilación (solo en desarrollo)
- **Herramientas adicionales**: Requiere sass compiler
- **Complejidad**: Añade una capa de abstracción

### Mitigaciones
- Build step solo en desarrollo, CSS compilado en producción
- Herramientas mínimas (solo sass)
- Documentación clara de estructura y convenciones
- Validación de output para asegurar calidad

## Implementación

### Herramientas

**SCSS:**
- **sass (Dart Sass)**: Compilador oficial
- **Versión**: 1.70.0+ (última estable)
- **Uso**: Solo en desarrollo, output limpio

**Opcional:**
- **PurgeCSS**: Para eliminar CSS no usado (opcional)
- **PostCSS**: Para optimizaciones adicionales (opcional)

### Estructura de Archivos

```
frontend/
├── styles/
│   ├── variables.scss
│   ├── mixins.scss
│   ├── functions.scss
│   ├── base.scss
│   ├── components/
│   ├── layouts/
│   └── main.scss
└── dist/
    └── styles/
        └── main.css (compilado)
```

### Convenciones

**Naming:**
- Variables: `$variable-name` (kebab-case)
- Mixins: `@mixin mixin-name` (kebab-case)
- Functions: `@function function-name` (kebab-case)
- Partials: `_partial-name.scss` (con underscore)

**Nesting:**
- Máximo 3 niveles de anidación
- Evitar nesting excesivo
- Usar BEM cuando sea apropiado

**Organización:**
- Un archivo SCSS por componente
- Variables globales en un solo lugar
- Mixins reutilizables centralizados

## Notas

- SCSS es una herramienta de desarrollo, no una dependencia de producción
- El CSS compilado se sirve directamente, no se requiere runtime de SCSS
- La compilación debe generar código limpio sin basura
- Esta decisión aplica a todas las herramientas de desarrollo similares (preprocesadores, transpiladores, etc.)
- Siempre validar que el output no contenga código innecesario

## Relación con Otros ADRs

- **ADR-0002**: Stack Tecnológico - Complementa la decisión de VanillaJS
- **ADR-0012**: Microfrontend VanillaJS - Actualiza la estrategia de CSS
- **ADR-0020**: Sistema de Temas - SCSS facilita la gestión de temas

