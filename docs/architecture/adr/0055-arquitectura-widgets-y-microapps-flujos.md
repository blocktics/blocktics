# ADR-0055 — Arquitectura de Widgets Extensibles y Micro-Aplicaciones con Flujos y Objetos Dinámicos

**Estado:** Aceptado
**Fecha:** 2026-12-13

## Contexto

Con el crecimiento del CMS de BlockTics, el catálogo de widgets nativos (`PageWidgetCatalog`) creció de forma monolítica (>1,300 líneas) acumulando bloques editoriales estáticos, definiciones de otros módulos (Objetos Dinámicos, Workflows) y una cadena `if / else if` en `PageWidgetRenderService`.

Además, surgió la necesidad de establecer fronteras claras entre:
1. Qué debe resolverse como **Contenido Web (Estructura + Plantilla)**.
2. Qué amerita existir como **Widget Nativo de plataforma**.
3. Cómo construir **pequeñas aplicaciones de negocio (Micro-Apps)** combinando **Objetos Dinámicos (`module-objects`)** y **Flujos de Trabajo (`app-workflows`)** sin escribir módulos Java a medida para cada caso.

## Decisión

### 1. Matriz de decisión de 4 niveles

| Nivel | Mecanismo | Regla de uso | Ejemplos |
|---|---|---|---|
| **1. Editorial** | **Estructura + Plantilla** (Contenido Web) | Todo bloque informativo, comercial o de presentación gestionado por editores. **Prohibido crear widgets nativos nuevos para contenido editorial.** | Hero, banners, beneficios, planes, FAQs, tarjetas de contacto, testimonios, bloques de footer. |
| **2. Infraestructura de página** | **Widget Nativo** (+ Plantilla de Visualización) | Solo piezas atómicas que resuelven **navegación, consultas dinámicas o montaje**, sin lógica de negocio propia. | `site-nav`, `breadcrumbs-header`, `site-footer`, `content-list`, `object-list`, `object-detail`, `workflow-embed`, `client-extension`. |
| **3. Micro-Aplicación** | **Objetos Dinámicos + Flujos de Trabajo + Vistas** | Cualquier necesidad con **captura de datos, validaciones, estados, reglas condicionales, CRUD o aprobaciones**. | Agendamiento de citas, PQRS/tickets, inscripciones, cotizadores, directorios gestionables, solicitudes internas. |
| **4. App a medida** | **Client Extension / `PlatformApp` (Java)** | Solo cuando se requiere UI cliente rica fuera del alcance declarativo o integraciones backend complejas. | Mapas interactivos, agendas drag-and-drop, pasarelas de pago, integraciones ERP. |

### 2. SPI Extensible de Widgets (`PageWidgetProvider`)

Se define en `blocktics-sdk` el contrato:
- `PageWidgetDefinition`: metadatos, categoría, esquema de configuración tipado (`ConfigField`), variables disponibles y plantilla ADT por defecto.
- `PageWidgetContext`: snapshot inmutable del sitio, página actual, lista de páginas, `pageBasePath`, estado de autenticación y `config` fusionado.
- `PageWidgetProvider`: interfaz que cualquier módulo o app (`app-cms`, `module-objects`, `app-workflows`, plugins externos) puede implementar como bean Spring para aportar uno o más widgets y construir su contexto de renderizado de forma desacoplada.

`PageWidgetCatalog` y `PageWidgetRenderService` pasan a descubrir proveedores dinámicamente vía inyección de `List<PageWidgetProvider>`, aislando los widgets editoriales legacy en `LegacyEditorialWidgetProvider` para retrocompatibilidad sin contaminar el catálogo activo.

### 3. Selectores tipados en `ConfigField`

Además de `text`, `textarea`, `boolean`, `select`, `number` y `object-select`, se incorporan selectores guiados (`workflow-select`, `menu-select`, `page-select`, `structure-select`) para que el Page Builder elimine la escritura manual de slugs.

### 4. Micro-Aplicaciones basadas en Flujos de Trabajo + Objetos Dinámicos

Una Micro-App se compone declarativamente de:
1. **Modelo de Datos (`module-objects`)**: uno o más `ObjectDefinition` publicados con relaciones `1:N` / `N:M`.
2. **Operaciones (`app-workflows`)**: flujos con `objectBinding` (`CREATE`, `UPDATE`, `UPSERT`, `VALIDATE`) con:
   - **Montaje inline HTMX** (`/w/{slug}/embed`), reemplazando el `<iframe>` rígido, heredando el tema del sitio y emitiendo `HX-Trigger: object-updated` al completar.
   - **Precarga por `entryId`**: `startBySlug` acepta un `entryId` (y opcionalmente `objectCode`) para precargar un registro existente desde `ObjectDataAPI` en el contexto inicial del flujo.
   - **Campos relacionales (`object-ref`)**: campos de formulario en pasos de flujo que cargan opciones dinámicamente desde otro Objeto Dinámico publicado.
   - **Política de acceso en flujos**: configuración declarativa (`PUBLIC`, `AUTHENTICATED`, `ROLE:...`) en `WorkflowDefinition.settingsJson`.
3. **Vistas interactivas (`app-cms`)**:
   - `object-list`: soporta búsqueda/recarga en vivo vía HTMX escuchando `object-updated from:body`, botón de creación (`createWorkflowSlug`) y acciones por fila hacia flujos (`rowActionWorkflowSlug` pasando `entryId`) en modal HTMX inline.
   - `object-detail`: soporta acciones sobre el registro actual (`actionWorkflowSlug` pasando `entryId`) y recarga reactiva al completarse el flujo.

## Consecuencias

### Positivas
- `app-cms` deja de depender de la lógica interna de widgets de otros módulos.
- Los equipos pueden construir micro-aplicaciones completas (alta, consulta, edición, transición de estados) sin compilar código Java ni crear nuevos widgets.
- Los flujos incrustados se integran visualmente al sitio y se sincronizan en vivo con los listados y detalles de Objetos Dinámicos vía HTMX.

### Negativas / Trade-offs
- Requiere mantener retrocompatibilidad con layouts de páginas existentes que referencian widgets legacy (`hero-banner`, `feature-grid`, etc.) y `workflow-embed`.
- El contrato `PageWidgetProvider` en `blocktics-sdk` pasa a ser API pública y debe evolucionar de forma compatible hacia atrás.
