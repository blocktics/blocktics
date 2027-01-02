# Workspace de Proyecto y Extensiones — BlockTics

## Visión General

Un **workspace de proyecto BlockTics** es un repositorio independiente que corre sobre la imagen oficial **`blocktics/core`** sin modificar el código del núcleo. Todo lo específico de un cliente o vertical vive en el workspace, bajo `src/`: configuración declarativa de sitios (`src/initializer/`), activos estáticos y Client Extensions (`src/static/`, `src/frontend/`), configuración externa (`src/config/`) y plugins Java/SDK opcionales (`src/plugins/`).

Este enfoque mantiene actualizaciones del core limpias (basta actualizar la etiqueta de `blocktics/core` en `docker-compose.yml`) y garantiza el aislamiento multi-sitio y multi-tenant.

---

## Matriz de Extensión (ADR-0055)

Antes de escribir código a medida, elige el nivel más declarativo que resuelva la necesidad:

| Nivel | Mecanismo | Cuándo usarlo |
|---|---|---|
| **1. Editorial** | **Estructuras + Plantillas de contenido + Contenidos Web** | Secciones informativas, héroes, banners CTA, preguntas frecuentes, perfiles, galerías y páginas editables desde el CMS. |
| **2. Infraestructura de página** | **Widgets Nativos + Plantillas de visualización (ADT)** | Listados y fichas dinámicas (`content-list`, `object-list`, `object-detail`), cabeceras con migas (`breadcrumbs-header`), menús (`site-nav`), pies de página (`site-footer`). |
| **3. Micro-Aplicación** | **Objetos Dinámicos + Flujos de Trabajo (`app-workflows`)** | Catálogos, solicitudes, pedidos, registros, formularios públicos (`PUBLIC`) o autenticados (`AUTHENTICATED` / `ROLE:...`) y gestión operativa sin programar backend. |
| **4. App a medida** | **Client Extensions (Web Components) o Plugins Java SDK** | Islas interactivas con estado en el navegador (ej. carrito, calculadoras, carruseles avanzados) o integraciones backend / pasarelas / eventos de dominio vía `io.blocktics:blocktics-sdk`. |

> **Regla práctica:** los datos editables (productos, textos, precios, fotos) viven en Contenidos Web u Objetos Dinámicos, nunca quemados dentro de una Client Extension.

---

## Estructura Estándar de un Workspace

La estructura completa y los montajes están en el [Estándar de Workspaces](./WORKSPACE_STANDARD.md). Lo que se escribe va en
`src/`; lo compilado va en `deploy/`, que no se versiona. Archivos del initializer:

```text
src/initializer/                 # Aprovisionamiento declarativo (/app/initializer)
├── manifest.json                # Metadatos de instancia y orden de sitios
├── site.json                    # (Modo un sitio) Tema, dominio y portada
├── structures.json              # Estructuras editoriales propias (opcional)
├── content-templates.json       # Plantillas de contenido (opcional)
├── display-templates.json       # Plantillas de visualización ADT (opcional)
├── objects.json                 # Objetos Dinámicos y relaciones (opcional)
├── workflows.json               # Flujos de Trabajo (opcional)
├── object-entries.json          # Registros iniciales (opcional)
├── contents.json                # Contenidos Web iniciales (opcional)
└── pages.json                   # Páginas con secciones full-bleed (opcional)
```

### Modo Multi-Sitio

Cuando un mismo workspace gestiona varios sitios (por ejemplo, un portal principal y varias marcas), omite `site.json` en la raíz de `src/initializer/`, crea una subcarpeta por sitio y declara el orden en `src/initializer/manifest.json` mediante `"sites": ["portal", "marca-a", "marca-b"]`. Ver la referencia completa en [Site Initializer declarativo](./site-initializer-declarativo.md).

---

## `docker-compose.yml` Recomendado

Usa el de la plantilla, [`docker/docker-compose.yml`](https://github.com/blocktics/blocktics-sdk/blob/main/workspace-template/docker/docker-compose.yml):
es la única copia que se mantiene.

> **Importante:** la plantilla guarda los medios en SeaweedFS. Si usas `BLOCKTICS_MEDIA_STORAGE=disk`, monta un volumen persistente en `/app/media` (`media_data:/app/media`). Sin él, las imágenes subidas desde *Gestión del Sitio → Medios* se pierden al recrear el contenedor (ADR-0056 fase 3).

---

## Temas y Colores en Secciones (ADR-0056)

1. Declara la paleta de marca en `site.json` (`primaryColor`, `primaryDark`, `primarySoft`, `accentColor`, `surfaceColor`, `textColor`, tipografías y cabecera).
2. En `pages.json`, usa **nombres de color del tema** en `background.color` y `gradientFrom`/`gradientVia`/`gradientTo` en lugar de códigos hex fijos:
   - `white`, `surface`, `primary-soft`, `primary`, `primary-dark`, `accent`, `text`, `deep`.
3. Así, cualquier ajuste posterior en *Gestión del Sitio → Apariencia* actualiza automáticamente héroes, bandas y secciones sin necesidad de `customCss`.

---

## Cabecera, pie, modo oscuro e idiomas (chrome del sitio)

Opciones de `theme` en `site.json` (también en *Gestión del Sitio → Apariencia*):

| Clave | Valores | Efecto |
|---|---|---|
| `headerLayout` | `classic` · `centered` · `split-cta` · `floating` · `sidebar-left` | Forma de la cabecera. `floating` es una cápsula centrada. |
| `headerScroll` | `compact` (defecto) · `logo` · `full` | Qué queda de la cabecera `floating` al bajar: más baja con el menú a la vista, solo el logo (el menú vuelve al subir, con el cursor o con el teclado; en táctil queda el botón de menú) o igual. Necesita `headerSticky`. |
| `faviconUrl` | `/favicon.ico`, `/cms/<sitio>/icono.svg`, `media:<clave>`… | Icono de la pestaña. Se le añade una versión según su contenido, para que el navegador lo renueve al cambiarlo. Vacío: el navegador pide `/favicon.ico`. |
| `colorScheme` | `light` (defecto) · `dark` · `system` | Esquema inicial del sitio. |
| `colorSchemeToggle` | `true` / `false` | Botón sol/luna en la cabecera; la elección del visitante se guarda en su navegador. |
| `darkSurfaceColor` · `darkCardColor` · `darkTextColor` | `#rrggbb` | Paleta del modo oscuro (fondo, tarjetas/cabecera, texto). |
| `headerSecondaryCtaLabel` · `headerSecondaryCtaUrl` | texto · URL | Botón de contorno junto al CTA principal (p. ej. «Iniciar sesión» + «Registrarse»). |
| `showLocaleSwitcher` | `true` (defecto) / `false` | Selector de idioma con nombres nativos; solo aparece si el sitio tiene más de un idioma. |

`site.json` acepta `supportedLocales` (p. ej. `["es-CO", "en", "pt"]`); el `locale` principal se agrega si falta.

Cada página de `pages.json` acepta `navPlacement`: `both` (defecto), `header`, `footer` o `none`. Con
`footer`, la página solo se enlaza en el pie (Términos, Privacidad); con `none`, en ningún menú. Se edita
también en el formulario de la página («Mostrar en la navegación»).

**Navegación adaptable.** Bajo 1024 px, y en cualquier ancho en que los enlaces no quepan, el menú pasa a un
desplegable (hamburguesa) sin cortar ni montar el CTA.

**Modo oscuro en plantillas.** El `<html>` recibe la clase `dark` (Tailwind `darkMode: 'class'`), así una ADT
puede usar variantes `dark:`. Para que una ADT o un widget de plugin se adapte solo, usa los tokens en vez
de colores fijos: `var(--bt-card)`, `var(--bt-surface)`, `var(--bt-text)`, `var(--bt-text-muted)`,
`var(--bt-border)`, `var(--bt-primary-soft)`. Las clases neutras de Tailwind más comunes (`bg-white`,
`text-slate-900`, `border-slate-200`…) se reasignan en modo oscuro dentro del contenido.

**Validación.** Al aplicar el initializer, cada clave de `theme` desconocida, valor fuera de lista, color que
no sea `#rrggbb` o `preset` inexistente deja un `WARN site.json (<sitio>): …` en el log (antes se ignoraban
en silencio).

### Login con la marca del sitio

`/login` y el código de verificación muestran el logo y el tema del sitio sin configurar nada aparte (RULE-AUTH-011). Lo que
necesita cada sitio en `site.json`:

| Clave | Para qué | Si falta |
|-------|----------|----------|
| `isDefault: true` (uno por instalación) o `domain` igual a la dirección real | Saber de qué sitio es el login | Login de BlockTics |
| Sitio activo | Un sitio inactivo no presta su marca | Login de BlockTics |
| `theme.logoUrl` | Logo. SVG o PNG con fondo transparente, desde 160 px de alto, en una ruta pública (`/cms/<sitio>/…`) | Solo el nombre del sitio |
| `theme.darkLogoUrl` | El logo en blanco, con fondo transparente, para el modo oscuro. Solo lo usa el login: la cabecera sigue con `logoUrl` | El normal sobre una placa clara |
| `theme.showSiteNameWithLogo` | `false` si el logo ya incluye el nombre | El del `preset` |
| `theme.primaryColor`, `primaryDark` | Botón. El texto sale blanco o negro según lo claro que sea el color | Los del `preset` |
| `theme.surfaceColor`, `textColor`, `bgType` y `bgGradient*` | Fondo y texto de la página | Los del `preset` |
| `theme.headingFont`, `bodyFont`, `borderRadius` | Letra y esquinas. Las fuentes deben estar en Google Fonts | Las del `preset` |
| `theme.colorScheme`, `colorSchemeToggle`, `dark*Color` | Modo oscuro | Solo modo claro |

`customCss` no se aplica al login.

### Traducciones

El idioma activo sale de `?lang=` (que queda en la cookie `bt_locale`), luego `Accept-Language` y por último
el `locale` del sitio. Con un idioma distinto al principal se usa su traducción (locale exacto y, si no hay,
el idioma base: `pt-BR → pt`); lo que no esté traducido se muestra en el idioma principal.

- **Contenidos** (`contents.json`): `translations` por idioma con `title`, `excerpt`, `body` y, en contenido
  estructurado, `data` con los campos de la estructura traducidos (la misma forma que `data`).
- **Páginas** (`pages.json`): `translations` por idioma con `title` y `description`. El título traducido se
  usa también en cabecera, pie y menú; el layout es el mismo para todos los idiomas.
- **Tema** (`site.json`): `themeTranslations` por idioma con `headerCtaLabel`, `headerCtaUrl`,
  `headerSecondaryCtaLabel`, `headerSecondaryCtaUrl` o `logoUrl` (los colores no se traducen).
- Los textos fijos del pie y las etiquetas de accesibilidad de la cabecera vienen traducidos (es, en, pt, fr,
  zh); otro idioma usa español.

```json
// contents.json
{ "slug": "hero-inicio", "title": "Inicio — Hero", "structureCode": "hero-banner", "data": { "titulo": "Hola" },
  "translations": { "en": { "data": { "titulo": "Hello" } } } }
// pages.json
{ "slug": "acerca", "title": "Acerca", "translations": { "en": { "title": "About" } } }
// site.json
{ "themeTranslations": { "en": { "headerCtaLabel": "Log in" } } }
```

La API `PUT /api/v1/cms/admin/contents/{contentId}/translations/{locale}` acepta también `data`.

- **Widgets** (`pages.json`): en el `config` de un widget, `i18n` por idioma con los valores que cambian. Se
  aplican sobre el `config` base (los mapas, como `labels`, se combinan clave a clave). La plantilla de
  visualización recibe además `{{locale}}` (idioma activo) y `{{lang}}` (idioma base, útil para formatear
  números en JavaScript).

```json
{ "type": "widget", "widgetCode": "feedback-board", "displayTemplateCode": "mi-tablero",
  "config": { "labels": { "title": "Reporte de fallos", "submit": "Enviar" },
              "i18n": { "en": { "labels": { "title": "Bug reports" } } } } }
```

### Widgets de datos con apariencia propia

Los widgets de los plugins (tablero de feedback, ranking, portadores de insignias…) traen su propio HTML,
siguiendo el [PLUGIN_STANDARD](./PLUGIN_STANDARD.md) §5: lo de solo lectura se renderiza en el servidor y lo
interactivo (filtros, votos, formularios) son fragmentos Thymeleaf del plugin que el widget carga con HTMX. Sus
textos salen de `messages/<plugin>_<lang>.properties` (§6, capa 1).

Desde el workspace se ajusta:

- **Textos propios del sitio** en el `config` del widget (título, subtítulo, botón…), traducidos con `config.i18n`.
- **Otra apariencia**, con una plantilla de visualización (`displayTemplateCode` en `display-templates.json`)
  que use los datos que el plugin deja en el contexto (`{{#each items}}`, `{{msg.*}}`…). Las plantillas no
  llevan `<script>`: si hace falta interactividad, va en el plugin como fragmento HTMX.
- Al aplicar el initializer con *refresh*, las plantillas de visualización ya creadas se actualizan.

---

## Client Extensions (Web Components)

Las Client Extensions son scripts ES/JS ubicados en `static/extensions/` y montados mediante el widget nativo `client-extension` en `pages.json`:

```json
{
  "type": "widget",
  "widgetCode": "client-extension",
  "title": "Mi Componente Interactivo",
  "category": "Extensibilidad",
  "config": {
    "tagName": "bt-mi-componente",
    "scriptUrl": "/extensions/bt-mi-componente.js",
    "propsJson": "{\"modo\":\"compacto\"}",
    "minHeight": "320px"
  }
}
```

- El elemento recibe `data-locale` con el idioma activo de la página (o el `locale` fijado en `config`), además de
  `data-site`, `data-page`, `data-base-path` y `data-props`.
- Una micro-app grande (p. ej. una app React existente) se empaqueta con Vite en el workspace
  (`src/frontend/<nombre>/` → `deploy/static/extensions/<nombre>/`) y se monta con `fullBleed: true` y `styleUrl`.
  Encierra su CSS bajo una clase propia para no alterar la página (ver `src/frontend/mi-simulador` en un
  workspace).
- Respeta la política CSP del portal: evita `onclick` en línea y estilos/scripts externos no autorizados; usa listeners en JS y estilos encapsulados o clases de tema (`var(--bt-primary)`, etc.).
- Para elementos flotantes (por ejemplo, carritos o botones de acción), móntalos sobre `document.body` para evitar recortes por contenedores `overflow-hidden`.

---

## Plugins Java con `blocktics-sdk` (Opcional)

Cuando necesites lógica backend personalizada, nuevos `PageWidgetProvider`, `SiteInitializerHandler` o listeners de eventos:

1. Configura `build.gradle.kts` con la dependencia `io.blocktics:blocktics-sdk`.
2. Compila el JAR del plugin y colócalo en `deploy/plugins/enabled/` (montado en `/app/plugins`; `./gradlew copyPlugins` lo hace).
3. Nunca modifiques el core ni accedas directamente a tablas internas fuera de las APIs públicas del SDK.

Consulta [el estándar de plugins](./PLUGIN_STANDARD.md) y [Desarrollo de Apps](./app-development.md) para el detalle de contratos SPI.

---

## Referencias

- [Site Initializer declarativo](./site-initializer-declarativo.md)
- [ADR-0029: Arquitectura Core + Módulos](../architecture/adr/0029-arquitectura-core-modulos.md)
- [ADR-0055: Arquitectura de Widgets Extensibles y Micro-Apps](../architecture/adr/0055-arquitectura-widgets-y-microapps-flujos.md)
- [ADR-0056: Organización del panel Gestión del Sitio, Apariencia y Medios](../architecture/adr/0056-organizacion-panel-gestion-sitio.md)
