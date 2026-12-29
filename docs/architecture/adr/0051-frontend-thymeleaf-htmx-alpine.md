# ADR-0051: Frontend — Thymeleaf + HTMX + Alpine.js

## Estado

Aceptado

## Fecha

2026-05

## Supersede

ADR-0050: Consolidación Frontend — Single Vue 3 SPA

---

## Contexto

ADR-0050 consolidó el frontend en un único SPA Vue 3. Sin embargo, al definir BlockTics
como plataforma base extensible (Principio 14), surgió un requisito más fuerte: las apps
instalables deben poder contribuir sus propias vistas sin que el platform conozca su
implementación de frontend, y sin necesidad de un contrato de componentes JavaScript.

Además, para un panel de administración interno:
- SEO no es relevante
- La interactividad requerida es moderada (formularios, tablas, filtros)
- El peso inicial de un SPA (~200KB gzip) no aporta valor proporcional
- El equipo es pequeño y mantener un build pipeline JS complejo tiene costo real

Un análisis de opciones llevó a evaluar el enfoque **server-side rendering + hipermedia**,
que resuelve la extensibilidad de apps de forma más simple y sin lock-in de framework.

---

## Decisión

Adoptar **Thymeleaf + HTMX + Alpine.js** como stack de frontend para el admin panel.

### Thymeleaf (server-side rendering)
Spring Boot renderiza HTML completo en el servidor. Las apps contribuyen sus propias
plantillas en `src/main/resources/templates/<appname>/` — Spring las resuelve del
classpath automáticamente al ensamblar el JAR.

### HTMX (hipermedia)
Reemplaza la navegación SPA con requests parciales declarativos en HTML. Sin JavaScript,
sin build step, sin estado de cliente. El servidor sigue siendo la fuente de verdad.

```html
<!-- Actualizar solo la tabla al cambiar el filtro -->
<select hx-get="/admin/cms/content" hx-target="#content-list" hx-trigger="change">
  <option value="DRAFT">Borradores</option>
  <option value="PUBLISHED">Publicados</option>
</select>
<tbody id="content-list" hx-get="/admin/cms/content" hx-trigger="load"></tbody>
```

### Alpine.js (reactividad local)
Para estado de UI que no requiere ir al servidor: mostrar/ocultar, validación inline,
toggles, menús. ~15KB, sin build step.

```html
<div x-data="{ open: false }">
  <button @click="open = !open">Opciones</button>
  <div x-show="open" x-transition>...</div>
</div>
```

### Layout del admin shell

Thymeleaf Layout Dialect provee un layout maestro que envuelve todas las vistas:

```html
<!-- platform: templates/layout/admin.html -->
<html>
  <body>
    <aside th:replace="~{layout/sidebar :: nav(${navItems})}"></aside>
    <main layout:fragment="content"></main>
  </body>
</html>

<!-- app-cms: templates/cms/content-list.html -->
<html th:replace="~{layout/admin :: layout}">
  <div layout:fragment="content">
    <!-- contenido de la app -->
  </div>
</html>
```

El sidebar se genera automáticamente de las `NavContribution` de todas las apps activas.

### CSS — libertad total

No se adopta ningún framework CSS como dependencia de plataforma. Cada proyecto puede
usar Tailwind, Bootstrap, CSS propio, o cualquier combinación. La recomendación para
proyectos nuevos es Tailwind CSS (standalone CLI, sin Node requerido).

---

## Estructura de archivos por app

```
apps/app-<name>/src/main/resources/
├── templates/
│   └── <name>/
│       ├── list.html          ← vistas del admin panel
│       ├── detail.html
│       └── fragments/
│           └── table.html     ← fragmentos reutilizables (hx-target)
└── static/
    └── <name>/
        └── <name>.js          ← JS específico de la app (opcional)
```

---

## Consecuencias

### Positivas
- Apps contribuyen vistas sin contrato de frontend complejo — solo templates en classpath
- Sin lock-in de framework frontend: cualquier CSS/JS funciona
- Progressive enhancement: si HTMX no carga, los formularios y links funcionan igual
- Sin build pipeline JavaScript para el admin panel
- Thymeleaf + Spring Boot: tecnología estable, sin riesgo de deprecación
- HTMX (~14KB) + Alpine.js (~15KB): ~20x más liviano que un SPA típico

### Negativas
- Interactividad compleja (editores ricos, dashboards en tiempo real) requiere JS adicional
- El equipo debe conocer Thymeleaf además de Java
- Apps con UX muy reactiva necesitan más Alpine.js o componentes JS específicos

### Mitigaciones
- Para componentes interactivos complejos (editor de texto, charts): incluir librerías
  JS específicas por app en `static/<appname>/` — solo cargan cuando se necesitan
- Para tiempo real: WebSockets vía HTMX SSE extension o Spring WebSocket directamente
- Thymeleaf tiene curva de aprendizaje baja para developers Java

---

## Referencias

- [HTMX](https://htmx.org) — hypermedia para el siglo XXI
- [Alpine.js](https://alpinejs.dev) — reactividad declarativa mínima
- [Thymeleaf Layout Dialect](https://ultraq.github.io/thymeleaf-layout-dialect/)
- [Tailwind CLI standalone](https://tailwindcss.com/blog/standalone-cli) — sin Node

Ver: [Guía de desarrollo de apps](../../guides/app-development.md)
