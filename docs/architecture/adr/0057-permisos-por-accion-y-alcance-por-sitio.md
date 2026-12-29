# ADR-0057 — Permisos por acción declarados por los módulos, con alcance por sitio

**Estado:** Aceptado
**Fecha:** 2026-12-15

## Contexto

BlockTics ya tiene roles, permisos, un gestor de roles (`module-permissions`) y roles de sitio. Pero hoy el sistema de permisos casi no decide nada:

- **Los permisos no llegan a la sesión.** `User.getAuthorities()` solo entrega `ROLE_<nombre>` e `INSTANCE_<id>`. Los permisos que el gestor asigna a un rol se guardan, pero ninguna verificación los ve. Un rol personalizado con `cms:pages:write` no puede editar páginas.
- **Casi todo se verifica por rol fijo.** Hay 72 verificaciones con `hasRole`/`hasAnyRole` y 14 con `hasAuthority`. Estas 14 casi siempre van junto a un `hasAnyRole('ADMIN', …)`, que es lo que de verdad da el acceso.
- **Los módulos no tienen forma de declarar sus acciones.** Los permisos se siembran con SQL (`cms:*`, `user:*`, `instance:*`) y hay nombres duplicados (`content:read` y `cms:content:read`). Objetos dinámicos, flujos y tableros no tienen permisos propios. `workflows:manage` se verifica, pero no existe en la tabla.
- **Los roles de sitio se guardan pero no se aplican.** `SITE_ADMIN`, `SITE_EDITOR` y `SITE_MEMBER` se asignan en `user_site_roles` desde el formulario de usuario, pero ninguna verificación, consulta ni selector de sitio los consulta.
- **Las páginas privadas solo piden sesión.** `CmsPageViewController` deja ver una página con `isPublic = false` a cualquier usuario autenticado. Los flujos `AUTHENTICATED` y `GET /api/v1/objects/{code}` siguen el mismo criterio.
- **La gestión operativa exige ADMIN completo.** `ObjectAdminController` y `DashboardAdminController` están fijados a `ADMIN`/`SUPER_ADMIN`. Para que alguien de un negocio gestione pedidos hay que darle también usuarios, roles, estructuras y CSS (y MFA obligatorio, RULE-AUTH-003).

El caso que lo dispara es un grupo multimarca (un workspace con un portal y tres marcas). El negocio necesita personas que vean tableros y gestionen pedidos y productos, en todas las marcas o solo en una, sin acceso a las herramientas de BlockTics. Esas personas no son administradores de la plataforma.

## Decisión

### 1. Dos tipos de usuario y quién gestiona qué

| | Administrador de BlockTics | Usuario de negocio |
|---|---|---|
| Quién | SUPER_ADMIN y ADMIN de la instancia | Personal del cliente (p. ej. "Gerencia", "Encargado de tienda") |
| Dónde trabaja | Panel de BlockTics (`/admin/**`) | Páginas privadas de los sitios |
| Roles y permisos | Los define y los asigna | Solo los recibe |

El gestor de roles y permisos es una herramienta del administrador de BlockTics. **El negocio no ve permisos ni arma roles.** Que un usuario de negocio pueda invitar a otros queda fuera de este ADR (ver Pendientes).

### 2. Nombres de permisos

Formato: `módulo:recurso:acción`, en minúsculas, separado por dos puntos. Se mantiene el estilo actual (`cms:pages:write`, `cms:templates:read`).

- Acciones habituales: `read`, `create`, `update`, `delete`, `publish`, `manage`. `manage` significa configurar el recurso, no operar sus datos.
- Los permisos sin módulo (`content:*`, `pages:*`, `components:*`, `sites:manage`) quedan **obsoletos**. Una migración los mapea a su equivalente `cms:*` en los roles que los tengan y los marca como obsoletos.
- Se admite el comodín `*` solo al **asignar** permisos a un rol (`objects:pedido:*`), nunca al verificar.

### 3. Cada módulo declara sus permisos (SDK)

Nuevo contrato en `blocktics-sdk`:

```java
public interface PermissionContribution {
    List<PermissionDefinition> permissions();
}

public record PermissionDefinition(
    String name,          // "dashboards:boards:view"
    String group,         // "Tableros" — agrupa en el gestor
    String label,         // "Ver tableros"
    String description,
    Set<PermissionScope> scopes  // INSTANCE, SITE o ambos
) {}
```

- Cualquier módulo o app aporta uno o más beans `PermissionContribution`.
- `PermissionRegistry` (en `module-permissions`) sincroniza al arrancar: crea los que faltan y actualiza etiqueta, grupo y descripción. **Nunca borra**: un permiso que ya nadie declara se marca obsoleto y deja de ofrecerse en el gestor.
- La tabla `permissions` gana `module`, `label`, `group_name`, `scopes`, `origin` (`declared`, `dynamic`, `legacy`) y `deprecated`.
- Las migraciones SQL dejan de sembrar permisos de módulos.

### 4. Permisos dinámicos por objeto, flujo y tablero

Lo que el usuario crea en la instancia también genera permisos, porque "gestionar pedidos" y "editar productos" son acciones distintas:

| Recurso | Permisos | Cuándo se crean |
|---|---|---|
| Objeto dinámico `{code}` | `objects:{code}:read`, `create`, `update`, `delete` | Al publicar la definición |
| Flujo `{slug}` | `workflows:{slug}:run` | Al publicar el flujo |
| Tablero `{code}` | `dashboards:{code}:view` | Al guardar el tablero |

Además, permisos fijos de configuración: `objects:definitions:manage`, `workflows:definitions:manage` y `dashboards:boards:manage`.

- Los permisos dinámicos se crean por instancia (`instance_id` en `permissions`, nulo para los declarados).
- Al borrar el recurso, sus permisos se marcan obsoletos, no se borran, para no romper roles.
- La política de acceso de un flujo (`settingsJson.accessPolicy`) acepta `PERMISSION:<nombre>` además de `PUBLIC`, `AUTHENTICATED` y `ROLE:<nombre>`. `ROLE:` queda solo por compatibilidad.

### 5. Una sola forma de verificar: `AccessService`

Nueva interfaz en el SDK, expuesta por `PlatformAPI`:

```java
public interface AccessService {
    boolean can(String permission);               // sitio activo, o instancia si no hay
    boolean can(String permission, UUID siteId);
    Set<UUID> sitesWhere(String permission);      // sitios donde el usuario lo tiene
}
```

Reglas de resolución:

1. `SUPER_ADMIN` puede todo.
2. `ADMIN` de la instancia puede todo dentro de su instancia (comodín implícito). Así la migración no cambia lo que un administrador puede hacer hoy.
3. Los **roles globales** de un usuario dan sus permisos en todos los sitios de la instancia.
4. Los **roles de sitio** (`user_site_roles`) dan sus permisos solo en ese sitio.
5. Un permiso declarado solo con alcance `INSTANCE` no se puede obtener desde un rol de sitio.

Implementación:

- Los permisos de los roles globales entran a la sesión como autoridades con su nombre tal cual. Los roles de sitio se resuelven por petición con caché por usuario.
- Al cambiar un rol, sus permisos o las asignaciones de un usuario se publica `AccessChangedEvent`. La caché se invalida y la sesión se recalcula en la siguiente petición, sin volver a iniciar sesión.
- En controladores: `@PreAuthorize("@access.can('objects:pedido:update')")`. Para permisos dinámicos, `@access.canObject(#code, 'update')`.
- En plantillas Thymeleaf: `${@access.can('dashboards:resumen-marcas:view')}`, para ocultar acciones que el usuario no puede ejecutar. Ocultar no reemplaza verificar en el servidor.

### 6. El sitio forma parte de cada verificación

- **Selector de sitio del shell:** muestra solo los sitios donde el usuario tiene algún permiso.
- **Consultas de objetos y tableros:** sin `siteId` explícito, filtran por `sitesWhere(<permiso de lectura>)`. Por ejemplo, `object-list` con `allSites: true` muestra solo las marcas que el usuario puede ver. Un tablero de alcance global agrupa solo esos sitios.
- **Escritura:** crear o editar un registro exige el permiso en el sitio del registro, no en el sitio activo.

### 7. Páginas privadas y componentes

- La página gana `accessPermission` (columna `access_permission`). Una página privada:
  - sin `accessPermission`: cualquier usuario autenticado de la instancia, como hoy. El editor de páginas muestra un aviso para completar el campo;
  - con `accessPermission`: se exige el permiso en el sitio de la página; si falta, 403 con una página amable, no la redirección a `/login`.
- El menú de navegación omite las páginas a las que el usuario no tiene acceso.
- Los widgets de datos (`object-list`, `object-detail`, `workflow-embed` y el futuro `dashboard`) verifican su propio permiso además del de la página. Sin permiso no renderizan datos y muestran un mensaje neutro.
- `/api/v1/objects/{code}` exige `objects:{code}:read|create|update|delete` según el método, en el sitio del registro.

### 8. El gestor de roles (panel de BlockTics)

Se amplía "Roles y Permisos" de `module-permissions`:

- Muestra los permisos agrupados por módulo y grupo, con `label` y descripción, no con el nombre técnico.
- Separa roles globales y roles de sitio (ya existe la pestaña). Un rol de sitio solo ofrece permisos con alcance `SITE`.
- En la ficha de usuario se ve el **acceso efectivo**: qué puede hacer y en qué sitios, sumando roles globales y de sitio.
- Las reglas actuales de `RoleAccess` (nivel, solo conceder lo que uno tiene) se mantienen.

Los workspaces pueden traer roles ya hechos en `roles.json` del initializer:

```json
[
  {
    "name": "ENCARGADO_TIENDA",
    "label": "Encargado de tienda",
    "scope": "site",
    "level": 30,
    "permissions": ["objects:pedido:*", "objects:producto:*", "workflows:gestionar-pedido:run",
                    "dashboards:mi-marca:view"]
  }
]
```

El initializer crea el rol si falta y, si existe, solo agrega permisos (no quita los que el administrador haya sumado). Los permisos dinámicos que nombra deben existir antes: `roles.json` corre después de objetos, flujos y tableros.

### 9. Regla para módulos y apps nuevos

Un módulo, app o widget no está terminado si:

1. no declara sus permisos con `PermissionContribution` (o, si son dinámicos, no los registra al crear el recurso);
2. sus controladores, endpoints o acciones de widget no verifican con `AccessService`;
3. sus consultas no respetan el sitio cuando los datos son por sitio.

`hasRole`/`hasAnyRole` solo se permite en áreas de plataforma: instancias, migraciones del sistema y el propio gestor de roles. Un test de arquitectura (ArchUnit) falla si aparecen fuera de una lista permitida.

### 10. Orden de implementación

| Fase | Alcance | Cambia el comportamiento |
|---|---|---|
| 1 ✅ | SDK (`PermissionContribution`, `AccessService`), `PermissionRegistry`, permisos en la sesión, `AccessChangedEvent`, limpieza de permisos sin módulo | No para ADMIN, que conserva el comodín. Sí para roles con permisos: sus `hasAuthority` empiezan a cumplirse |
| 2 ✅ | Objetos, flujos y tableros: permisos dinámicos, `PERMISSION:` en flujos, controladores y API con `AccessService`, filtro por sitio | Sí, para roles que no son ADMIN |
| 3 ✅ | Páginas privadas con `accessPermission`, widgets de datos, selector de sitio y menú | Sí |
| 4 ✅ | Resto del CMS, usuarios e instancias; ficha de acceso efectivo; `roles.json`; test ArchUnit | Sí |

### 11. Fase 1 (2026-12-15)

- **SDK** (`io.blocktics.platform.security`): `PermissionDefinition` (valida el nombre; fábricas `instance(...)` y `site(...)`), `PermissionScope`, `PermissionContribution` y `AccessService`. `io.blocktics.platform.event.AccessChangedEvent`.
- **Migración V42:** columnas `module`, `label`, `group_name`, `scopes`, `origin`, `deprecated` e `instance_id` en `permissions`; el nombre pasa a ser único entre permisos de plataforma y dentro de cada instancia. Los roles con `content:*`, `pages:*`, `components:*` o `sites:manage` reciben su equivalente `cms:*` y esos permisos quedan obsoletos.
- **`PermissionRegistry`** (`module-permissions`) sincroniza al arrancar las contribuciones y, por compatibilidad, los nombres de `PlatformApp.permissions()` que ninguna contribución declara (con el nombre de la app como grupo). Declaran sus permisos: `PlatformPermissions` (usuarios, instancias, sistema), `CmsPermissions` y `WorkflowPermissions`. Los roles del sistema SUPER_ADMIN y ADMIN reciben cada permiso declarado, para que un ADMIN pueda darlos a otros roles. Al adoptar una fila heredada del SQL, su descripción (que repetía la etiqueta) se reemplaza.
- **Sesión:** `UserAccessLoader` carga los permisos de los roles globales al iniciar sesión (formulario y JWT); `User.getAuthorities()` los entrega junto a `ROLE_*`. `AccessRefreshFilter` (cadena del panel) recalcula la sesión cuando `AccessVersion` cambió; si el usuario ya no está activo, cierra la autenticación.
- **`AccessServiceImpl`** (bean `access`) resuelve roles globales, roles de sitio con caché por usuario e instancia, y el sitio activo de la sesión. `PlatformAPI.hasPermission` delega en él.
- **Eventos:** `PermissionFacade` publica `AccessChangedEvent` al crear, editar o borrar un rol; `UserManagementService`, al cambiar roles, estado o asignaciones de sitio de un usuario o al borrarlo. Se aplican al confirmar la transacción.
- **Gestor:** los permisos se agrupan por el grupo declarado y muestran su etiqueta, el nombre técnico y las marcas "por sitio" y "obsoleto". Un rol de sitio solo ofrece permisos con alcance SITE. Los obsoletos no se ofrecen, pero un rol que ya los tiene los conserva al guardar.
- **Límite conocido:** `AccessVersion` y la caché de roles de sitio viven en memoria. Con varias réplicas, un cambio se ve al instante solo en la réplica que lo hizo; en las demás, en la siguiente comprobación periódica: desde el 2026-12-16 cada sesión vuelve a leer su usuario cada 60 s como máximo, así que un usuario borrado, desactivado o bloqueado fuera de la aplicación (SQL, otra réplica, un respaldo restaurado) pierde la sesión en ese plazo. Mover el contador a Redis lo haría inmediato.

### 12. Fase 2 (2026-12-15)

- **SDK:** `DynamicPermissionSource` (permisos de los recursos de una instancia), `DynamicPermissionsChangedEvent` y `PermissionNames` (constantes y armado de `objects:{código}:{acción}`, `workflows:{slug}:run` y `dashboards:{código}:view`).
- **Registro:** al arrancar sincroniza los permisos dinámicos de cada instancia y vuelve a hacerlo cuando un módulo publica `DynamicPermissionsChangedEvent` (al confirmar, en transacción propia). Se guardan con `origin = dynamic` e `instance_id`. Lo que una fuente deja de dar queda obsoleto.
- **Fuentes:**
  - `ObjectPermissionSource` (`module-objects`): por cada objeto publicado, `read`, `create`, `update` y `delete`. Por cada tablero, `view`. Un objeto "por sitio" y un tablero de alcance sitio dan permisos con alcance SITE; los demás, solo INSTANCE.
  - `WorkflowPermissionSource` (`app-workflows`): `workflows:{slug}:run` por flujo publicado, con alcance SITE.
- **Eventos:** se publican al publicar o editar un objeto publicado, al guardar o borrar un tablero (también desde el initializer) y al crear, editar o borrar un flujo.
- **Permisos fijos:** `objects:definitions:manage` y `dashboards:boards:manage` (`ObjectPermissions`). Para flujos se mantiene `workflows:manage`, declarado en la fase 1, en lugar de `workflows:definitions:manage`.
- **Compatibilidad:** antes, la API de objetos dejaba leer a cualquier sesión y escribir a EDITOR. Al nacer el permiso de un objeto, el registro lo da a los roles globales EDITOR (`read`, `create`, `update`) y VIEWER (`read`). Solo ocurre en ese momento: si un administrador lo quita, no vuelve.
- **Reservados:** `system:admin` e `instance:delete` son solo de SUPER_ADMIN (`PermissionNames.SUPER_ADMIN_ONLY`). El comodín de ADMIN no los incluye, el registro no se los da al rol ADMIN (y se los quita si los tenía) y un ADMIN no puede darlos. A cambio, un ADMIN puede dar cualquier otro permiso visible en su instancia, dinámicos incluidos.
- **Objetos** (`ObjectAdminController`, `ObjectApiController`):
  - configurar definiciones pide `objects:definitions:manage`;
  - cada acción sobre registros pide su permiso en el sitio del registro;
  - mover un registro a otro sitio pide `update` también en el destino;
  - si no puede ver el sitio activo, la lista muestra el primer sitio donde sí puede;
  - la lista oculta crear, eliminar, cambios rápidos y "Configurar vista" a quien no puede usarlos;
  - la API pide `siteId` a quien tiene el permiso solo en algunos sitios.
- **Tableros:** configurarlos pide `dashboards:boards:manage`. Verlos pide `dashboards:{código}:view`, en el sitio activo para los de alcance sitio y en un rol global para los globales. Las entradas del menú "Gestión del Sitio" (tableros y objetos con `menu`) se muestran según estos permisos y no solo a administradores.
- **Flujos:**
  - `accessPolicy` acepta `PERMISSION` (el permiso propio del flujo) y `PERMISSION:<nombre>`, mirados en el sitio donde corre el flujo;
  - el panel de flujos pide `workflows:manage`;
  - ver envíos pide `workflows:submissions:read`;
  - decidir aprobaciones pide `workflows:approve`.
- **Panel (`/admin/**`):** entra quien tiene un rol de equipo (SUPER_ADMIN, ADMIN, EDITOR, VIEWER) o algún permiso en un rol global (`PanelAccess`). Quien solo tiene roles de sitio no entra; trabaja en las páginas privadas (fase 3).
  - Antes de abrir el panel se revisaron sus controladores: todos tienen `@PreAuthorize` propio salvo el inicio (`AdminController`).
  - Quien entra solo por permisos ve un inicio reducido con sus accesos, sin los contadores globales.
  - El selector de sitio queda abierto a cualquiera que haya entrado al panel; el sitio se sigue validando contra la instancia.

### 13. Fase 3 (2026-12-15)

- **Páginas:** columna `pages.access_permission` (V43), editable en el formulario de la página (solo si es privada) y en `pages.json` (`accessPermission`). El initializer la completa en páginas ya creadas si no tienen una.
  - Una página privada con permiso lo exige en su sitio. Sin él, 403 con una página amable que lleva a `/inicio`.
  - El menú (árbol de páginas y menús personalizados en el área privada) omite las páginas a las que no tiene acceso, y la portada privada elige una a la que sí lo tiene.
  - Las privadas sin permiso siguen abiertas a cualquier sesión; el formulario lo advierte.
- **Widgets** (`object-list`, `object-detail`) en páginas privadas:
  - exigen `objects:{código}:read` en el sitio de la página; sin él muestran "No tienes acceso a esta información";
  - con `allSites`, quien tiene el permiso en un rol global ve todos los sitios. Quien lo tiene solo en algunos ve el primero de ellos;
  - sin `create` o `update` se quitan del config los flujos de crear y de acción por registro antes de armar las filas: no queda ni el botón ni el enlace.
  En páginas públicas no cambia nada: lo que la página publica es público por decisión de quien la editó. Sin `AccessService` (pruebas unitarias) se renderiza como antes.
- **Flujos:** con política `PERMISSION`, si el flujo precarga un registro, el permiso se mira en el sitio de ese registro (no en el del flujo ni en el de la página). El encargado de una marca gestiona sus pedidos aunque el flujo esté en el portal, y no los de otra marca cambiando la URL.
- **Panel:** los accesos a Páginas Públicas/Privadas, "Ir a Sitios" y "Administrar todos los sitios" solo se muestran a los roles de equipo, que son quienes pueden abrir esas pantallas.
- **Después de iniciar sesión** se va a `/inicio` (`HomeRedirectController`):
  - quien entra al panel, a `/admin/dashboard`;
  - quien solo tiene roles de sitio, a `/private/{sitio}` (el primero por nombre);
  - los demás, a la portada.
- **Widget «Tablero»** (`dashboard`, aportado por module-objects con el SPI `PageWidgetProvider`; config `dashboardCode`):
  - exige `dashboards:{código}:view`: un tablero global, con rol global; uno por sitio, en el sitio de la página;
  - sin permiso o sin sesión muestra un aviso y no calcula nada;
  - dibuja los bloques con el mismo fragmento que el panel (`dashboards/fragments/grid`), sin botones de edición ni enlaces a los registros (llevarían al panel).

### 14. Fase 4 (2026-12-15)

- **CMS:** todas las pantallas y la API pasan de `hasAnyRole(...)` a `@access.can(...)` por acción:
  - páginas y contenido: ver / editar / publicar / eliminar;
  - multimedia, menús, apariencia y sitios: ver la lista o configurarlos;
  - estructuras, plantillas y componentes: ver / editar / eliminar.
  Permisos nuevos: `cms:pages:delete`, `cms:content:delete`, `cms:media:manage`, `cms:sites:read`, `cms:structures:delete`, `cms:templates:delete`, `cms:page-templates:write` y `cms:components:delete`. Las entradas del menú lateral piden el mismo permiso que la pantalla.
- **V44:** EDITOR y VIEWER reciben los permisos equivalentes a lo que abrían por rol, para que no pierdan nada. Si faltan, crea las filas, así funciona también en instalaciones nuevas.
  - EDITOR: sitios (ver), menús, multimedia, estructuras y plantillas (ver y editar), componentes (editar);
  - VIEWER: sitios (ver).
  Eliminar sigue siendo solo de ADMIN.
- **Menú lateral:** `NavContributionAdvice` decide con `AccessService`, que cuenta los roles de sitio. Usuarios por `user:read`.
- **Usuarios:** un permiso por acción (`user:read|create|update|delete`). Quien no es ADMIN:
  - solo concede roles de los que tiene cada permiso: un rol global, con un rol global; un rol de sitio, en ese sitio;
  - nunca concede ADMIN ni SUPER_ADMIN;
  - solo modifica, desactiva o elimina usuarios cuyos roles globales podría conceder, así no toca a nadie con más acceso.
- **Ficha de acceso efectivo:** en la ficha del usuario, una tabla con qué puede hacer, dónde y por qué rol.
  - La da `EffectiveAccessQuery` (SDK), que implementa module-permissions con las mismas reglas que `AccessService`.
  - module-users no lee los repositorios de permisos.
- **`roles.json`:** `RoleProvisioningAPI` (SDK), que implementa module-permissions; el initializer lo llama después de los tableros.
  - Crea el rol o solo le agrega permisos. Acepta `módulo:recurso:*`.
  - Un rol de sitio solo recibe permisos con alcance SITE. Nunca da los reservados a SUPER_ADMIN, no acepta nombres de roles del sistema y limita el nivel a 70.
  - Antes de asignar, sincroniza dentro de la misma transacción los permisos declarados (en una instalación nueva el initializer corre antes que el registro) y los dinámicos (los objetos y flujos recién creados aún no tienen los suyos).
- **Regla §9 como test:** `RoleChecksOnlyInPlatformAreasTest` (core) recorre los controladores y las plantillas y falla si aparece `hasRole`/`hasAnyRole` fuera de la lista de plataforma: instancias, apps y ciclo de vida, gestor de roles, cambio de instancia y estadísticas de seguridad. Es un test de JUnit en vez de ArchUnit, para no sumar una dependencia; cubre también las plantillas.

### 15. Registros de otros sitios que nombran a este (2026-12-16)

El caso: en ese grupo un pedido se guarda en el sitio donde se hizo, pero puede traer productos de otra marca (modo mixto). El encargado de esa otra marca tiene que verlo para prepararlo, aunque su rol sea de sitio.

- **`object-list`** acepta `siteItemField` (`lista.campo`, p. ej. `items.marca`): además de los registros del sitio, muestra los de otros sitios en los que algún elemento de esa lista guarda el código del sitio. Es la misma regla que el filtro `lista.campo = @sitio` de los tableros.
- **Leerlos** pide `objects:{código}:read` en el sitio de la página, como cualquier `object-list`. Quien lo tiene en un sitio ve los registros que lo nombran, de cualquier sitio.
- **Editarlos** sigue pidiendo el permiso en el sitio del registro (punto 13, flujos). Por eso los registros de otro sitio solo llevan acción por registro si quien ve la página tiene `update` en un rol global. Cada registro trae `_otherSite` para que la plantilla lo distinga.
- Con `allSites`, si el usuario cae en otro sitio distinto del de la página, `siteItemField` se ignora.
- SDK: `ObjectDataAPI.queryEntries(instanceId, siteId, código, query, siteItemField, siteCode)`; `module-objects` valida el campo contra la definición y pasa los valores como parámetros.

## Consecuencias

- **Positivas:**
  - Un administrador de BlockTics puede crear roles de negocio que gestionan lo justo, sin darles el panel.
  - Los roles de sitio pasan a funcionar: una persona puede operar una sola marca.
  - Cada módulo nuevo trae sus permisos y aparece en el gestor sin migraciones a mano.
  - Los workspaces versionan sus roles junto al resto del initializer.
- **Negativas:**
  - Migrar 72 verificaciones por rol es trabajo repartido en varias versiones. Mientras dure conviven los dos estilos.
  - Los permisos dinámicos hacen crecer la tabla `permissions` con cada objeto, flujo y tablero.
  - La resolución por sitio agrega una consulta por petición; se mitiga con la caché del punto 5.
  - Las páginas privadas sin `accessPermission` siguen abiertas a cualquier sesión hasta que se completen.

## Pendientes

- Que un usuario de negocio (p. ej. "Gerencia") pueda invitar usuarios y asignarles roles ya hechos, sin ver permisos.
- Página de inicio según el rol al iniciar sesión.
- Auditoría de cambios en roles y asignaciones.
- Permisos por campo (ocultar `notas_internas` a ciertos roles).

## Anexo: vistas de gestión y tableros

Las capas 2 y 3 de la gestión de objetos llegaron a develop sin ADR (3dadd77, 98c68dd, 66452d7, 76ca916). Se registran aquí porque son lo primero que este ADR protege.

- **Vista de gestión** (`object_definitions.admin_view`, migración V40). JSON declarativo por objeto que define cómo se gestiona en el panel:
  - `list`: `table`, `cards` o `board` (kanban por `groupBy`);
  - qué campos son título, subtítulo, imagen, fecha y teléfono;
  - `details`, `badges`, `money` y `toggles` (interruptores en la lista);
  - formulario por `sections`;
  - entrada propia en el menú (`menu`, `menuLabel`).

  Se edita en "Configurar vista" o con `adminView` en `objects.json`.
- **Tableros** (tabla `dashboards`, migración V41). Un tablero tiene `code`, `scope` (`global` o `site`), `menu` y `blocks`. Cada bloque:
  - lee de una fuente `object:<code>` o `workflow:<slug>`, que resuelve un `DashboardDataProvider` del SDK;
  - se muestra como `number`, `bars`, `columns`, `funnel` o `records`;
  - admite `metric`/`field`, `groupBy` (incluye `_site` y `_date:day|week|month`), `dateField` + `range` y `filters`.

  Se declaran en `dashboards.json` del initializer.
- Con este ADR, la vista de gestión de `{code}` exige `objects:{code}:read` (y `update` para editar). Cada tablero exige `dashboards:{code}:view`. Configurarlos exige `objects:definitions:manage` y `dashboards:boards:manage`.

## Relación con otros ADR

- **ADR-0007:** sigue siendo la base de autenticación; este ADR define la autorización.
- **ADR-0015:** el aislamiento por instancia no cambia; el sitio se agrega como segundo nivel.
- **ADR-0054:** la deuda de acoplamiento `module-users` → `module-auth` no se resuelve aquí. La ficha de acceso efectivo debe usar `AccessService` y no los repositorios de `module-auth`.
- **ADR-0055:** las micro-apps (nivel 3) obtienen sus permisos de los objetos y flujos que las componen. Los widgets nativos (nivel 2) deben verificar con `AccessService`.
- **ADR-0056:** el gestor de roles queda fuera de "Gestión del Sitio"; es configuración de plataforma.
