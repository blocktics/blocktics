# Site Initializer declarativo (CMS + micro-apps)

`CmsDeclarativeSiteInitializerHandler` (`apps/app-cms/.../initializer/`) aprovisiona un sitio completo a
partir de archivos JSON. Los busca primero en el directorio externo del initializer (`ctx.initializerDir()`,
p. ej. `/app/initializer` montado en Docker) y, si no están ahí, en el classpath bajo
`initializers/<blueprintId>/`. Solo `site.json` es obligatorio.

## Uno o varios sitios por workspace

El directorio del initializer (`BLOCKTICS_INITIALIZER_DIR`) admite dos formatos:

- **Un sitio**: `site.json` y los demás archivos en la raíz (formato original; no cambia nada).
- **Multi-sitio**: sin `site.json` en la raíz y una subcarpeta por sitio, cada una con sus propios
  archivos. El `manifest.json` raíz describe la instancia y fija el orden con `sites`:

```text
initializer/
  manifest.json                 { ..., "sites": ["portal", "marca-a", "marca-b"] }
  portal/        site.json  objects.json  workflows.json  structures.json  display-templates.json  contents.json  pages.json
  marca-a/       site.json  contents.json  pages.json
  marca-b/       site.json  contents.json  pages.json
```

Los sitios se aplican en el orden de `sites`; las subcarpetas con `site.json` que no estén en la lista
van después, en orden alfabético. Un nombre de `sites` sin carpeta o sin `site.json` es un error.

- Los handlers con `perSite() == true` (el CMS declarativo) se ejecutan una vez por carpeta, con
  `ctx.initializerDir()` en esa carpeta y `ctx.siteKey()` con su nombre. Cada ejecución se registra en
  `site_initializer_executions` como `cms:declarative-site@<carpeta>`, así que agregar un sitio nuevo
  al workspace y reiniciar solo aplica ese sitio. Los demás handlers corren una vez con la raíz.
- Lo compartido (objetos, flujos, estructuras, plantillas, ADT) se declara una sola vez, normalmente en
  el primer sitio. Los demás lo usan por código: `displayTemplateCode`, `structureCode` y `templateCode`
  que no están en los archivos del sitio se buscan en la instancia.
- *Admin → Sitios* muestra un botón *Aplicar Initializer* por cada sitio del workspace.

Al pasar un workspace de un sitio a multi-sitio, la ejecución antigua (`cms:declarative-site`) no cuenta
para los nuevos ids: en el siguiente arranque cada sitio se aplica una vez. No duplica contenidos,
páginas, objetos ni registros, pero sí vuelve a escribir el `theme`, `isDefault` y `homePageSlug` de cada
`site.json` (paso 1): si el tema se cambió desde el panel, llévalo antes al `site.json`.

## Archivos y orden de ejecución

| # | Archivo | Qué crea | Si ya existe |
|---|---|---|---|
| 1 | `site.json` | El sitio (`code`, `name`, `domain`, `theme`, `isDefault`, `homePageSlug`) | Actualiza tema, `isDefault` y `homePageSlug` |
| 2 | `display-templates.json` | Plantillas de visualización (ADT) por widget | No lo toca |
| 3 | `structures.json` / `content-templates.json` | Estructuras y plantillas de contenido | No lo toca |
| 4 | **`objects.json`** | Objetos Dinámicos publicados (con tabla) y sus relaciones | Solo agrega campos que falten; publica si seguía en borrador |
| 5 | **`workflows.json`** | Flujos de Trabajo | No lo toca |
| 6 | **`object-entries.json`** | Registros iniciales de objetos | No inserta duplicados; nunca actualiza |
| 7 | `contents.json` | Contenidos web publicados | Lo reemplaza solo con `refreshExisting` |
| 8 | `pages.json` | Páginas con secciones, widgets y contenidos | La reemplaza solo con `refreshExisting` |

Los pasos 4 a 6 siguen la regla **"solo crea lo que falta"**, incluso cuando el initializer se vuelve a
aplicar desde *Admin → Sitios* (que usa `refreshExisting`). Objetos, flujos y registros se editan después
desde el panel, y el initializer nunca pisa esos cambios.

Los contenidos de `contents.json` y las secciones de `pages.json` aceptan fechas de visibilidad
(RULE-CONTENT-007): `"visibleFrom": "2027-12-01"`, `"visibleUntil": "2028-01-06"` y `"visibleYearly": true`
para repetirlas cada año. Una fecha inválida detiene la carga del sitio.

Una columna de una sección puede dividirse en filas con `rows` (RULE-PAGE-003), que sigue el orden de las columnas.
Este ejemplo deja la primera columna entera y divide la segunda en una fila completa y otra de dos columnas:

```json
{
  "id": "destacados",
  "columns": "50-50",
  "slots": [ [ { "type": "content", "contentSlug": "portada" } ], [] ],
  "rows": [
    [],
    [
      { "columns": "100",   "slots": [ [ { "type": "content", "contentSlug": "noticia" } ] ] },
      { "columns": "50-50", "slots": [ [ { "type": "content", "contentSlug": "agenda" } ], [ { "type": "content", "contentSlug": "contacto" } ] ] }
    ]
  ]
}
```

Objetos y flujos se crean antes que las páginas, así que `pages.json` puede usar `object-list`,
`object-detail` y `workflow-embed` apuntando a ellos.

Si `objects.json` o `workflows.json` existen pero el módulo correspondiente no está disponible (beans
`ObjectProvisioningAPI` / `WorkflowProvisioningAPI`), el paso se omite con un aviso en el log.

Un error de validación (campo con tipo no soportado, slug inválido, JSON mal formado) detiene el
initializer completo y se revierte la transacción.

---

## Buscadores y redes

Cada página de `pages.json` acepta `seo`, y también cada idioma en `translations` (RULE-SEO-002). Todos los campos son
opcionales. La imagen, ideal de 1200 × 630 en JPG o PNG, admite `media:`. Un idioma sin imagen usa la de la página:

```json
"seo": { "title": "…", "description": "…", "keywords": "…", "image": "media:compartir-es.jpg" },
"translations": { "en": { "title": "Home", "seo": { "image": "media:compartir-en.jpg" } } }
```

Con `refreshExisting`, los campos declarados reemplazan a los guardados y los demás se conservan.

---

## Varios idiomas

El selector aparece en la cabecera si el sitio tiene más de un idioma y el tema lleva `showLocaleSwitcher` (RULE-CONTENT-008).
Los textos fijos (pie, «Leer más»…) existen en `es`, `en`, `pt`, `fr`, `zh` y `ja`; en otro idioma salen en español.

```json
// site.json
"locale": "es-CO",
"supportedLocales": ["es-CO", "en"],
"theme": { "showLocaleSwitcher": true, "headerCtaLabel": "Contacto" },
"themeTranslations": { "en": { "headerCtaLabel": "Contact", "siteDescription": "Our clinic" } }

// pages.json: título, descripción y seo. Las secciones se comparten
"translations": { "en": { "title": "Home", "description": "Welcome" } }

// pages.json: textos de un widget, dentro de su config
"config": { "homeLabel": "Inicio", "i18n": { "en": { "homeLabel": "Home" } } }

// contents.json: solo hacen falta los campos que cambian. En data, las listas van completas
"translations": { "en": { "title": "…", "excerpt": "…", "body": "…", "data": { "categoria": "Guides" } } }
```

---

## `objects.json`

Lista de objetos. Los campos usan el mismo formato que el editor de *Objetos Dinámicos*.

```json
[
  {
    "code": "producto",
    "name": "Producto",
    "pluralName": "Productos",
    "description": "Catálogo de productos",
    "fields": [
      { "name": "nombre",   "label": "Nombre",   "type": "text", "required": true },
      { "name": "sku",      "label": "SKU",      "type": "text" },
      { "name": "marca",    "label": "Marca",    "type": "select", "options": ["kiosco", "jardin"] },
      { "name": "imagen",   "label": "Foto",     "type": "image" },
      { "name": "galeria",  "label": "Galería",  "type": "repeatable",
        "fields": [ { "name": "url", "label": "URL", "type": "image" } ] },
      { "name": "variantes", "label": "Variantes", "type": "repeatable",
        "fields": [ { "name": "nombre", "label": "Nombre" }, { "name": "precio", "label": "Precio", "type": "number" } ] },
      { "name": "precio_desde", "label": "Precio desde", "type": "number" },
      { "name": "orden",    "label": "Orden",    "type": "number" },
      { "name": "activo",   "label": "Activo",   "type": "boolean" }
    ]
  },
  {
    "code": "pedido",
    "name": "Pedido",
    "fields": [ { "name": "numero", "label": "Número", "type": "text" } ],
    "relationships": [
      { "name": "productos", "label": "Productos", "target": "producto", "type": "MANY_TO_MANY" }
    ]
  }
]
```

| Clave | Notas |
|---|---|
| `code` | Identificador estable (se normaliza a `minusculas_con_guion_bajo`). Si falta, se deriva de `name`. |
| `name`, `pluralName`, `description` | `pluralName` por defecto: `name + "s"`. |
| `fields[]` | `name`, `label`, `type`, `required`, `options` (para `select`), `placeholder`, `helpText`. Tipos: `text`, `email`, `phone`, `textarea`, `richtext`, `number`, `date`, `boolean`, `select`, `image`, `file`, `repeatable`. |
| `fields[].fields` | Solo en `repeatable`: subcampos del elemento (no pueden ser `repeatable`). Se guardan en JSONB. |
| `relationships[]` | `target` (código del objeto destino), `name`, `label`, `type`: `ONE_TO_MANY` (defecto) o `MANY_TO_MANY`. Se crean después de todos los objetos, así que el destino puede declararse más abajo. |

Cada objeto se crea en el sitio del initializer y **se publica** (se crea su tabla física).

## `workflows.json`

Lista de flujos con el mismo formato que guarda el Workflow Studio. `settingsJson`, `schemaData` y
`transitions` aceptan un objeto JSON (recomendado) o un texto con JSON.

```json
[
  {
    "slug": "hacer-pedido",
    "name": "Hacer pedido",
    "description": "Pedido público desde el carrito",
    "category": "MICRO_APP",
    "status": "PUBLISHED",
    "settingsJson": { "accessPolicy": "PUBLIC", "objectCode": "pedido" },
    "steps": [
      {
        "stepKey": "datos",
        "title": "Tus datos y entrega",
        "stepType": "SCREEN_FORM",
        "schemaData": {
          "buttonLabel": "Continuar",
          "fields": [
            { "name": "cliente_nombre", "label": "Nombre", "type": "text", "required": true },
            { "name": "fecha_entrega", "label": "Fecha de entrega", "type": "date", "required": true }
          ]
        },
        "transitions": { "onSuccess": "registrar" }
      },
      {
        "stepKey": "registrar",
        "stepType": "ACTION_LOGIC",
        "schemaData": {
          "setValues": { "estado": "recibido", "canal": "web" },
          "objectBinding": { "objectCode": "pedido", "operation": "CREATE" }
        },
        "transitions": { "onSuccess": "gracias" }
      },
      {
        "stepKey": "gracias",
        "title": "¡Pedido recibido!",
        "stepType": "SCREEN_MESSAGE",
        "schemaData": { "message": "Te contactaremos para confirmar." },
        "transitions": { "onSuccess": "TERMINAL" }
      }
    ]
  }
]
```

| Clave | Notas |
|---|---|
| `slug` | Obligatorio. Minúsculas, números, `-` y `_`. Si ya existe un flujo con ese slug en la instancia, no se toca. |
| `code` | Por defecto, el slug con `_`. |
| `category` | Por defecto `MICRO_APP`. |
| `status` | `PUBLISHED` (defecto) o `DRAFT`. |
| `settingsJson` (alias `settings`) | Objeto JSON: `accessPolicy` (`PUBLIC`, `AUTHENTICATED`, `ROLE:...`), `objectCode`, `completionTitle`, `completionMessage`, etc. |
| `steps[]` | Al menos uno. `stepKey` único (por defecto `paso_N`), `title`, `stepType` (`SCREEN_FORM` por defecto, `SCREEN_DOCUMENT_UPLOAD`, `SCREEN_MESSAGE`, `ACTION_LOGIC`, `GATE_APPROVAL`), `orderIndex` (por defecto, la posición), `schemaData` (alias `schema`), `transitions` (alias `transitionsJson`). |

### Campos de formulario y pantalla final

En `schemaData.fields[]` de un paso `SCREEN_FORM`:

- `"type": "hidden"`: no se muestra; envía el valor del contexto del flujo o, si no hay, `value` /
  `defaultValue` del schema. Lo puede cambiar el navegador: no lo uses para datos de confianza.
- Campos `date` con `"min"` / `"max"`: fecha ISO (`2026-12-24`), `today`, `today+N` o `today-N`
  (días, con la fecha del servidor). Se pintan como atributos HTML y se validan en el servidor.
- Campos `number` con `"min"` / `"max"`: solo atributo HTML.

En `settingsJson`:

- `completionTitle` y `completionMessage`: textos de la pantalla final. Admiten `{{campo}}` con
  valores del flujo (sin HTML). Sin ellos se muestra «¡Listo!» y un mensaje neutro.
- `prefillFields`: lista blanca opcional de campos que pueden precargarse desde parámetros de URL al
  iniciar el flujo (p. ej. `["marca", "producto"]`). También se puede habilitar por campo en el paso
  inicial con `"prefillFromUrl": true`. Nunca sobreescribe valores ya precargados por `entryId`. En el
  widget `workflow-embed`, indica en `prefillParams` (separados por coma) qué parámetros de la página
  reenviar al flujo.
- El estado técnico (`COMPLETED`, `APPROVED`, …) solo se muestra a usuarios autenticados.

### Flujos `PUBLIC` para visitantes sin sesión

`workflow-embed` y las acciones de `object-list` / `object-detail` registran en la sesión HTTP del
visitante la instancia del sitio que el servidor está mostrando y agregan `?instance=` a la URL de
`/w/{slug}[/embed]`. Para un visitante sin sesión, `/w/**` solo usa instancias registradas así (el
parámetro elige entre ellas, no da acceso a otras) y solo inicia flujos `PUBLIC`; `AUTHENTICATED` y
`ROLE:...` siguen pidiendo sesión. Cada paso se envía en la instancia guardada en el flujo iniciado, y
solo desde la misma sesión HTTP que lo inició. Un anónimo no puede precargar registros con `entryId`.

Abrir `/w/{slug}` directamente, sin pasar por una página del sitio, muestra «Abre este formulario
desde la página del sitio donde está publicado».

## `object-entries.json`

Registros iniciales, en línea o desde otro archivo del initializer.

```json
[
  {
    "objectCode": "producto",
    "keyField": "sku",
    "file": "data/productos.json"
  },
  {
    "objectCode": "producto",
    "keyField": "sku",
    "demoOnly": true,
    "entries": [
      { "sku": "DEMO-1", "nombre": "Producto demo", "activo": true,
        "variantes": [ { "nombre": "Pequeña", "precio": 45000 } ] }
    ]
  }
]
```

| Clave | Notas |
|---|---|
| `objectCode` | Objeto publicado (creado en `objects.json` o antes). |
| `keyField` | Recomendado. Se inserta solo el registro cuyo valor en ese campo no exista todavía (y se ignoran duplicados dentro del mismo archivo). Todo registro debe traer ese valor. |
| sin `keyField` | Se insertan todos **solo si el objeto no tiene ningún registro**. |
| `entries[]` | Registros en línea: `{ campo: valor }`. Los `repeatable` van como lista JSON. |
| `file` | Ruta **relativa** dentro del initializer a un JSON con la lista de registros. No se admiten rutas absolutas ni `..`. Se puede combinar con `entries`. |
| `demoOnly` | Solo se carga si el setup pidió datos de demostración (`loadDemoData`). |

Los registros nunca se actualizan desde el initializer; los cambios de precios o fotos se hacen en el panel.

---

## Mostrar los objetos en páginas

### Campos repetibles en plantillas

En `object-list` (`entries[]`) y `object-detail` (`entry`), los campos `repeatable` llegan como **lista de
mapas**, así que una plantilla de visualización puede recorrerlos:

```handlebars
{{#each entries}}
  <h3>{{nombre}}</h3>
  {{#if galeria}}{{#each galeria}}<img src="{{url}}" alt="">{{/each}}{{/if}}
  <ul>{{#each variantes}}<li>{{nombre}}: {{precio}}</li>{{/each}}</ul>
{{/each}}
```

Si el JSON guardado es una lista de valores simples (`["a.jpg", "b.jpg"]`), cada elemento se expone como
`{{value}}`. En `cells[]` (tabla y tarjetas por defecto), el valor de un repetible es un resumen legible
(`Pequeña · 45000, Grande · 80000`), con la lista completa en `cells[].items`.

### Filtros, orden y paginación en `object-list`

```json
{
  "type": "widget",
  "widgetCode": "object-list",
  "displayTemplateCode": "producto-tarjetas",
  "config": {
    "objectCode": "producto",
    "filters": [
      { "field": "marca", "value": "kiosco" },
      { "field": "activo", "value": "true" },
      { "field": "categoria", "param": "categoria" }
    ],
    "sortField": "orden",
    "sortDirection": "asc",
    "limit": 24,
    "paginate": true,
    "detailPageUrl": "/public/kiosco/producto"
  }
}
```

| Clave | Notas |
|---|---|
| `filterField` / `filterValue` | Filtro fijo heredado. Sigue funcionando y se combina con los demás. |
| `filters[]` | Filtros de igualdad (todos deben cumplirse). `value`: valor fijo. `param`: nombre del parámetro de URL del que se toma el valor (si la URL lo trae, gana sobre `value`). En el Constructor de Páginas se escribe como JSON. |
| `urlFilterFields` | Atajo: `"categoria,marca"` equivale a `{ "field": x, "param": x }` para cada campo. |
| `sortField` / `sortDirection` | Campo del objeto, `created_at` o `updated_at`; `asc` o `desc` (defecto). Sin `sortField`: más recientes primero. |
| `limit` | Registros por página, de 1 a 100 (antes, máximo 50). |
| `paginate` / `pageParam` | Con `paginate: true` se lee la página de `?page=` (o del parámetro indicado en `pageParam`). |
| `detailLookupField` / `detailLookupParam` | Si se configura (p. ej. `"slug"`), `_detailUrl` enlaza con `?slug=<valor>` en lugar de `?entryId=<uuid>` (con fallback a `entryId` si el campo está vacío). |

### Detalle amigable por campo (`object-detail`) y formato en plantillas ADT

- **`lookupField` / `lookupParam` en `object-detail`**: permite resolver un registro por cualquier campo
  declarado no repetible (p. ej. `"lookupField": "slug"` lee `?slug=...` de la URL) manteniendo
  compatibilidad con `?entryId=<uuid>` y pasando el UUID resuelto a `actionWorkflowSlug`.
- **Helpers numéricos y de moneda en ADT**: `{{formatNumber precio}}`, `{{formatNumber peso 2}}`,
  `{{formatCurrency precio}}` (`$45.000`) y `{{formatCurrency precio "USD" 2}}` (`USD 45.000,00`), usando
  el `locale` del sitio (por defecto `es-CO`). Si el valor no es numérico, se muestra tal cual escapado.

**Lista blanca.** Desde la URL solo se aplican los parámetros que la configuración declara (`param` o
`urlFilterFields`); cualquier otro parámetro se ignora. Los campos de filtro y orden deben existir en el
objeto y no pueden ser `repeatable`; si no cumplen, se ignoran. En la base de datos, los nombres se
validan contra la definición del objeto y los valores siempre van como parámetros SQL. Para texto y
`select`, la comparación no distingue mayúsculas.

Variables nuevas para plantillas: `entryCount` (total de coincidencias, no solo la página),
`pageEntryCount`, `filterValues.<campo>` (filtros activos, útil para resaltar la categoría elegida),
`fields[].options` (opciones de un `select`, para pintar chips de filtro), `hasPagination` y `pagination`
(`page`, `totalPages`, `total`, `hasPrev`, `hasNext`, `prevUrl`, `nextUrl`, `pages[]` con `number`, `url` e
`isCurrent`; `pages` viene vacío si hay más de 20 páginas). Las URLs de paginación conservan los demás
parámetros de la URL actual.

### Visitantes anónimos

`object-list` y `object-detail` consultan con la instancia del sitio que se está mostrando
(`ObjectDataAPI.queryEntries(instanceId, …)`, `findPublishedObject(instanceId, …)` y
`getEntry(instanceId, …)`). Así funcionan en páginas públicas sin sesión iniciada.

## Contratos de plataforma (SDK)

| Contrato | Implementación | Uso |
|---|---|---|
| `ObjectProvisioningAPI` | `module-objects` · `ObjectProvisioningService` | `ensureObject`, `ensureRelationship`, `seedEntries` con instancia explícita |
| `WorkflowProvisioningAPI` | `app-workflows` · `WorkflowProvisioningService` | `ensureWorkflow` con instancia explícita |
| `ObjectDataAPI.queryEntries` | `module-objects` · `ObjectEntryService` (SQL) | Búsqueda, filtros, orden y paginación. La implementación `default` del SDK lo resuelve en memoria para otras implementaciones. |
