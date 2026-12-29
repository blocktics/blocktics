# ADR-0061 — Arquitectura Modular por Capas y Componentes con Hot-Deploy sobre PF4J

**Estado:** Aceptado
**Fecha:** 2026-12-21
**Complementa:** [ADR-0049](./0049-modular-monolith-core-orchestrator.md), [ADR-0055](./0055-arquitectura-widgets-y-microapps-flujos.md), [ADR-0057](./0057-permisos-por-accion-y-alcance-por-sitio.md), [PLUGIN_STANDARD.md](../../guides/PLUGIN_STANDARD.md), [WORKSPACE_STANDARD.md](../../guides/WORKSPACE_STANDARD.md) y [site-initializer-declarativo.md](../../guides/site-initializer-declarativo.md)

---

## 1. Contexto

Los proyectos que consumen `blocktics/core` han crecido empaquetando demasiadas responsabilidades juntas:

- Plugins monolíticos con 20–60 clases mezclando dominio, repositorios, REST, admin, conectores y widgets.
- Assets pesados y bundles JS incrustados dentro de JARs Java (más de 10 MB en algún caso).
- Clases `PageWidgetProvider` monolíticas (300–600 líneas) concentrando múltiples widgets en una sola pieza.
- Client Extensions clonadas por cliente (`bt-marca-a-*.js` vs `bt-marca-b-*.js`) o duplicando chunks de i18n/runtime en cada isla.
- Un [PluginLoader.java](../../../modules/module-lifecycle/src/main/java/io/blocktics/lifecycle/plugin/PluginLoader.java) con `URLClassLoader` aislado por JAR que no resuelve dependencias entre JARs ni permite hot-deploy real de módulos separados.

Necesitamos un modelo modular equivalente al enfoque **Liferay** (separación por capas técnicas + separación por componentes/portlets/widgets instalables en páginas) con **hot-deploy real desde el día 1** sobre **Java 25 + Spring Boot 4.2+**, sin introducir la complejidad ni las incompatibilidades de OSGi.

---

## 2. Decisión Arquitectónica

### 2.1 Runtime de Hot-Deploy: PF4J encapsulado + Sub-contexto Spring hijo

1. **Motor de plugins (`PluginRuntime` sobre PF4J):**
   - `module-lifecycle` encapsula **PF4J** (`pf4j-spring`) detrás de una interfaz interna `PluginRuntime` (permitiendo una evolución futura a `java.lang.ModuleLayer` de Java 25 sin romper plugins).
   - PF4J gestiona el grafo de dependencias semver (`requires`), el orden topológico de arranque/parada, el enlazado de `PluginClassLoader` entre módulos padre/hijo y el watcher de `deploy/plugins/`.
2. **Sub-contexto Spring hijo por módulo:**
   - Cada módulo cargado en caliente levanta un `AnnotationConfigApplicationContext` hijo cuyo padre es el `ApplicationContext` de `blocktics-core` (heredando `DataSource`, `PlatformAPI`, `AccessService`, `ApplicationEventPublisher`, `RedisTemplate` y `MessageOverrideService`).
   - Al **iniciar (`start`)**, el puente del core registra dinámicamente:
     - `@RestController` / `@Controller` en `RequestMappingHandlerMapping`.
     - `PageWidgetProvider` en `PageWidgetCatalog`.
     - `NavContribution` y `SlotContribution` en `AppRegistry`.
     - `PermissionContribution` en `PermissionRegistry`.
     - Rutas públicas y métodos permitidos en `DynamicPluginRouteRegistry` (`module-auth`).
   - Al **detener/descargar (`stop`/`unload`)**, se desregistran todos los puntos anteriores en orden inverso y se ejecuta `childContext.close()`.
3. **Seguridad dinámica Fail-Closed (`DynamicPluginRouteRegistry`):**
   - `module-auth` expone un único `SecurityFilterChain` para plugins que consulta `DynamicPluginRouteRegistry` en cada petición.
   - Toda ruta no registrada explícitamente por un módulo activo se deniega por defecto (`.anyRequest().denyAll()`).
4. **Persistencia hot-deployable en `-service`:**
   - **Estándar oficial:** `JdbcClient` (nativo de Spring Framework 6.1+, incluido en Spring Boot 4.2 / Java 25) o **Spring Data JDBC** compartiendo el `DataSource` y `DataSourceTransactionManager` del core + Flyway aislado (`bt_<dom>_schema_history`). Garantiza hot-deploy en <50 ms, transacciones atómicas entre módulos y cero leaks de Metaspace por Hibernate.
   - **Modo de transición (solo migración legacy):** módulos JPA grandes existentes pueden usar un `EntityManagerFactory` local dentro de su sub-contexto hijo o mantenerse en `deploy/extensions/` mientras migran.

### 2.2 Separación en Dos Dimensiones

Todo dominio no trivial se divide en:
1. **Capas horizontales:** `-api`, `-service`, `-rest`, `-objects`, `-connector-<proveedor>`, `-site-initializer`.
2. **Componentes verticales (Widgets / Portlets):** `-<componente>-web`, `-admin-web` y `client-extension-<dom>-<componente>`.

> **Definición de Componente:** Agrupación cohesiva de pantallas y estados de **una sola capacidad funcional** (ej. *Catálogo*, *Carrito*, *Mis Pedidos*, *Reportes Ciudadanos*, *Creador de Avatar*) que se registra como ítem independiente en el **catálogo del Page Builder** (`PageWidgetProvider`). Equivale a un **Widget / Portlet en Liferay**.

```text
client-extension-<dom>-<comp> ──(HTTP /api/v1/...)──▶ <dom>-rest ────┐
                                                                      ├──▶ <dom>-api ◀── <dom>-service
                                           <dom>-<comp>-web ─────────┤
                                           <dom>-admin-web ──────────┤
                                           <dom>-objects ────────────┤
                                           <dom>-connector-<prov> ───┘

<dom>-site-initializer ──(declarativo JSON / SiteInitializerHandler)──▶ aprovisiona sitios, objetos, páginas y widgets
```

---

## 3. Lineamientos Obligatorios por Tipo de Módulo

Todo JAR desplegable debe incluir `META-INF/blocktics/plugin.json` con `moduleType` y sus `requires` en semver, más los atributos `Plugin-Id`, `Plugin-Version`, `Plugin-Class` y `Plugin-Dependencies` en `MANIFEST.MF` para PF4J.

### 3.1 `<dom>-api` (`moduleType: "api"`)
- **Responsabilidad:** Contrato público estable del dominio.
- **Incluye:**
  - Interfaces `*Service` (con javadoc de contrato y precondiciones).
  - DTOs inmutables (`record` de Java 25) para comandos, filtros y respuestas.
  - Excepciones de dominio y resultados tipados (`sealed interface` para errores de validación/negocio).
  - Eventos de dominio (`DomainEvent`) y constantes de permisos (`<dom>:<recurso>:<accion>`).
  - SPIs de extensión para conectores (ej. `PaymentGateway`, `OpenDataSource`).
- **Depende de:** Solo `blocktics-sdk` (y eventualmente otro `<otro-dom>-api`).
- **Prohibido:** `@Entity`, repositorios, SQL, Flyway, implementaciones, `@Controller`, `@RestController`, HTML, assets estáticos.
- **Hot-deploy:** Se carga antes que cualquier dependiente; actualizar `-api` con cambio incompatible incrementa versión mayor/menor y recarga dependientes.

### 3.2 `<dom>-service` (`moduleType: "service"`)
- **Responsabilidad:** Persistencia, reglas de negocio, validaciones de dominio, transacciones y auditoría.
- **Incluye:**
  - Migraciones Flyway en `classpath:db/plugin-migration/<dom>/` con tabla de historial dedicada `bt_<dom>_schema_history`.
  - Repositorios con `JdbcClient` / Spring Data JDBC (tablas prefijadas `bt_<dom>_`, columna `instance_id UUID NOT NULL` indexada).
  - Implementaciones `*ServiceImpl` (`@Transactional`) que implementan `<dom>-api`.
  - **Capa de Validación de Dominio (`*Validator`):** ejecutada **siempre dentro de `-service`** antes de persistir (unicidad por `instanceId`, transiciones de estado, cupos/stock, invariantes). Garantiza que la validación aplique sin importar si la llamada viene de `-rest`, `-web`, `-objects`, `Workflow`, `SiteInitializer` o un evento.
  - **Autorización de dominio:** verificación obligatoria de `instanceId` / `siteId` / ownership en toda consulta y mutación (prevención de IDOR/BOLA).
  - Emisión de eventos de dominio y auditoría (`AuditEvent`) en operaciones sensibles.
  - `PlatformApp` (descriptor del dominio) y `PermissionContribution` (ADR-0057).
- **Depende de:** `<dom>-api`, `blocktics-sdk` (y `<otro-dom>-api` si integra otro dominio).
- **Prohibido:** `@RestController`, `@Controller`, `PageWidgetProvider`, Thymeleaf, assets estáticos, exponer entidades internas fuera del módulo, depender de otro `-service`.

### 3.3 `<dom>-rest` (`moduleType: "rest"`)
- **Responsabilidad:** Exposición Headless HTTP/JSON en `/api/v1/<dom>/**`.
- **Incluye:**
  - `@RestController` con `@ConditionalOnBean(<Dom>Service.class)`.
  - DTOs de transporte HTTP (`record`) con Bean Validation (`@Valid`, `@NotBlank`, `@Size`, `@Pattern`, límites de `pageSize`).
  - `@PreAuthorize("@access.can('<dom>:<recurso>:<accion>')")` obligatorio en todo endpoint privado/admin.
  - Registro declarativo de rutas públicas y métodos HTTP en `DynamicPluginRouteRegistry` (fail-closed).
  - Rate limiting por IP/tenant (Redis) en endpoints públicos (`/api/v1/<dom>/public/**`).
  - Manejo consistente de errores (RFC 7807 / `ProblemDetail`) sin filtrar stacktraces ni detalles internos.
- **Depende de:** `<dom>-api`, `blocktics-sdk`.
- **Prohibido:** Importar `<dom>-service`, acceder a repositorios o `DataSource`, recibir `Map<String, Object>` sin esquema ni entidades JPA en `@RequestBody`, lógica de negocio.

### 3.4 `<dom>-<componente>-web` (`moduleType: "widget-web"`)
- **Responsabilidad:** Un **Componente** arrastrable en el Page Builder (equivalente a un Widget/Portlet de Liferay) con todas sus pantallas cohesivas (lista, filtros, detalle, modal).
- **Incluye:**
  - 1 `PageWidgetProvider` (o micro-grupo estrictamente cohesivo < 150 líneas) que registra el componente en el catálogo de configuración de páginas con sus `ConfigField`, categoría, i18n (`ModuleMessages`) y permiso requerido.
  - **Modalidad SSR / HTMX:** `@Controller` con `@ConditionalOnBean(<Dom>Service.class)`, fragmentos Thymeleaf en `templates/<dom>/<componente>/`, auto-escape (`th:text`), CSRF en `htmx:configRequest` y `@PreAuthorize` en cada endpoint.
  - **Modalidad Client Extension:** `PageWidgetProvider` liviano que inyecta la configuración segura, valida permisos y referencia `scriptUrl` + `styleUrl` externos en `deploy/static/extensions/<componente>/`.
- **Depende de:** `<dom>-api`, `blocktics-sdk`.
- **Prohibido:** Importar `<dom>-service`, mezclar múltiples capacidades no relacionadas en un solo provider, incrustar HTML/JS largo en strings Java, empaquetar imágenes pesadas o bundles JS grandes dentro del JAR.
- **Regla de granularidad:** 1 Componente = 1 capacidad funcional que un editor agrega a una página. Si un sitio no necesita ese componente, simplemente no instala este JAR y no aparece en el Page Builder.

### 3.5 `<dom>-admin-web` (`moduleType: "admin-web"`)
- **Responsabilidad:** Pantallas de gestión backoffice en `/admin/<dom>/**`.
- **Incluye:**
  - `NavContribution` (`NavScope.SITE` o `NavScope.CONTROL_PANEL`, usando `.inGroup(...)` si aporta ≥ 2 entradas).
  - Máximo 1 `SlotContribution.secured("dashboard.widgets", ...)` (tarjeta KPI compacta).
  - `@Controller` Thymeleaf + HTMX con `@PreAuthorize` obligatorio en cada ruta y `@ConditionalOnBean(<Dom>Service.class)`.
  - Vistas en `templates/<dom>/admin/`.
- **Depende de:** `<dom>-api`, `blocktics-sdk`.
- **Prohibido:** Rutas públicas, lógica de negocio, acceso a repositorios, `PageWidgetProvider` de páginas públicas.

### 3.6 `<dom>-objects` (`moduleType: "objects"`)
- **Responsabilidad:** Modelado declarativo sobre `module-objects` y `app-workflows` (ADR-0055 Nivel 3).
- **Incluye:**
  - Definiciones de objetos (`objects.json`) y flujos (`workflows.json`) reutilizables del dominio.
  - Opcionalmente, beans Java `ObjectValidationRule` y `ObjectActionHandler` cuando una regla de validación o acción excede lo declarativo.
- **Depende de:** `blocktics-sdk` (y `<dom>-api` si dispara acciones de negocio).
- **Prohibido:** Crear tablas SQL manuales paralelas para lo que ya modela el objeto dinámico, vistas HTML propias.

### 3.7 `<dom>-connector-<proveedor>` (`moduleType: "connector"`)
- **Responsabilidad:** Adaptador enchufable hacia un sistema externo específico (pasarela de pago, facturación electrónica, Socrata, OSM, ERP, IA, mensajería).
- **Incluye:**
  - Implementación del SPI definido en `<dom>-api`.
  - Uso de Virtual Threads (Java 25) y timeouts estrictos en llamadas salientes.
  - **Seguridad obligatoria:** validación anti-SSRF (allowlist de hosts HTTPS, bloqueo de `localhost`, `.local`, `.internal`, `127.0.0.1`, `169.254.169.254` y rangos privados), API keys exclusivamente en headers HTTP (nunca en query strings), límite de tamaño de respuesta y verificación de firma HMAC en webhooks entrantes.
- **Depende de:** `<dom>-api`, `blocktics-sdk`.
- **Prohibido:** Tablas core de negocio, UI de administración completa, hardcodear credenciales o datos de clientes.

### 3.8 `client-extension-<dom>-<componente>` (Frontend desacoplado, sin JAR)
- **Responsabilidad:** Isla interactiva rica (Web Component / React / Vite / Svelte) para el componente `<componente>`.
- **Empaquetado:** Compilado en `deploy/static/extensions/<componente>/` (`scriptUrl` + `styleUrl`), **fuera de cualquier JAR**. Assets pesados (imágenes, SVGs, TopoJSON) en `deploy/static/` o SeaweedFS (ADR-0059).
- **Lineamientos obligatorios:**
  - **Cero duplicación por cliente:** una sola extensión genérica (`bt-commerce-cart`, `bt-commerce-orders`, etc.) parametrizada por atributos HTML y CSS design tokens del tema activo.
  - **Runtime / i18n compartido:** cuando un workspace o suite tiene múltiples islas, compartir vendor/i18n común (import maps o chunk compartido) para no duplicar locales en cada bundle.
  - **Seguridad:** mismo origen (`/api/v1/<dom>/**`), `credentials: 'same-origin'`, header `X-CSRF-TOKEN`, cero JWT en `localStorage`/`sessionStorage`, CSS encapsulado (Shadow DOM o prefijo estricto), sin `innerHTML` con datos de usuario.

### 3.9 `<dom>-site-initializer` (Inicializador declarativo / Blueprint)
- **Responsabilidad:** Aprovisionamiento reproducible e idempotente de un sitio, vertical o workspace completo (alineado con [site-initializer-declarativo.md](../../guides/site-initializer-declarativo.md)).
- **Dos modalidades oficiales:**
  1. **Workspace Initializer (por cliente/proyecto):** vive en `<workspace>/src/initializer/` (soporta sitio único o multi-sitio con `manifest.json` + subcarpetas por sitio). Contiene branding, textos, páginas, medios y configuración específica del cliente (**Zero Client Leakage** en los plugins).
  2. **Blueprint Initializer (reutilizable por vertical/suite):** empaquetado como módulo `<suite>-site-initializer` (solo recursos en `classpath:initializers/<blueprintId>/`, opcionalmente un `SiteInitializerHandler` Java liviano). Permite levantar un sitio base funcional (ej. *Consultorio*, *Tienda*, *Portal Educativo*, *Ciudad Digital*) sin datos de ningún cliente.
- **Orden estricto de aprovisionamiento (idempotente):**
  1. `manifest.json` (dependencias de módulos/componentes requeridos y orden de sitios)
  2. `site.json` (sitio, locales, tema, `homePageSlug`)
  3. `roles.json` (roles y asignación de permisos declarados por los módulos)
  4. `display-templates.json` (ADTs de widgets)
  5. `structures.json` + `content-templates.json` (bloques editoriales — ADR-0055 Nivel 1)
  6. `objects.json` → `workflows.json` → `object-entries.json` (micro-apps — regla *"solo crea lo que falta"*, nunca sobrescribe ediciones del panel)
  7. `contents.json` + `media/` (contenidos web y assets — media subida a SeaweedFS/storage)
  8. `pages.json` (páginas ensamblando bloques editoriales + **Componentes** `<dom>-<comp>-web`)
- **Reglas obligatorias del Initializer:**
  - **Declarativo primero:** prohibido escribir un `SiteInitializerHandler` Java si los JSON declarativos resuelven el caso.
  - **Validación previa (fail-fast):** antes de ejecutar, verificar que los componentes/widgets referenciados en `pages.json` y los módulos declarados en `manifest.json` estén instalados; si hay error de validación, revertir la transacción completa.
  - **Idempotencia absoluta:** re-ejecutar un initializer nunca duplica registros, páginas, roles ni pisa datos productivos (objetos/flujos/entradas).
  - **Cero secretos en `initializer/`:** contraseñas, API keys y llaves PEM viven únicamente en `docker/.env` y `docker/secrets/`.

### 3.10 `<dom>-sidecar` (Runtime externo no-JVM)
- **Responsabilidad:** Motores o pipelines fuera de la JVM (Node/Socket.IO, Python ETL, ML) en `src/sidecars/<id>/` + servicio en `docker/docker-compose.yml`.
- **Seguridad:** Red Docker privada, autenticación exclusiva vía **JWT RS256 efímero emitido por `SidecarTokenIssuer` + JWKS + revocación `jti` en Redis (ADR-0053)**.

---

## 4. Capa Transversal de Validaciones y Seguridad (Defense in Depth)

| Capa | Controles obligatorios |
| :--- | :--- |
| **1. Borde HTTP (`-rest`, `*-web`)** | `@Valid` en todo `@RequestBody`/form DTO (`record`), límites de tamaño/paginación, sanitización HTML/SVG (`jsoup` / `SvgSanitizer`), `@PreAuthorize`, `DynamicPluginRouteRegistry` fail-closed, rate limiting en rutas públicas. |
| **2. Dominio (`-service`)** | `*Validator` obligatorio antes de persistir (invariantes de negocio), verificación de `instanceId` + `siteId` + ownership (anti-IDOR/BOLA), auditoría (`AuditEvent`), cero PII/secretos en logs. |
| **3. Objetos (`-objects`)** | Validación de esquema + `ObjectValidationRule` en `module-objects`. |
| **4. Integraciones (`-connector-*`)** | Anti-SSRF (allowlist HTTPS, bloqueo de IPs privadas/link-local), timeouts, API keys en headers, HMAC en webhooks. |
| **5. Verificación automática (CI / ArchUnit)** | Tests de arquitectura en Gradle que fallan el build si: `-rest`/`*-web`/`-connector-*` importa clases de `-service`; un `@RestController` expone `@Entity` o omite `@Valid`; un endpoint admin omite `@PreAuthorize`; un plugin accede a otro `-service` en lugar de `-api`. |

---

## 5. Regla Pragmática de Granularidad

Para evitar *module explosion* en capacidades muy pequeñas:
- **Dominio mediano/grande o compartido entre proyectos** (> 10 clases, exposición headless + SSR, o múltiples widgets en el Page Builder): aplicar separación completa (`-api`, `-service`, `-rest`, `-admin-web`, `-<comp>-web`, `-connector-*`).
- **Micro-capacidad interna simple** (≤ 8 clases, sin integraciones ni múltiples widgets): se permite agrupar en `-api` + `-service` (o un único módulo) mientras mantenga internamente los paquetes limpios y cumpla las reglas ArchUnit.

---

## 6. Consecuencias

### Positivas
- **Hot-deploy real desde el día 1** de módulos y componentes individuales sin introducir OSGi.
- Cada editor de páginas ve exactamente los **Componentes** instalados para su sitio.
- Cero duplicación entre clientes y JARs livianos (< 150 KB, sin assets embebidos).
- Validación y seguridad verificables automáticamente en CI con ArchUnit.

### Negativas / Trade-offs
- Requiere implementar el runtime `PluginRuntime` (PF4J + sub-contexto Spring hijo) y `DynamicPluginRouteRegistry` en `blocktics-core` antes del primer piloto.
- Los módulos `-service` nuevos deben escribirse con `JdbcClient` / Spring Data JDBC para hot-unload 100% limpio (los dominios JPA legacy migran de forma gradual).
- Mayor número de submódulos Gradle por dominio (mitigado con convention plugins en `build-logic`).
