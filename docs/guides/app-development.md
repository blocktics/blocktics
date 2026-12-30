# Guía de Desarrollo de Apps — BlockTics Platform

> **Prerequisitos:** Leer antes de empezar:
> - [docs/architecture/PLATFORM_CONTRACTS.md](../architecture/PLATFORM_CONTRACTS.md) — interfaces `PlatformApp` y `PlatformAPI`
> - [docs/business/DOMAIN_MODEL.md](../business/DOMAIN_MODEL.md) — jerarquía de entidades
> - [docs/business/BUSINESS_RULES.md](../business/BUSINESS_RULES.md) — reglas de negocio existentes

---

## Qué es una App en BlockTics

Una app es una funcionalidad de negocio instalable por tenant (instancia). Se diferencia
de un módulo de plataforma en que:

| | Módulo (`modules/`) | App (`apps/`) |
|---|----|----|
| Siempre activo | ✅ Sí | ❌ Depende del tenant |
| Instalable por tenant | ❌ No | ✅ Sí |
| Implementa `PlatformApp` | ❌ No | ✅ Sí |
| Tiene su propio schema de DB | A veces | Normalmente sí |
| Ejemplos | auth, users, permisos | cms, blog, catalog |

---

## Anatomía de una App

### Estructura de directorios — Backend

```
apps/app-<name>/
├── build.gradle.kts                 ← dependencias; se registra en settings.gradle.kts
└── src/main/java/io/blocktics/apps/<name>/
    ├── <Name>App.java               ← implementa PlatformApp (REQUERIDO)
    ├── <Name>Config.java            ← @Configuration de Spring
    ├── api/
    │   └── <Name>Controller.java   ← @RestController con los endpoints
    ├── service/
    │   └── <Name>Service.java      ← lógica de negocio
    ├── domain/
    │   ├── <Entity>.java            ← entidades JPA (si la app tiene tablas propias)
    │   └── <Entity>Repository.java ← Spring Data repository
    └── event/
        ├── <Name>CreatedEvent.java  ← eventos que publica la app
        └── <Name>EventListener.java ← eventos que consume la app
```

### Estructura de directorios — Frontend (Thymeleaf)

```
apps/app-<name>/src/main/resources/
├── templates/
│   └── <name>/
│       ├── list.html              ← vista principal (extiende layout/admin)
│       ├── detail.html
│       └── fragments/
│           ├── table.html         ← fragmento para hx-target (respuesta parcial)
│           └── form.html          ← fragmento de formulario
└── static/
    └── <name>/
        └── <name>.js             ← JS específico (solo si hace falta algo más que Alpine.js)
```

---

## Paso a paso: crear una nueva app

### Paso 1 — Implementar `PlatformApp`

Este es el punto de entrada de la app al platform:

```java
@Component
public class BlogApp implements PlatformApp {

    @Override
    public AppDescriptor descriptor() {
        return new AppDescriptor(
            "blog",                          // nombre técnico único
            "1.0.0",                         // versión semver
            "Blog",                          // nombre legible
            "Sistema de publicación",        // descripción
            false,                           // bundled
            new String[]{"blog-engine"},     // categoría funcional (replaceabilidad)
            new String[]{}                   // conflictos con otras apps
        );
    }

    @Override
    public List<RouteDefinition> routes() {
        return List.of(
            RouteDefinition.prefix("/api/v1/posts"),         // requiere auth
            RouteDefinition.publicPrefix("/api/v1/posts/published")  // público
        );
    }

    @Override
    public List<Permission> permissions() {
        return List.of(
            Permission.of("blog:posts:read"),
            Permission.of("blog:posts:write"),
            Permission.of("blog:posts:publish"),
            Permission.of("blog:settings:manage")
        );
    }

    @Override
    public void onInstall(AppContext ctx) {
        // Ejecutar migraciones Flyway propias de esta app
        Flyway.configure()
              .dataSource(ctx.dataSource())
              .locations("classpath:db/migration/blog")
              .table("blog_flyway_schema_history")  // tabla separada por app
              .load()
              .migrate();
    }

    @Override
    public void onEnable() {
        // Registrar beans dinámicos si se necesita
        // La mayoría de las apps dejan esto vacío
    }

    @Override
    public void onDisable() {
        // Limpiar recursos (conexiones, caches, etc.)
    }
}
```

### Paso 2 — Usar `PlatformAPI` en los servicios

Toda lógica de negocio debe acceder al contexto del usuario y tenant vía `PlatformAPI`:

```java
@Service
public class PostService {

    private final PlatformAPI platform;
    private final PostRepository postRepo;

    public PostService(PlatformAPI platform, PostRepository postRepo) {
        this.platform = platform;
        this.postRepo = postRepo;
    }

    public Post create(CreatePostRequest req) {
        // SIEMPRE obtener tenant del contexto del request
        TenantContext tenant = platform.currentTenant();
        UserContext author = platform.currentUser();

        // SIEMPRE verificar permisos antes de operar
        if (!platform.hasPermission("blog:posts:write")) {
            throw new ForbiddenException("Sin permiso para crear posts");
        }

        Post post = new Post();
        post.setInstanceId(tenant.instanceId());  // scoping por tenant
        post.setAuthorId(author.id());
        post.setTitle(req.title());
        post.setBody(req.body());
        post.setStatus(PostStatus.DRAFT);

        Post saved = postRepo.save(post);

        // Notificar al resto del platform vía eventos
        platform.publishEvent(new PostCreatedEvent(tenant.instanceId(), saved.getId()));

        return saved;
    }

    public List<Post> findAll() {
        // Toda consulta scoped por instance_id
        UUID instanceId = platform.currentTenant().instanceId();
        return postRepo.findByInstanceId(instanceId);
    }
}
```

### Paso 3 — Controller: admin views + API REST

Una app tiene dos tipos de controllers. El admin controller retorna vistas Thymeleaf;
el API controller retorna JSON para clientes externos (headless).

**Admin controller (Thymeleaf):**
```java
@Controller
@RequestMapping("/admin/blog")
public class BlogAdminController {

    private final PostService postService;

    public BlogAdminController(PostService postService) {
        this.postService = postService;
    }

    @GetMapping("/posts")
    public String list(Model model) {
        model.addAttribute("posts", postService.findAll());
        return "blog/list";  // resuelve a templates/blog/list.html
    }

    // Fragmento para HTMX (hx-get="/admin/blog/posts/table")
    @GetMapping("/posts/table")
    public String table(@RequestParam(required = false) String status, Model model) {
        model.addAttribute("posts", postService.findByStatus(status));
        return "blog/fragments/table :: rows";  // solo el fragmento
    }

    @PostMapping("/posts")
    public String create(@Valid CreatePostRequest req) {
        postService.create(req);
        return "redirect:/admin/blog/posts";
    }
}
```

**API controller (JSON para headless):**
```java
@RestController
@RequestMapping("/api/v1/posts")
public class PostApiController {

    private final PostService postService;

    @GetMapping
    public List<PostDto> list() {
        return postService.findAll().stream().map(PostDto::from).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PostDto create(@RequestBody @Valid CreatePostRequest req) {
        return PostDto.from(postService.create(req));
    }
}
```

### Paso 4 — Publicar y suscribirse a eventos

**Publicar un evento:**

```java
// Definir el evento (hereda de DomainEvent)
public class PostPublishedEvent extends DomainEvent {
    private final UUID postId;

    public PostPublishedEvent(UUID tenantId, UUID postId) {
        super(tenantId);
        this.postId = postId;
    }

    public UUID postId() { return postId; }
}

// Publicar desde el service
platform.publishEvent(new PostPublishedEvent(tenant.instanceId(), post.getId()));
```

**Suscribirse a eventos de la plataforma:**

```java
@Component
public class BlogEventListener {

    private final PostRepository postRepo;

    @EventListener
    public void onUserDeleted(UserDeletedEvent event) {
        // Marcar como anónimos los posts del usuario eliminado
        postRepo.anonymizeByAuthor(event.userId(), event.tenantId());
    }

    @Async
    @EventListener
    public void onPostPublished(PostPublishedEvent event) {
        // Indexar en OpenSearch de forma asíncrona
        searchService.index(event.postId());
    }
}
```

### Paso 5 — Migraciones de schema propias

Cada app gestiona su propio schema con Flyway. Los scripts van en:

```
apps/app-<name>/src/main/resources/db/migration/<name>/
├── V1__Initial_schema.sql
├── V2__Add_tags_column.sql
└── ...
```

El archivo de migración inicial:

```sql
-- V1__Initial_schema.sql
CREATE TABLE blog_posts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID NOT NULL REFERENCES instances(id),
    author_id UUID NOT NULL,
    title VARCHAR(500) NOT NULL,
    slug VARCHAR(500),
    body TEXT NOT NULL,
    status VARCHAR(50) NOT NULL DEFAULT 'DRAFT',
    published_at TIMESTAMP,
    word_count INTEGER,
    reading_time_minutes INTEGER,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX idx_blog_posts_instance ON blog_posts(instance_id);
CREATE INDEX idx_blog_posts_author ON blog_posts(author_id);
CREATE INDEX idx_blog_posts_status ON blog_posts(instance_id, status);
CREATE UNIQUE INDEX idx_blog_posts_slug ON blog_posts(instance_id, slug);
```

---

## Frontend — templates Thymeleaf de la app

### Vista principal (`templates/blog/list.html`)

```html
<!DOCTYPE html>
<html th:replace="~{layout/admin :: layout(~{::section})}">
<section>

  <div class="page-header">
    <h1>Posts</h1>
    <a href="/admin/blog/posts/new" class="btn btn-primary">Nuevo post</a>
  </div>

  <!-- Filtro — recarga solo la tabla via HTMX -->
  <select hx-get="/admin/blog/posts/table"
          hx-target="#posts-table"
          hx-trigger="change"
          name="status">
    <option value="">Todos</option>
    <option value="DRAFT">Borradores</option>
    <option value="PUBLISHED">Publicados</option>
  </select>

  <!-- La tabla se carga inicialmente y se actualiza con HTMX -->
  <tbody id="posts-table"
         hx-get="/admin/blog/posts/table"
         hx-trigger="load">
    <!-- HTMX reemplaza este contenido con el fragmento -->
  </tbody>

</section>
</html>
```

### Fragmento de tabla (`templates/blog/fragments/table.html`)

```html
<!-- Este template responde solo al fragmento hx-target="#posts-table" -->
<tbody th:fragment="rows">
  <tr th:each="post : ${posts}">
    <td th:text="${post.title}"></td>
    <td th:text="${post.status}"></td>
    <td>
      <a th:href="@{/admin/blog/posts/{id}(id=${post.id})}">Editar</a>
    </td>
  </tr>
</tbody>
```

### NavContribution en `BlogApp.java`

```java
@Override
public List<NavContribution> navigation() {
    return List.of(
        NavContribution.secured("Blog", "pencil-square", "/admin/blog/posts", 30, "blog:posts:read")
    );
}
```

---

## Testing

```java
@SpringBootTest
@Import({PlatformTestConfig.class})  // provee PlatformAPI mock con tenant/user de prueba
class PostServiceTest {

    @Autowired
    PostService postService;

    @Test
    void create_requires_write_permission() {
        // PlatformTestConfig.withRole("VIEWER") configura un usuario sin permiso
        PlatformTestConfig.withRole("VIEWER");

        assertThrows(ForbiddenException.class, () ->
            postService.create(new CreatePostRequest("Título", "Cuerpo"))
        );
    }

    @Test
    void create_scopes_to_current_tenant() {
        UUID tenantId = PlatformTestConfig.currentTenantId();
        Post post = postService.create(new CreatePostRequest("Título", "Cuerpo"));
        assertEquals(tenantId, post.getInstanceId());
    }
}
```

---

## Errores comunes

**❌ @Autowired directo de beans de otro módulo:**
```java
// MAL — acoplamiento a internos de module-users
@Autowired
UserRepository userRepo;  // en app-blog

// BIEN — usar PlatformAPI
UserContext user = platform.currentUser();
```

**❌ Hardcodear instance_id:**
```java
// MAL
UUID instanceId = UUID.fromString("550e8400-e29b-41d4-a716-446655440000");

// BIEN
UUID instanceId = platform.currentTenant().instanceId();
```

**❌ No verificar permisos:**
```java
// MAL — sin verificación
public void deletePost(UUID postId) {
    postRepo.deleteById(postId);
}

// BIEN
public void deletePost(UUID postId) {
    if (!platform.hasPermission("blog:posts:write")) {
        throw new ForbiddenException("Sin permiso para eliminar");
    }
    postRepo.deleteById(postId);
}
```

**❌ Saltar el scope de tenant en consultas:**
```java
// MAL — devuelve posts de TODOS los tenants
List<Post> posts = postRepo.findAll();

// BIEN
List<Post> posts = postRepo.findByInstanceId(platform.currentTenant().instanceId());
```

---

---

## Paso 6 — Contribuir widgets al dashboard (Slots/Portlets)

Las apps pueden inyectar UI en "slots" del layout de administración. El slot más usado es `dashboard.widgets` — un grid de stat cards en el dashboard principal.

El grid tiene 3 columnas en escritorio y el fragmento reemplaza a su marcador: para ocupar dos, la raíz del widget lleva `sm:col-span-2`. El endpoint debe exigir **el mismo permiso** que declara el `SlotContribution`; si responde 403 o 404 la tarjeta se retira, y con cualquier otro error muestra «Reintentar».

### Registrar el widget en `BlogApp.java`

```java
@Override
public List<SlotContribution> widgets() {
    return List.of(
        SlotContribution.secured(
            "dashboard.widgets",
            "/admin/blog/widgets/stats",
            30,                    // orden en el grid
            "blog:posts:read"      // permiso requerido
        )
    );
}
```

### Crear el endpoint del widget

```java
@Controller
@RequestMapping("/admin/blog/widgets")
@PreAuthorize("isAuthenticated()")
public class BlogWidgetController {

    private final PostRepository postRepo;
    private final PlatformAPI platformAPI;

    @GetMapping("/stats")
    public String stats(Model model) {
        try {
            UUID instanceId = platformAPI.currentTenant().instanceId();
            model.addAttribute("publishedCount", postRepo.countByInstanceIdAndStatus(instanceId, PostStatus.PUBLISHED));
            model.addAttribute("draftCount", postRepo.countByInstanceIdAndStatus(instanceId, PostStatus.DRAFT));
        } catch (Exception e) {
            model.addAttribute("publishedCount", 0L);
            model.addAttribute("draftCount", 0L);
        }
        return "blog/widgets/stats";  // NO usa layout:decorate
    }
}
```

### Crear el template fragment

**Regla crítica:** el template del widget NO debe tener `layout:decorate`. Es HTML parcial puro.

```html
<!-- templates/blog/widgets/stats.html -->
<!DOCTYPE html>
<html xmlns:th="http://www.thymeleaf.org">
<body>
<div class="bg-white rounded-xl border border-gray-200 p-5">
    <div class="flex items-center justify-between mb-3">
        <span class="text-sm font-medium text-gray-500">Blog</span>
    </div>
    <p class="text-2xl font-bold text-gray-900" th:text="${publishedCount}">0</p>
    <p class="text-xs text-gray-400 mt-1">
        <span class="font-medium" th:text="${draftCount}">0</span> borradores ·
        <a th:href="@{/admin/blog/posts}" class="text-blue-600 hover:underline">Ver posts</a>
    </p>
</div>
</body>
</html>
```

---

## Paso 7 — Hot-deploy como JAR externo

Los plugins nuevos se cargan con PF4J y necesitan `META-INF/blocktics/plugin.json`: sigue el [estándar de plugins](./PLUGIN_STANDARD.md).
El build raíz ya escribe en cada JAR la marca `Spring-Boot-Version`, sin la que el core lo rechaza.

```bash
./gradlew :apps:app-blog:jar
cp apps/app-blog/build/libs/app-blog-*.jar plugins/enabled/
# O súbelo desde el panel: /admin/lifecycle → "Subir App (.jar)", revisa lo que pide y confirma
```

---

## Ver también

- [Referencia completa de PlatformApp / PlatformAPI](../architecture/PLATFORM_CONTRACTS.md)
- [app-cms](../../apps/app-cms/) — primera app implementada, usar como referencia real
- [Reglas de negocio](../business/BUSINESS_RULES.md) — respetar reglas existentes al crear nueva app
- [ADR-0049](../architecture/adr/0049-modular-monolith-core-orchestrator.md) — decisión arquitectónica de fondo
