# Estándar Oficial de Construcción de Plugins y Módulos — BlockTics

> **Versión:** 1.0  
> **Complementa:** [WORKSPACE_STANDARD.md](./WORKSPACE_STANDARD.md)  
> **Alcance:** Obligatorio para todo plugin o módulo (`apps/app-*`, `modules/module-*` o plugins propios en `<workspace>/src/backend/`).

---

## 1. Estructura Única de Paquetes y Recursos

Todo plugin sigue exactamente la misma distribución de carpetas para facilitar auditoría, mantenimiento y onboarding:

```text
app-<id>/
├── build.gradle.kts                                     # Depende de io.blocktics:blocktics-sdk (NUNCA acoplar en blocktics-core)
└── src/
    ├── main/
    │   ├── java/io/blocktics/apps/<id>/                 # (o io.blocktics.<id> para modules/)
    │   │   ├── <Name>App.java                           # Implementa PlatformApp (@ConditionalOnProperty)
    │   │   ├── config/                                  # FlywayConfig (marker bean), SecurityConfig (@Order(0)), Properties
    │   │   ├── domain/                                  # Entidades JPA (o model/ si es read-only JDBC)
    │   │   ├── repository/                              # Spring Data JPA o JDBC wrapper
    │   │   ├── service/                                 # Lógica de negocio transaccional
    │   │   ├── security/                                # PermissionContribution (ADR-0057)
    │   │   ├── api/                                     # REST Controllers (/api/v1/<id>/**) — SIEMPRE DTOs
    │   │   ├── web/                                     # Admin/SSR Controllers (/admin/<id>/**)
    │   │   └── widget/                                  # PageWidgetProvider (Handlebars)
    │   └── resources/
    │       ├── META-INF/blocktics/plugin.json           # Manifiesto obligatorio validado por PluginLoader
    │       ├── db/plugin-migration/<id>/V1__*.sql       # NUNCA usar db/migration/ (choca con Flyway del core)
    │       ├── messages/<id>_<lang>.properties          # i18n (cuando aplique)
    │       ├── static/<id>/                             # Assets estáticos / Client Extensions compiladas
    │       └── templates/<id>/                          # Vistas Thymeleaf (admin/, public/, widgets/)
    └── test/java/io/blocktics/apps/<id>/                # Pruebas unitarias obligatorias (App + Services + Seguridad)
```

---

## 2. Reglas de Micro-Kernel y Aislamiento (Obligatorias)

1. **Desacoplamiento físico:** Ningún plugin opcional se agrega a `platform/blocktics-core/build.gradle.kts`. Solo se registra en `settings.gradle.kts` y se despliega como JAR independiente en `<workspace>/deploy/extensions/` o `/app/plugins/`.
2. **Feature Toggle:** La clase `*App` debe llevar `@ConditionalOnProperty(prefix = "blocktics.features.<id>", name = "enabled", havingValue = "true", matchIfMissing = true)`.
3. **Flyway aislado:**
   - Migraciones siempre en `classpath:db/plugin-migration/<id>/` (jamás `db/migration/`).
   - Tabla de historial dedicada `bt_<id>_schema_history` con `.baselineOnMigrate(true).baselineVersion("0")`.
   - **Prohibido** exponer `@Bean Flyway` o `@Bean JdbcTemplate` desde un plugin (desactiva la auto-configuración de Spring Boot). Usar un bean marcador `Object` con `@DependsOn("flywayInitializer")` + `EntityManagerFactoryDependsOnPostProcessor`, o un wrapper propio para JDBC.
4. **Constructores múltiples:** Toda clase `@Component` / `@Service` con más de un constructor (ej. constructor Spring + constructor package-private para tests) **debe** anotar con `@Autowired` el constructor de inyección.
5. **Sin Lombok en entidades `BaseEntity`:** Escribir getters y setters explícitos para evitar fallos de compilación/herencia en Java 25.

---

## 3. Estándares de Seguridad (OWASP + Multi-Tenancy + ADR-0057)

1. **Autorización explícita:**
   - Todo endpoint en `/admin/<id>/**` y `/api/v1/<id>/admin/**` debe declarar `@PreAuthorize("@access.can('<id>:<recurso>:<accion>')")`.
   - Todos los permisos declarados en `plugin.json` deben coincidir con `PermissionContribution` y `PlatformApp.permissions()`.
2. **Rutas públicas aisladas:**
   - Si el plugin expone rutas públicas (`/api/v1/<id>/public/**` o SSR), declarar un `@Bean @Order(0) SecurityFilterChain` con `.securityMatcher(...)` acotado, verbos HTTP explícitos y **`.anyRequest().denyAll()`** al final.
3. **DTOs obligatorios (Cero exposición de entidades JPA):**
   - Los `RestController` públicos y privados devuelven `record` DTOs, nunca entidades JPA directas (evita filtrar `instanceId`, `version`, `createdBy`, `updatedBy` o disparar lazy loading con `open-in-view=false`).
4. **Validación de entrada y límites:**
   - Todo `@RequestBody` debe usar `@Valid` con `@NotBlank` y `@Size(max = ...)` en campos de texto.
   - Todo HTML proveniente de fuentes externas debe sanitizarse con `jsoup` (allowlist estricta).
5. **Protección SSRF y credenciales externas:**
   - Todo conector HTTP saliente (Socrata, APIs de terceros, webhooks) debe validar dominios/IDs con regex estricta y bloquear `localhost`, `.local`, `.internal` e IPs privadas/link-local (`169.254.169.254`, `127.0.0.1`, etc.).
   - Las API keys externas **nunca** se envían en query strings (`?key=...`); deben ir siempre en headers HTTP (`Authorization`, `x-goog-api-key`, `X-App-Token`).
6. **Multi-tenancy por `instance_id`:**
   - Todas las tablas de negocio llevan prefijo `bt_<id>_` y columna `instance_id UUID NOT NULL` indexada.
   - Todas las consultas filtran obligatoriamente por `instanceId`.

---

## 4. Zero Client Leakage y Widgets CMS

1. **Cero referencias a clientes:** Prohibido incluir nombres de clientes, dominios, URLs de sitios específicos (`/public/<cliente>/...`), coordenadas fijas o copy de marca dentro de `apps/` o `modules/`. Toda personalización vive en `<workspace>/deploy/initializer/` y `<workspace>/docker/.env`.
2. **Widgets Handlebars (`PageWidgetProvider`):**
   - Las colecciones iteradas con `{{#each}}` deben ser `List<Map<String, Object>>` (no `record` de Java).
   - Mapas siempre con proveedores libres (**OpenStreetMap** + Leaflet o GeoJSON/TopoJSON local embebido).
3. **Pruebas obligatorias antes de commit:**
   - Test del descriptor/rutas/permisos (`*AppTest`), tests de lógica de negocio (`*ServiceTest`) y tests de validaciones de seguridad (SSRF, sanitización, límites).

---

## 5. Estándar de Interactividad Sin Recarga y Seguridad Frontend

Toda experiencia sin recarga en BlockTics sigue **3 niveles progresivos** (eligiendo siempre el nivel más simple que resuelva la necesidad):

1. **Nivel 1 — HTMX + Fragmentos Thymeleaf *(por defecto para ~80% de pantallas)*:**
   - Uso: CRUD, filtros, buscadores en vivo, pestañas, paginación, modales y votos.
   - Seguridad: renderizado en servidor con auto-escape (`th:text`), cookie de sesión `HttpOnly` + `SameSite=Lax`, inyección automática de CSRF (`htmx:configRequest`) y `@PreAuthorize` en cada fragmento.
2. **Nivel 2 — Server-Sent Events (SSE) *(tiempo real unidireccional)*:**
   - Uso: notificaciones en vivo, contadores, estado de ingestas/sincronizaciones y alertas de XP/logros (`EventSource` sobre sesión `HttpOnly`, filtrado por `(instanceId, userId)`).
3. **Nivel 3 — Client Extensions (Web Components React/Vite/Svelte) *(islas muy interactivas)*:**
   - Uso: aplicaciones ricas en estado del cliente (creadores visuales, mapas avanzados, juegos interactivos).
   - Acceso desde otra aplicación (sin navegador): token de API con alcance, no la sesión ni un JWT guardado. Ver `ApiTokenFilters` y RULE-AUTH-010.
   - Reglas obligatorias:
     - Declarar explícitamente `scriptUrl` **y** `styleUrl` (o encapsular CSS en Shadow DOM para cero colisión con el tema del CMS) y soportar modo `fullBleed` (sin *chrome* editorial del CMS).
     - Llamadas API siempre al **mismo origen** (`/api/v1/<id>/**`) con `credentials: 'same-origin'` y header `X-CSRF-TOKEN`. **Prohibido guardar JWTs en `localStorage` o `sessionStorage`.**
     - Si requiere un sidecar externo (ej. Socket.IO / motor de juego), correrlo en red Docker privada validando **JWT RS256 efímero vía JWKS + revocación `jti` en Redis (ADR-0053)**.
     - Renderizado declarativo (sin `innerHTML` con datos de usuario) y bundles `.js` compilados en `static/<id>/` para mantener un CSP estricto.

---

## 6. Estándar de Multilenguaje (i18n) de Plataforma

El soporte multi-idioma se estructura en **3 capas complementarias**:

1. **UI y textos de módulos:** archivos `messages/<id>_<lang>.properties` combinados con `MessageOverrideService` (`blocktics-sdk`, migración `V46`) en cascada: `Override Sitio (locale exacto → idioma base) → Override Instancia → Default`.
   - `ModuleMessages.resolve(classLoader, "<id>", locale, "es", overrides, instanceId, siteId)` (`blocktics-sdk`) carga el archivo del idioma sobre el del idioma por defecto y aplica los overrides. En un `PageWidgetProvider`, el idioma activo llega en el contexto (`locale`, `lang`): `enrichContext` deja los textos en `msg` para usarlos como `{{msg.clave}}`, y los fragmentos HTMX reciben `lang` en la URL.
2. **Contenido CMS multi-idioma (`app-cms`):**
   - `Site` declara `defaultLocale` (ej. `es-CO`) y `supportedLocales` (ej. `["es", "en", "pt"]`).
   - Páginas y contenidos soportan traducciones por `locale` con fallback automático: `locale solicitado → idioma base (es-CO → es) → defaultLocale del sitio`.
   - La configuración de un widget en una página (título, subtítulo, etiquetas propias del sitio) se traduce con `config.i18n.<locale>`, que se aplica sobre la configuración base con el mismo fallback.
   - **Orden único de resolución de idioma:** prefijo URL (`/{lang}/...` con `<link rel="alternate" hreflang="...">` y `canonical`) → parámetro `?lang=` → cookie `bt_locale` → `Accept-Language` → `site.defaultLocale`.
3. **Datos de negocio en plugins:** todo catálogo traducible (ej. `disease_label(lang)`) usa tabla de traducciones indexada por `(entity_id, lang)` con fallback determinista al idioma por defecto.

---

## 7. Reglas de Registro en el Panel de BlockTics

Todo plugin se expone en el ecosistema mediante **4 puntos de registro oficiales** (cada ítem permanece oculto si el usuario no posee el permiso correspondiente registrado en `PermissionContribution`):

| Ubicación | Contrato obligatorio | Regla de uso |
|---|---|---|
| **Menú lateral (`/admin`)** | `PlatformApp.navigation()` → `NavContribution` | • `NavContribution.secured(...)` (`NavScope.SITE`) para herramientas que operan sobre el **sitio activo** (ej. Catálogo/Pedidos).<br>• `NavContribution.controlPanel(...)` (`NavScope.CONTROL_PANEL`) para administración de **instancia** (ej. Notificaciones, Academic, Ciudad).<br>• Usar `.inGroup("Nombre Grupo")` siempre que el plugin aporte **2 o más entradas**. |
| **Dashboard (`/admin`)** | `PlatformApp.widgets()` → `SlotContribution.secured("dashboard.widgets", ...)` | Máximo **1 tarjeta KPI compacta** por plugin con métricas clave y enlace directo. |
| **Page Builder CMS** | `@Component implements PageWidgetProvider` | Obligatorio para todo componente arrastrable a páginas públicas (`widgetCode`, `category`, `ConfigField`, Handlebars). |
| **Marketplace (`/admin/marketplace`)** | `META-INF/blocktics/plugin.json` + `AppDescriptor` | Obligatorio en todo JAR (`id`, `name`, `category`, `version`, `coreVersionRange`, `requires`, `permissions`). |

---

## 8. Modularidad por Capas y Componentes con Hot-Deploy PF4J (ADR-0061)

Todo dominio nuevo o refactorizado (con > 10 clases, exposición headless + SSR o múltiples widgets) sigue [ADR-0061](../architecture/adr/0061-arquitectura-modular-pf4j-componentes.md):

### 8.1 Submódulos por dominio
```text
plugins/<dominio>/
├── <dom>-api/                 # moduleType: "api" (solo interfaces, DTOs record, eventos, SPIs)
├── <dom>-service/             # moduleType: "service" (JdbcClient/Flyway, *Validator, multi-tenant, PlatformApp)
├── <dom>-rest/                # moduleType: "rest" (/api/v1/<dom>/**, @Valid, @PreAuthorize, @ConditionalOnBean)
├── <dom>-admin-web/           # moduleType: "admin-web" (/admin/<dom>/**, NavContribution, KPI)
├── <dom>-<comp>-web/          # moduleType: "widget-web" (1 Componente/Portlet en Page Builder)
├── <dom>-objects/             # moduleType: "objects" (objetos/flujos declarativos + reglas)
├── <dom>-connector-<prov>/    # moduleType: "connector" (SSRF-safe, Virtual Threads, HMAC)
└── <dom>-site-initializer/    # moduleType: "site-initializer" (blueprint declarativo idempotente)
```

### 8.2 Manifiesto obligatorio (`META-INF/blocktics/plugin.json`) y `MANIFEST.MF` PF4J
```json
{
  "id": "ciudad-places-web",
  "name": "Ciudad Places Widget",
  "version": "1.0.0",
  "coreVersionRange": ">=1.0.0",
  "category": "ciudad-digital",
  "vendor": "BlockTics",
  "moduleType": "widget-web",
  "configClass": "io.blocktics.apps.ciudad.places.web.CiudadPlacesWebConfig",
  "requires": ["ciudad-api", "ciudad-service"],
  "permissions": ["ciudad:places:view"]
}
```
Y en `build.gradle.kts` del submódulo:
```kotlin
tasks.jar {
    manifest {
        attributes(
            "Plugin-Id" to project.name,
            "Plugin-Version" to project.version.toString(),
            "Plugin-Dependencies" to "ciudad-api@>=1.0.0" // opcional si tiene dependencias
        )
    }
}
```

### 8.3 Reglas rápidas para trabajo en paralelo
- **Dependencias Gradle:** `-rest`, `-admin-web`, `-<comp>-web` y `-connector-*` solo dependen de `compileOnly(project(":...:<dom>-api"))` — **nunca** de `-service`.
- **Validaciones:** entrada HTTP con `@Valid` sobre DTOs `record` en `-rest`/`-web`; invariantes de negocio en `*Validator` dentro de `-service`.
- **Assets y Client Extensions:** siempre fuera del JAR (`src/static/` si se escriben a mano; `deploy/static/extensions/` si salen de un build).
- **Orden automático en hot-deploy (`deploy/plugins/enabled/`):** `PluginStorageService` carga automáticamente por capa (`api → service → connector → objects → rest → widget-web → admin-web → site-initializer`).

---

## 9. Formas de entrega

Quien administra ve tres formas; todas llevan el mismo `plugin.json` y se suben igual desde `/admin/lifecycle`:

| Forma | Cuándo | `moduleType` |
|---|---|---|
| **Aplicación** (un JAR) | Un dominio pequeño con pantallas, datos y widgets juntos | `app` |
| **Componente** (un JAR) | Un widget, un conector o un sitio inicial | `widget-web`, `connector`, `site-initializer` |
| **Suite** (varios JAR) | Un dominio grande, por capas (§8). Se suben en orden: primero `-api`, luego `-service` y después el resto | `api`, `service`, `rest`, `admin-web`, `objects` |

Para empezar, `bash scripts/crear-plugin.sh aplicacion|componente|suite <nombre>` crea en tu workspace un plugin de cada
forma que ya compila ([plantillas](https://github.com/blocktics/blocktics-sdk/tree/main/workspace-template/plantillas)). Un
JAR sin `moduleType` se sigue tratando como aplicación.

- **Vistas:** van en `templates/<id>/` dentro del JAR y el controlador devuelve su nombre, como en el core; pueden usar
  `layout/admin`. Si coincide con una vista del core, se usa la del core.
- **Servicios entre módulos:** se comparten los beans que implementan una interfaz de `io.blocktics.*` o del `-api` del que
  depende el módulo, use el paquete que use. Solo los comparten `app`, `service` y `connector`.

Para que una actualización sea segura:

- El `id` no cambia entre versiones; la versión sí, en `plugin.json` y en `Plugin-Version`.
- Declara en `requires` todo lo que uses, también el `-service` si no te basta el `-api`. Admite rango: `ciudad-api@>=1.2.0`.
- Las migraciones deben ser compatibles con la versión anterior: si la nueva no arranca, vuelve la anterior con la base ya
  migrada (RULE-PLUGIN-002).
