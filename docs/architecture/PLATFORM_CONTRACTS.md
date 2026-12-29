# Platform Contracts — BlockTics

## Visión general

BlockTics es una **plataforma base extensible**. Un único proceso Spring Boot (`blocktics-core`)
provee infraestructura de plataforma (autenticación, tenancy, permisos, eventos) y aloja
**apps instalables** que aportan toda la lógica de negocio.

**El platform no tiene lógica de negocio propia.** CMS, blog, catálogo de productos, gestión
de proyectos — todo eso son apps. La plataforma solo sabe de tenants, usuarios, permisos y
el ciclo de vida de las apps.

Este modelo permite:
- Extensibilidad sin distribuir procesos
- Transacciones locales sin sagas
- Deploy de una sola pieza con módulos que comparten el ciclo de vida
- Cualquier tipo de proyecto encima del mismo core

### Apps por defecto (bundled)

Algunas apps se marcan como `bundled = true` en su `AppDescriptor`. Estas apps se instalan
automáticamente en cada nuevo tenant y no pueden deshabilitarse sin configuración explícita.
El platform incluye por defecto:

| App | ID | Propósito |
|-----|----|-----------|
| `app-cms` | `"cms"` | CMS headless: sites, pages, content, versioning |

Las apps bundled se comportan igual que cualquier otra app — implementan `PlatformApp`,
tienen su propio schema de DB y contribuyen sus propias rutas y permisos. La diferencia
es solo operacional: se instalan sin intervención del administrador.

---

## Interfaz `PlatformApp`

Toda funcionalidad de negocio que quiera integrarse al platform implementa esta interfaz.

```java
package io.blocktics.platform.app;

/**
 * Contrato que toda app instalable debe implementar.
 * El AppRegistry descubre implementaciones de esta interfaz vía Spring beans
 * (bundled) o via PluginLoader (hot-deploy desde JAR externo).
 */
public interface PlatformApp {

    /**
     * Metadatos de la app: nombre técnico, versión, descripción legible.
     * El nombre técnico es el identificador único (ej: "cms", "blog", "catalog").
     */
    AppDescriptor descriptor();

    /**
     * Prefijos de URL que esta app declara.
     */
    List<RouteDefinition> routes();

    /**
     * Permisos que esta app expone al sistema de autorización.
     */
    List<Permission> permissions();

    /**
     * Ejecutado una sola vez cuando la app se instala por primera vez en un tenant.
     * Usar para: migraciones de schema propias, seeds de datos iniciales.
     */
    void onInstall(AppContext ctx);

    /**
     * Ejecutado cada vez que la app se habilita (arranque del sistema o habilitación manual).
     */
    void onEnable();

    /**
     * Ejecutado cuando la app se deshabilita.
     */
    void onDisable();

    /**
     * Entradas de navegación que esta app contribuye al panel de administración.
     * El layout Thymeleaf usa estas entradas para construir el menú lateral dinámico.
     */
    List<NavContribution> navigation();

    /**
     * Widgets/portlets que esta app inyecta en slots del layout de administración.
     * Cada widget es un endpoint HTMX que devuelve un fragmento HTML parcial.
     * El slot "dashboard.widgets" se renderiza en el dashboard principal.
     */
    default List<SlotContribution> widgets() {
        return List.of();
    }

    /**
     * Ejecutado cuando la app se desinstala de un tenant.
     * Usar para soft-delete de datos (los datos NO se eliminan — quedan archivados).
     * Si la app se reinstala después, los datos deben ser recuperables.
     */
    default void onUninstall(AppContext ctx) {
        // soft-delete — no-op por defecto
    }
}
```

### `AppDescriptor`

```java
public record AppDescriptor(
    String name,             // identificador técnico único, ej: "cms"
    String version,          // semver, ej: "1.0.0"
    String displayName,      // nombre legible, ej: "Content Management System"
    String description,      // descripción breve para el admin panel
    boolean bundled,         // true = se instala automáticamente en cada tenant nuevo
    String[] provides,       // categorías funcionales, ej: new String[]{"content-management"}
    String[] conflictsWith   // apps incompatibles por nombre, ej: new String[]{"app-headless-cms"}
) {
    /** App instalable con categorías vacías */
    public static AppDescriptor of(String name, String version, String displayName) {
        return new AppDescriptor(name, version, displayName, "", false,
                                 new String[]{}, new String[]{});
    }

    /** App bundled (instalada automáticamente en cada tenant) */
    public static AppDescriptor bundled(String name, String version, String displayName) {
        return new AppDescriptor(name, version, displayName, "", true,
                                 new String[]{}, new String[]{});
    }
}
```

### `SlotContribution`

```java
/**
 * Declara que esta app quiere inyectar un fragmento HTML en un slot del layout.
 * El fragmentEndpoint es un GET endpoint que devuelve HTML parcial (sin layout:decorate).
 * El layout lo carga lazy via HTMX: hx-get, hx-trigger="load", hx-swap="outerHTML".
 */
public record SlotContribution(
    String slotId,            // ej: "dashboard.widgets", "admin.sidebar.bottom"
    String fragmentEndpoint,  // GET endpoint, ej: "/admin/cms/widgets/stats"
    int order,                // orden dentro del slot (ascendente)
    String requiredPermission // null = visible para todos los autenticados
) {
    public static SlotContribution of(String slotId, String endpoint, int order) {
        return new SlotContribution(slotId, endpoint, order, null);
    }
    public static SlotContribution secured(String slotId, String endpoint, int order, String perm) {
        return new SlotContribution(slotId, endpoint, order, perm);
    }
}
```

**Slots predefinidos:**

| Slot ID | Ubicación |
|---------|-----------|
| `dashboard.widgets` | Dashboard principal — grid de stat cards |
| `admin.sidebar.bottom` | Sidebar admin — sección inferior |
| `user.profile.tabs` | Perfil de usuario — tabs extra |

### `RouteDefinition`

```java
public record RouteDefinition(
    String prefix,      // prefijo de URL que la app declara, ej: "/api/v1/content"
    boolean isPublic    // true = no requiere autenticación
) {
    public static RouteDefinition prefix(String prefix) {
        return new RouteDefinition(prefix, false);
    }

    public static RouteDefinition publicPrefix(String prefix) {
        return new RouteDefinition(prefix, true);
    }
}
```

### `NavContribution`

```java
/**
 * Entrada de navegación que una app contribuye al panel de administración.
 * El shell Vue 3 consulta las apps registradas al arrancar y construye el menú.
 */
public record NavContribution(
    String label,       // texto del menú, ej: "Contenido"
    String icon,        // nombre del icono, ej: "document-text"
    String routePath,   // ruta Vue, ej: "/admin/content"
    int order,          // orden de aparición en el menú (ascendente)
    String permission   // permiso requerido para ver esta entrada (null = siempre visible)
) {
    public static NavContribution of(String label, String icon, String routePath, int order) {
        return new NavContribution(label, icon, routePath, order, null);
    }

    public static NavContribution secured(String label, String icon, String routePath,
                                          int order, String permission) {
        return new NavContribution(label, icon, routePath, order, permission);
    }
}
```

### `AppContext` (en `onInstall`)

```java
public interface AppContext {
    TenantContext tenant();
    DataSource dataSource();       // datasource del tenant para migraciones
    AppConfig config();            // configuración de la app para este tenant
    ApplicationContext spring();   // acceso al contexto Spring si se necesita
}
```

### Ciclo de vida de una app

```
        INSTALL                ENABLE                DISABLE
           │                     │                      │
  ┌────────▼────────┐   ┌────────▼────────┐   ┌────────▼────────┐
  │  onInstall(ctx) │   │   onEnable()    │   │   onDisable()   │
  │  - migraciones  │   │  - registrar    │   │  - limpiar      │
  │  - seeds        │   │    beans dyn.   │   │    recursos     │
  │  - config init  │   │  - suscribir    │   │  - desregistrar │
  └────────┬────────┘   │    a eventos    │   │    beans dyn.   │
           │            └────────┬────────┘   └────────┬────────┘
     (una vez              (en cada             (explícito o
      por tenant)           arranque)            en apagado)
```

### Skeleton mínimo de implementación

```java
@Component
public class CmsApp implements PlatformApp {

    @Override
    public AppDescriptor descriptor() {
        return new AppDescriptor(
            "cms", "1.0.0", "Content Management System",
            "CMS headless: sites, pages, content, versioning",
            true,                                   // bundled — se instala en cada tenant
            new String[]{"content-management"},     // categoría funcional
            new String[]{}                          // sin conflictos declarados
        );
    }

    @Override
    public List<RouteDefinition> routes() {
        return List.of(
            RouteDefinition.prefix("/admin/cms"),
            RouteDefinition.publicPrefix("/p")      // viewer público de páginas
        );
    }

    @Override
    public List<Permission> permissions() {
        return List.of(
            Permission.of("cms:pages:read"),
            Permission.of("cms:pages:write"),
            Permission.of("cms:content:read"),
            Permission.of("cms:content:write")
        );
    }

    @Override
    public void onInstall(AppContext ctx) {
        Flyway.configure()
              .dataSource(ctx.dataSource())
              .locations("classpath:db/migration/cms")
              .table("flyway_cms_schema_history")
              .load()
              .migrate();
    }

    @Override public void onEnable()  {}
    @Override public void onDisable() {}

    @Override
    public List<NavContribution> navigation() {
        return List.of(
            NavContribution.secured("CMS", "document-text", "/admin/cms/pages", 20, "cms:pages:read")
        );
    }

    @Override
    public List<SlotContribution> widgets() {
        return List.of(
            SlotContribution.secured("dashboard.widgets", "/admin/cms/widgets/stats", 10, "cms:pages:read")
        );
    }

    @Override
    public void onUninstall(AppContext ctx) {
        // Soft-delete: archivar sites, pages y content sin eliminar los datos
    }
}
```

### Ciclo de vida completo (incluyendo uninstall)

```
        INSTALL          ENABLE           DISABLE          UNINSTALL
           │               │                │                  │
  ┌────────▼──────┐ ┌──────▼──────┐ ┌──────▼──────┐ ┌────────▼────────┐
  │ onInstall(ctx)│ │  onEnable() │ │ onDisable() │ │ onUninstall(ctx)│
  │ - migraciones │ │ - reg beans │ │ - limpiar   │ │ - soft-delete   │
  │ - seeds       │ │ - suscribir │ │   recursos  │ │   datos del     │
  └───────────────┘ └─────────────┘ └─────────────┘ │   tenant        │
                                                      └─────────────────┘
  (una vez/tenant)  (cada arranque)   (explícito)    (recuperable si
                                                       se reinstala)
```

---

## Interfaz `PlatformAPI`

Lo que las apps y módulos consumen del platform. Inyectada vía Spring (`@Autowired`).
**No acceder directamente a otros módulos internos**: usar solo esta interfaz.

```java
package io.blocktics.platform.api;

/**
 * API pública del platform. Estable — cambios son breaking.
 * Toda app debe depender de esta interfaz, no de implementaciones concretas.
 */
public interface PlatformAPI {

    /**
     * Usuario autenticado en el request actual.
     * Lanza IllegalStateException si se llama fuera de un request HTTP.
     */
    UserContext currentUser();

    /**
     * Contexto del tenant (instancia) del request actual.
     * Toda consulta a DB debe estar scoped a este tenant.
     */
    TenantContext currentTenant();

    /**
     * Verifica si el usuario actual tiene el permiso indicado.
     * @param permission formato "app:resource:action", ej: "cms:content:write"
     */
    boolean hasPermission(String permission);

    /**
     * Publica un evento de dominio al event bus interno.
     * Los suscriptores son notificados sincrónicamente en el mismo thread.
     */
    void publishEvent(DomainEvent event);

    /**
     * Obtiene un valor de configuración del tenant actual.
     * Las apps prefijan sus claves con su nombre: "cms.max-content-versions"
     */
    <T> T getConfig(String key, Class<T> type);
}
```

### `UserContext`

```java
public record UserContext(
    UUID id,
    String username,
    String email,
    Set<String> roles,
    UUID instanceId,
    UUID organizationId   // puede ser null
) {
    public boolean hasRole(String role) {
        return roles.contains(role);
    }
}
```

### `TenantContext`

```java
public record TenantContext(
    UUID instanceId,
    String instanceDomain,
    UUID organizationId   // puede ser null si no hay org activa
) {}
```

### `DomainEvent` (base para todos los eventos)

```java
public abstract class DomainEvent {
    private final UUID id = UUID.randomUUID();
    private final Instant occurredAt = Instant.now();
    private final UUID tenantId;

    protected DomainEvent(UUID tenantId) {
        this.tenantId = tenantId;
    }

    public UUID id()          { return id; }
    public Instant occurredAt() { return occurredAt; }
    public UUID tenantId()    { return tenantId; }
}
```

### Ejemplo de uso desde una app

```java
@Service
public class ContentService {

    private final PlatformAPI platform;
    private final ContentRepository contentRepo;

    public ContentService(PlatformAPI platform, ContentRepository contentRepo) {
        this.platform = platform;
        this.contentRepo = contentRepo;
    }

    public Content create(CreateContentRequest req) {
        // Siempre usar el tenant del request, nunca hardcodear
        TenantContext tenant = platform.currentTenant();

        if (!platform.hasPermission("cms:content:write")) {
            throw new ForbiddenException("Sin permiso para crear contenido");
        }

        Content content = new Content();
        content.setInstanceId(tenant.instanceId());
        content.setAuthorId(platform.currentUser().id());
        content.setTitle(req.title());
        content.setBody(req.body());

        Content saved = contentRepo.save(content);

        // Notificar al resto del platform
        platform.publishEvent(new ContentCreatedEvent(tenant.instanceId(), saved.getId()));

        return saved;
    }
}
```

---

## Módulo vs App — cuándo usar cuál

| Criterio | Módulo (`modules/`) | App (`apps/`) |
|----------|--------------------|--------------------|
| ¿Es infraestructura de plataforma? | ✅ Sí | ❌ No |
| ¿Puede deshabilitarse por tenant? | ❌ No (siempre activo) | ✅ Sí |
| ¿Tiene su propio schema de DB? | A veces | Normalmente sí |
| ¿Expone permisos al admin? | Solo de platform | Sí, sus propios permisos |
| ¿Implementa `PlatformApp`? | ❌ No | ✅ Sí |
| Ejemplos | auth, users, permisos, eventos | cms, blog, catalog, voting |

---

## Contrato del Event Bus

### Publicación

```java
// Desde cualquier módulo o app:
platform.publishEvent(new UserCreatedEvent(tenant.instanceId(), userId));

// O inyectando ApplicationEventPublisher directamente en módulos de platform:
@Autowired
ApplicationEventPublisher eventPublisher;
eventPublisher.publishEvent(new UserCreatedEvent(tenant, userId));
```

### Suscripción

```java
// En cualquier @Component o @Service:
@EventListener
public void onUserCreated(UserCreatedEvent event) {
    // inicializar workspace del usuario en cms
}

// Async (no bloquea el publicador):
@Async
@EventListener
public void onContentPublished(ContentPublishedEvent event) {
    searchIndexService.index(event.contentId());
}
```

### Convención de naming

```
<Módulo/App><Acción>Event

Ejemplos:
  UserCreatedEvent          (module-users)
  UserPasswordChangedEvent  (module-auth)
  SessionTerminatedEvent    (module-auth)
  ContentPublishedEvent     (app-cms)
  ContentArchivedEvent      (app-cms)
  AppInstalledEvent         (module-app-registry)
  AppEnabledEvent           (module-lifecycle)
```

### Regla fundamental

**Prohibido:** llamadas síncronas directas de una app a internos de otro módulo.

```java
// MAL — acoplamiento directo entre app y módulo interno
@Autowired UserRepository userRepo;  // en app-cms — PROHIBIDO

// BIEN — usar PlatformAPI
UserContext user = platform.currentUser();
```

---

## Versioning y estabilidad

| Interfaz | Estabilidad | Cambio rompe |
|----------|-------------|--------------|
| `PlatformAPI` | Estable | Todas las apps |
| `PlatformApp` | Estable | Todas las apps instaladas |
| `DomainEvent` base | Estable | Todos los suscriptores |
| APIs internas de módulos | Privadas | Solo el módulo mismo |

Cambios en `PlatformAPI` o `PlatformApp` requieren major version bump y migration guide.
Las APIs internas de módulos (`module-auth`, `module-users`, etc.) son privadas y pueden
cambiar sin avisar — las apps no deben depender de ellas directamente.
