# ADR-0056 — Organización del panel "Gestión del Sitio": Apariencia única y herramientas técnicas agrupadas

**Estado:** Aceptado
**Fecha:** 2026-12-14

## Contexto

El panel de administración del CMS creció por acumulación y resultaba poco intuitivo para quien edita un sitio sin conocimientos técnicos:

- **El tema estaba escondido y repartido.** No aparecía en "Gestión del Sitio": se llegaba por Panel de Control → Sitios → botón "Diseño". Los colores se editaban en tres lugares: el formulario del sitio (3 colores), el Personalizador (todo) y el modal de creación desde blueprint.
- **Las plantillas estaban dispersas.** Las de contenido eran una pestaña de Contenido, las de visualización una entrada del menú, las de página una pestaña de Páginas y las de sitio una pestaña de Sitios. Las Estructuras no tenían entrada propia.
- **Las herramientas técnicas tenían el mismo peso que las editoriales.** "Componentes" y "Plantillas de visualización" estaban al nivel de Páginas y Contenido.
- **El SEO de página era un JSON crudo** (`pages.seo_data`) y, además, la página pública no lo usaba.
- **La entrada activa del menú se calculaba por prefijo de texto,** así que `/admin/cms/content-templates` marcaba "Contenido" como activo.

## Decisión

### 1. Menú "Gestión del Sitio"

Entradas principales, para editores:

| Orden | Entrada | Ruta |
|---|---|---|
| 10 | Páginas | `/admin/cms/pages` |
| 20 | Contenido | `/admin/cms/content` |
| 22 | Menús | `/admin/cms/menus` |
| 24 | **Apariencia** (nueva) | `/admin/cms/appearance` |
| 30 | Flujos de Trabajo | `/admin/workflows` |

Grupo plegable **"Modelos y plantillas"** (`NavContribution.GROUP_MODELS`), con el permiso `cms:templates:read` (`cms:components:read` para Componentes). Se abre solo cuando una de sus entradas está activa:

- Estructuras
- Plantillas de contenido
- Plantillas de visualización
- Plantillas de página
- Componentes

Las pestañas existentes dentro de Contenido y Páginas se mantienen como atajos.

### 2. `NavContribution.group`

- El record del SDK gana el componente opcional `group` (`null` = entrada principal) y el método `inGroup(String)`. Los constructores anteriores siguen existiendo, así que las apps actuales no cambian.
- `NavContributionAdvice` expone `siteNavGroups` (lista de `NavGroup`).
- `NavContribution.isActiveFor(uri)` compara por segmento de ruta en lugar de por prefijo de texto.

### 3. Apariencia: un solo editor del tema

- `/admin/cms/appearance` abre el editor de `sites.config.theme` del **sitio activo** del selector del shell. Si hay varios sitios, incluye un selector propio.
- Secciones, en este orden: Marca y logo, Colores, Tipografía, Fondo, Encabezado (incluye el botón destacado), Espaciado y tarjetas, Pie de página y **Avanzado (CSS)**. El bloque Avanzado va plegado y advierte del riesgo.
- `GET /admin/cms/sites/{id}/customizer` redirige a Apariencia. `POST /admin/cms/sites/{id}/customizer` sigue siendo el endpoint de guardado.
- El formulario de sitio **ya no edita colores**:
  - al crear, solo se elige un estilo inicial (preset);
  - al editar, muestra un enlace a Apariencia;
  - `update` no toca `config.theme`.
- El modal de blueprint conserva su sobrescritura de paleta, porque es un paso de aprovisionamiento.

### 4. SEO como formulario

- El formulario de página muestra "Título en buscadores", "Descripción en buscadores" y "Palabras clave".
- `seo_data` sigue siendo JSON: el formulario lo arma al enviar y conserva las claves que no conoce.
- `PageSeo.parse` lo lee con tolerancia a errores, y `page-view.html` lo usa en `<title>`, `meta description` y `meta keywords`. Si un campo está vacío, se usan el título y la descripción de la página.

### 5. Fase 2 (2026-12-14): colores del tema en secciones y plantillas

- **Colores con nombre en las secciones.** El fondo de una sección (`color`, `gradientFrom/Via/To`, `overlayColor`) acepta, además de hex de 6 dígitos, uno de estos nombres:

  | Nombre | Se pinta con |
  |---|---|
  | `white` | `#ffffff` |
  | `surface` | `var(--bt-surface)` |
  | `primary-soft` | `var(--bt-primary-soft)` |
  | `primary` | `var(--bt-primary)` |
  | `primary-dark` | `var(--bt-primary-dark)` |
  | `accent` | `var(--bt-accent)` |
  | `text` | `var(--bt-text)` |
  | `deep` | `var(--bt-deep)` |

  - Se guarda el nombre y se pinta con la variable CSS del sitio (`SectionBackgroundDto.THEME_COLOR_VARS`), así la sección sigue a la Apariencia.
  - Cualquier otro valor se descarta, como antes.
- **`--bt-deep`** es un tono nuevo, derivado del color de texto (`color-mix(in srgb, var(--bt-text) 82%, #000)`), para héroes y bandas oscuras.
- **Editor en la página (`?edit=true`).** `static/cms/bt-theme-color.js` agrega muestras de la paleta del sitio sobre cada selector de color, y el selector nativo queda como "Otro color". Las recetas de fondo (Blanco, Fondo, Suave, Profundo, Marca, Aurora) usan nombres del tema; se quitaron "Noche" y "Esmeralda", que eran colores fijos. En el constructor, la banda degradada por defecto también usa la paleta.
- **Plantillas integradas sin colores fijos.**
  - `BuiltInContentCatalog` usa clases del tema definidas en `page-view.html`: `bt-band`, `bt-band-overlay`, `bt-band-glow`, `bt-band-soft`, `bt-band-cta`, `bt-plan-featured` y `bt-heading`, en lugar de `via-indigo-950`, `bg-slate-950`, `text-slate-900` y similares.
  - `.text-slate-900` sigue al color de texto del tema. En el tema por defecto es el mismo color.
- **Actualizar plantillas integradas.** Plantillas de contenido tiene el botón "Actualizar plantillas integradas" (`POST /admin/cms/content-templates/refresh-built-in`). Reescribe solo las plantillas por defecto con código integrado, y así una base existente recibe la versión nueva.

Consecuencia: los sitios ya no necesitan `customCss` para teñir héroes, bandas y planes con su marca. Con el tema por defecto (índigo), el héroe integrado pasa de pizarra/índigo muy oscuro a profundo → índigo oscuro → índigo. Las bases existentes solo cambian al pulsar el botón.

### 6. Fase 3 (2026-12-14): árbol de páginas, medios y un solo editor

- **Árbol de páginas.** Páginas muestra el árbol anidado del sitio. Cada fila tiene un asa (⠿) para arrastrarla: se cambia el orden entre hermanas o se suelta dentro de otra página para volverla subpágina.
  - Se guarda al soltar con `POST /admin/cms/pages/reorder` (`{siteId, items:[{id, parentId, orderIndex}]}`), para ADMIN, SUPER_ADMIN y EDITOR.
  - `PageService.reorderTree` valida que todas las páginas sean del sitio, que no se mezclen públicas y privadas y que no queden ciclos; si algo falla no cambia nada.
- **Biblioteca de medios** (primera implementación de ADR-0035, en disco).
  - Tabla `cms_media` (migración V37). Los archivos van en `blocktics.media.dir` (`BLOCKTICS_MEDIA_DIR`, en Docker `/app/media`, declarado como volumen) bajo `{instancia}/{año}/{mes}/{uuid}.{ext}` y se publican en `/cms/media/**`, ya público como el resto de `/cms/**`.
  - Solo JPG, PNG, GIF y WebP, validados por la firma del archivo; hasta 10 MB. SVG queda fuera porque puede llevar scripts.
  - Pantalla "Medios" (junto a Contenido): subir arrastrando, texto alternativo, copiar dirección y eliminar. Antes de eliminar avisa en cuántos contenidos, páginas o sitios aparece la dirección.
  - Un medio pertenece al sitio activo; con la casilla "compartidas" (o en ámbito Global) queda sin sitio y lo ven todos.
- **Selector de imágenes.** `static/cms/bt-media-picker.js` agrega "Elegir imagen…" a todo input con `data-bt-media`: el logo en Apariencia, la imagen de fondo de sección en el editor y los campos de imagen de los contenidos (también dentro de repetibles). Se puede elegir o subir ahí mismo; el input sigue aceptando una dirección escrita. Los campos de imagen de contenido pasan de `type="url"` a texto para admitir direcciones relativas.
- **Un solo editor de disposición.** Se retiró el constructor separado (`pages/builder.html`). `GET /admin/cms/pages/{id}/builder` redirige al editor sobre la página (`?edit=true`), que ahora tiene también los selectores de objeto dinámico, flujo, menú y página en la configuración de componentes.

Consecuencias de la fase 3:
- Una instalación en Docker debe montar un volumen en `/app/media`; sin él, las imágenes subidas se pierden al recrear el contenedor.
- Las imágenes viven en disco del servidor: con varias réplicas hará falta almacenamiento compartido u objeto (lo que ADR-0035 plantea con MinIO).

### 7. Área privada como aplicación de trabajo (2026-12-15)

Las páginas privadas usaban el mismo diseño que la tienda pública: cabecera grande, botón de compra, menú y pie públicos. Para quien gestiona pedidos y tableros eso estorba.

- **Opción del tema por sitio:** `theme.privateLayout` acepta `site` (valor por defecto, como hasta ahora) o `app`. Se cambia en el Personalizador, sección «Área privada».
- **Con `app`, las páginas privadas para usuarios con sesión** dejan la cabecera y el pie públicos y usan:
  - un menú lateral con las páginas privadas a las que el usuario tiene acceso (ADR-0057 §7), con iconos según la página;
  - una lista «Sitios» para pasar al área privada de otro sitio de la instancia, solo si el usuario ve páginas privadas en más de uno. Lleva a la página del mismo nombre si existe; si no, a la primera;
  - el nombre del usuario y sus roles en ese sitio, por el perfil nuevo de `EffectiveAccessQuery`;
  - «Ver el sitio público» y «Cerrar sesión»;
  - en el celular, el menú es un cajón.
  - Mantiene los colores, el logo y la tipografía del sitio. Las secciones no pintan su fondo, para que las tarjetas de los widgets se lean sobre un fondo neutro.
- **Login con la marca:** si el sitio del host o, si no hay, el sitio principal usa `app`, la pantalla de inicio de sesión muestra su nombre, logo y colores y un enlace para volver al sitio. Va por el SPI `LoginBrandingProvider` que implementa app-cms. Sin un sitio así, el login sigue siendo el de BlockTics. *Cambiado el 2027-01-01: la marca ya no depende de `app`, la presta cualquier sitio (RULE-AUTH-011).*

### 8. Tableros: gráficos y datos nuevos (2026-12-16)

- **Rangos nuevos:** «Últimos 90 días» y «Mes anterior».
- **Comparación:** una cifra puede compararse con el periodo anterior (`"compare": true`): el mes o el año calendario anterior, o los mismos días justo antes. Se muestra como ▲/▼, el porcentaje y la cifra anterior, sin verde ni rojo, porque subir no siempre es bueno (pedidos sin confirmar). Sin base anterior dice «Nuevo».
- **Línea por fecha** (`line`): la tendencia con la escala desde cero; cada punto muestra su valor al pasar el cursor.
- **Proporciones** (`split`): cómo se reparte un total, en una barra segmentada con una lista de nombre, cifra y porcentaje. Muestra hasta 5 partes y junta el resto en «Otros». Se eligió en lugar de una dona, porque las partes en una barra se comparan con más exactitud. Usa una paleta categórica validada, en orden fijo; la lista con cifras cubre el contraste bajo de algunos colores.
- **Color de la marca:** las barras, columnas, líneas y embudos usan `--bt-primary` del sitio. En el panel, sin tema, siguen en índigo.
- **Campos de listas:** los objetos publican los campos de sus listas repetibles como `lista.campo` (`items.nombre`, `items.cantidad`). Agrupar o sumar por ellos cuenta por elemento de la lista: por ejemplo, «productos más pedidos». El filtro `lista.campo = @sitio` deja solo los elementos del sitio del tablero (su campo guarda el código del sitio) y, en ese caso, no filtra el registro por su sitio: un pedido del portal con productos de varias marcas cuenta para cada marca.

## Consecuencias

- **Positivas:**
  - El editor encuentra el diseño de su sitio en "Gestión del Sitio" y lo edita en un solo lugar, con vista previa.
  - Las herramientas técnicas dejan de competir visualmente con las editoriales.
  - El SEO de página empieza a tener efecto.
- **Negativas:**
  - Quien usaba el formulario de sitio para cambiar colores debe ir a Apariencia.
  - Los editores sin `cms:templates:read` dejan de ver "Plantillas de visualización", que antes pedía `cms:pages:read`.
- **Pendiente:**
  - encabezado y pie bajo "Navegación";
  - medios en almacenamiento de objetos (ADR-0035) cuando haya más de una réplica;
  - recortes y tamaños de imagen.

## Relación con otros ADR

- **ADR-0020:** el tema se configura hoy solo por sitio (`sites.config.theme`). Los niveles instancia, organización y página que proponía ese ADR no están implementados.
- **ADR-0035:** la fase 3 implementa la parte de imágenes con almacenamiento en disco; el resto (documentos, MinIO, versiones) sigue pendiente.
- **ADR-0055:** sin cambios. La reorganización es de navegación y edición, no de modelo de contenido.
