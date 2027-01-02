# Reglas de Negocio — app-cms

Reglas específicas de la app de CMS headless (`app-cms`).
Para reglas del platform (AUTH, SESSION, PASS, USER), ver [docs/business/BUSINESS_RULES.md](../../business/BUSINESS_RULES.md).

---

## Ciclo de vida del contenido

**RULE-CONTENT-001 — Workflow de estados**
- Source: `Content.ContentStatus` enum, `ContentService` (en `apps/app-cms/`)
- Rule: El ciclo de estados válido es:
  ```
  DRAFT → REVIEW → APPROVED → PUBLISHED → ARCHIVED
                └→ REJECTED
  ```
- Rule: Transiciones inválidas (ej: `PUBLISHED → DRAFT`) deben lanzar `InvalidStateTransitionException`
- Estado: **stub** — los estados existen en el enum pero `ContentService` NO valida
  las transiciones aún. Cualquier transición es actualmente posible.
- Acción pendiente: Implementar validación en `app-cms/ContentService` (Fase 5 de migración)

**RULE-CONTENT-002 — Cómputo automático de wordCount**
- Source: `Content.updateComputedFields()` (`@PrePersist`, `@PreUpdate`)
- Rule: `wordCount = body.trim().split("\\s+").length`
- Rule: Se recalcula en cada persist y update automáticamente
- Estado: activa

**RULE-CONTENT-003 — Cómputo automático de readingTimeMinutes**
- Source: `Content.updateComputedFields()`
- Rule: `readingTimeMinutes = Math.max(1, wordCount / 200)`
- Rule: Velocidad de lectura asumida: 200 palabras por minuto
- Rule: Mínimo 1 minuto, sin importar cuán corto sea el contenido
- Estado: activa

**RULE-CONTENT-004 — Generación automática de slug**
- Source: `Content.generateSlug()`
- Rule: El slug se genera SOLO cuando el campo `slug` es `null` en persist (no sobreescribe slugs explícitos)
- Rule: Algoritmo: `title → lowercase → remover no-alfanumérico-ni-guion → espacios a guiones → colapsar guiones dobles`
- Estado: activa

**RULE-CONTENT-005 — Campos requeridos al crear**
- Source: `ContentService.create()`
- Rule: `title` y `body` son obligatorios y no pueden ser strings vacíos
- Rule: El `instanceId` se obtiene de `PlatformAPI.currentTenant()` — nunca de parámetros externos
- Rule: Si no hay tenant en el contexto, lanza excepción (no crea contenido sin scope)
- Estado: activa (parcial — la auto-asignación de instancia actual es un workaround a eliminar)

**RULE-CONTENT-006 — Lo que no está publicado solo lo ve quien edita**
- Source: `CmsPageViewController`
- Rule: Una página o un contenido que no esté en `PUBLISHED` responde 404, también como portada del sitio
- Rule: La vista previa exige un permiso en ese sitio: `cms:pages:write` para páginas; `cms:content:write` o `cms:content:publish`
  para contenidos en `DRAFT`. Iniciar sesión no basta, y un rol global solo vale para los sitios de su instancia
- Estado: activa

**RULE-CONTENT-007 — Fechas de visibilidad (temporadas)**
- Source: `VisibilityWindow`, `Content`, `PageLayoutDto.LayoutSectionDto`, `CmsPageViewController`, `CmsContentWidgetProvider`
- Rule: Un contenido o una sección puede tener `visibleFrom` y `visibleUntil`. Los dos días están incluidos, en hora de
  `America/Bogota`. Sin fechas, siempre es visible
- Rule: Las fechas no reemplazan el estado: un contenido se muestra si está `PUBLISHED` **y** dentro de sus fechas
- Rule: Con `visibleYearly` la temporada vuelve cada año desde `visibleFrom`. Exige las dos fechas, dura menos de un año
  y puede cruzar el fin de año
- Rule: Fuera de sus fechas, la página propia del contenido responde 404. Una sección cuyo contenido está todo oculto no se dibuja
- Rule: Quien edita la página recibe lo que está fuera de fecha, visible solo en modo edición, para no perderlo al guardar
- Rule: La lista de contenidos avisa 30 días antes de que vuelva un contenido que se repite: precios y textos no cambian solos
- Estado: activa

---

**RULE-CONTENT-008 — Sitio en varios idiomas**
- Source: `CmsI18nService`, `CmsPageViewController`, `PageWidgetRenderService`
- Rule: El idioma sale de `?lang=`, la cookie `bt_locale`, `Accept-Language` y, por último, el del sitio
- Rule: Lo que no tiene traducción se muestra en el idioma del sitio, campo por campo
- Rule: La categoría filtra los listados y no cambia con el idioma. Su nombre traducido es el campo `categoria` de la traducción
- Rule: Las direcciones de las páginas son las mismas en todos los idiomas
- Estado: activa

---

**RULE-CONTENT-009 — Elegir y editar contenidos en la página**
- Source: `InlineContentService`, `CmsInlineContentController`, `inline-content-editor.js`, `page-view.html`
- Rule: En modo edición, el visor de contenido permite elegir un contenido de la lista, crear uno o editarlo con los campos de
  su estructura. Los campos son los mismos del panel (`fragments/structure-fields.html`)
- Rule: Guardar un contenido se ve de inmediato en todas las páginas donde aparece. Qué contenido muestra cada visor es parte de
  la página y se guarda con ella; una página con un visor vacío no se guarda
- Rule: Los permisos se piden en el sitio de la página: `cms:content:read` para elegir, `cms:content:write` para crear y editar, y
  `cms:content:publish` para publicar. Un contenido global solo lo edita quien tiene el permiso en un rol global
- Rule: Si otra persona guardó el contenido mientras se editaba, no se pisa: el guardado se rechaza (409)
- Rule: Una traducción guarda solo lo que difiere del idioma del sitio. Un campo vacío muestra el texto de ese idioma
- Rule: Un sitio en `es-CO` que ofrece `es` tiene un solo español: editarlo cambia el contenido base, no una traducción
- Rule: Un campo es obligatorio solo si la estructura lo indica con `required: true`
- Estado: activa

---

## Slugs de páginas

**RULE-PAGE-001 — Unicidad de slug por site**
- Source: `Page.java` `@UniqueConstraint(columnNames = {"site_id", "slug"})`
- Rule: El slug de una página es único dentro de su site (no globalmente)
- Estado: activa (enforced por constraint de DB)

**RULE-PAGE-002 — Generación automática de slug**
- Source: `Page.generateSlug()`
- Rule: Mismo algoritmo que RULE-CONTENT-004
- Estado: activa

**RULE-PAGE-003 — Filas dentro de una columna**
- Source: `PageLayoutDto.LayoutSectionDto.rows`, `PageLayoutDto.LayoutRowDto`, `CmsPageViewController`, `page-view.html`
- Rule: Una columna de una sección puede dividirse en filas, y cada fila lleva sus propias columnas. Una fila no contiene más filas
- Rule: `rows` sigue el orden de las columnas. Una columna con filas guarda sus bloques en ellas y deja vacío su lugar en `slots`
- Rule: Sin filas, `rows` no se escribe: el diseño guardado es el mismo de antes
- Rule: Las filas ocupan juntas el alto de la sección. En pantallas chicas todo se apila en orden
- Rule: Quitar una fila o una columna en el editor pasa sus bloques a la vecina; nunca los borra
- Estado: activa

**RULE-PAGE-004 — Diseño inicial de las páginas**
- Source: `CmsTemplateService`, `SiteTemplateSpec`, `V54__Remove_page_templates.sql`
- Rule: No hay plantillas de página: una página nueva empieza vacía y se diseña con secciones
- Rule: Una plantilla de **sitio** crea cada página con una sección vacía según sus `columns` y `contentWidth`
- Rule: Los códigos antiguos (`pageTemplate`: `landing`, `article-sidebar`, `two-columns`, `portal-fluid`) se leen como
  columnas; cualquier otro equivale a una columna
- Estado: activa

**RULE-PAGE-005 — «Desarrollado sobre BlockTics»**
- Source: `CmsPageViewController`, `page-view.html`, `CmsNavigationWidgetProvider` (`site-footer`)
- Rule: Todos los diseños del pie muestran el texto y lo enlazan a `blocktics.brand.url`, en una pestaña nueva y con
  `rel="noopener nofollow"`: los buscadores penalizan los enlaces repetidos en el pie de muchos sitios
- Config: `blocktics.brand.url` (`BLOCKTICS_BRAND_URL`). Vacío = texto sin enlace
- Estado: activa

**RULE-PAGE-006 — Etiqueta `generator`**
- Source: `SiteGenerator`, `page-view.html`, `site-index.html`
- Rule: Las páginas de los sitios declaran `<meta name="generator" content="BlockTics (https://www.blocktics.org)">`, como hacen
  Drupal, WordPress o TYPO3. Permite reconocer los sitios hechos con BlockTics aunque el pie sea propio
- Rule: Nunca incluye la versión: facilitaría buscar sitios con un fallo conocido
- Config: `blocktics.brand.generator` (`BLOCKTICS_BRAND_GENERATOR`). `false` = sin etiqueta
- Estado: activa

---

## Apariencia

**RULE-THEME-001 — Forma de la cabecera y qué hace al bajar**
- Source: `SiteThemeConfig`, `page-view.html`, `sites/customizer.html`
- Rule: `headerLayout` elige la forma. `floating` es una cápsula centrada; el defecto lo da el preset del sitio
- Rule: `headerScroll` (`compact` por defecto, `logo`, `full`) solo se aplica con `floating` y `headerSticky`. El espacio que
  ocupa la cabecera no cambia al bajar, para que la página no salte
- Rule: Con `logo`, el menú vuelve al subir, con el cursor o al llegar con el teclado. En táctil queda el botón de menú
- Rule: Guardar desde Apariencia conserva `primaryDark` y `primarySoft` si el color primario no cambia
- Estado: activa

**RULE-THEME-002 — Icono de la pestaña**
- Source: `SiteIcon`, `SiteThemeConfig`, `page-view.html`, `site-index.html`, `sites/customizer.html`
- Rule: `faviconUrl` declara el icono en las páginas del sitio. Vacío = sin etiqueta, y el navegador pide `/favicon.ico`
- Rule: A los archivos estáticos se les añade `?v=` con una versión calculada de su contenido. Los navegadores guardan el icono
  durante días y solo lo renuevan si cambia la dirección. Un cambio de archivo se nota en 30 segundos como máximo
- Rule: Las direcciones de otro dominio, de Documentos y Multimedia o que ya traen `?` se usan tal cual
- Estado: activa

## Buscadores y redes

**RULE-SEO-001 — Una dirección principal por página**
- Source: `CmsSeoService`, `fragments/seo-head.html`
- Rule: Cada página o contenido público declara su `canonical`: `/` para la portada del sitio principal, `/public/{sitio}` para
  la de otro sitio y `/public/{sitio}/{slug}` para lo demás. Así `/`, `/p/…` y `/public/…` cuentan como la misma página
- Rule: En sitios con varios idiomas, el idioma del sitio usa la dirección limpia y los demás `?lang=`. Todos se declaran con
  `hreflang`, más `x-default`
- Rule: Páginas privadas, borradores y contenidos fuera de sus fechas no llevan estas etiquetas
- Config: `blocktics.public-url` (`BLOCKTICS_PUBLIC_URL`). Vacío = el dominio de la petición. Un valor inválido impide arrancar
- Estado: activa

**RULE-SEO-002 — Vista previa al compartir (Open Graph)**
- Source: `CmsSeoService`, `PageSeo`, `fragments/seo-head.html`
- Rule: Título y descripción son los de buscadores; si faltan, los de la página o el contenido
- Rule: La imagen es `seo_data.image` en páginas y la imagen destacada en contenidos; si falta, el logo. Los SVG no se usan
  porque las redes no los muestran
- Rule: El initializer la toma de `seo` en `pages.json`, por página y por idioma. Al volver a aplicarlo, lo declarado
  reemplaza a lo guardado y lo demás se conserva
- Estado: activa

**RULE-SEO-003 — Mapa del sitio**
- Source: `CmsSeoService.sitemap`, `CmsSeoController` (`/sitemap.xml`)
- Rule: Lista lo que ve un visitante sin sesión: páginas públicas publicadas y contenidos publicados dentro de sus fechas
- Rule: De los contenidos solo aparecen los de estructura `contenido-basico` (la predeterminada). Los de otra estructura se
  tratan como bloques (portada, tarjeta, banner) y no aparecen, aunque tengan dirección propia
- Rule: Incluye el sitio principal y los demás de su instancia. Los de otras instancias no: son de otro cliente
- Rule: Máximo 50 000 direcciones
- Estado: activa

**RULE-SEO-004 — `robots.txt`**
- Source: `CmsSeoController` (`/robots.txt`)
- Rule: Pide no rastrear el panel, la API, el acceso, `/setup` ni las páginas privadas, y anuncia el mapa del sitio. No es una
  medida de seguridad: el acceso lo controlan los permisos
- Estado: activa

---

## Stubs pendientes

| RULE-ID | Comportamiento actual | Acción en Fase 5 |
|---------|----------------------|-----------------|
| RULE-CONTENT-001 | No valida transiciones | Implementar `ContentStateMachine` |
| RULE-CONTENT-005 | Auto-asigna primera instancia | Requerir `PlatformAPI.currentTenant()` |
| — | `PageService` retorna mock data | Implementar contra `PageRepository` |
