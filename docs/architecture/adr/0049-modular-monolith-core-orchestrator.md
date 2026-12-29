# ADR-0049: Arquitectura Modular Monolith con Core Orchestrator

## Estado

Aceptado

## Fecha

2026-05

## Supersede

ADR-0011: Arquitectura de Microservicios para Extensibilidad

---

## Contexto

El proyecto BlockTics fue diseñado originalmente como una arquitectura de microservicios
(ADR-0011) con los siguientes servicios separados:

- `api-gateway` — Spring Cloud Gateway (proxy y rate limiting)
- `auth-service` — autenticación, MFA, sesiones (Spring Boot, Puerto 8084)
- `core-service` — lógica de negocio CMS (Spring Boot, Puerto 8081)
- `data-access` — capa de persistencia compartida (librería Maven, no proceso)

Al evaluar el estado real del proyecto en mayo 2026, se identificaron los siguientes
problemas que justifican un cambio de arquitectura:

**1. Sobreingeniería para el tamaño del equipo y la etapa del producto**
- 3 procesos Spring Boot separados para un equipo de menos de 5 personas
- Overhead operativo: 3 contenedores, 3 configs de logging, 3 ciclos de deploy
- La complejidad de distribución no aporta beneficio a esta escala

**2. Aislamiento de datos inexistente**
- `auth-service` y `core-service` comparten la misma instancia de PostgreSQL
- No hay aislamiento real de datos — la separación es de proceso, no de datos
- Un verdadero aislamiento requeriría schemas o bases de datos separadas, con el
  costo operativo correspondiente

**3. Implementaciones incompletas**
- `PageService.java` — todos los métodos CRUD son stubs que retornan datos mock
- `UserService.java` — todos los métodos son stubs
- La arquitectura estaba adelantada a la implementación real

**4. Overhead de Keycloak eliminado innecesariamente**
- ADR-0039 reemplazó Keycloak por auth nativa, correcto
- Pero aún se mantiene un `auth-service` separado cuando podría ser un módulo interno

**5. Frontend con 3 frameworks distintos**
- `auth` y `user-management`: Vue 3
- `dashboard`: React 18
- `content-manager`: Svelte 4
- Cada microfrontend añade ~40KB de runtime propio
- Single-SPA agrega complejidad de build sin beneficio actual (ver ADR-0050)

**La pregunta clave:** ¿Qué necesita BlockTics para ser extensible mediante apps?
La respuesta no requiere procesos distribuidos — requiere **contratos claros y límites
de módulo bien definidos dentro de un mismo proceso**.

---

## Decisión

Adoptar un **Modular Monolith con Core Orchestrator** como arquitectura principal.

Un único proceso Spring Boot desplegable (`platform/blocktics-core`) aloja:
- El core de la plataforma (auth, users, permisos, eventos, app registry)
- Las apps instalables (cms, y futuras: blog, catalog, voting)

La extensibilidad se logra mediante la interfaz `PlatformApp`:

```java
interface PlatformApp {
    AppDescriptor descriptor();
    List<RouteDefinition> routes();
    List<Permission> permissions();
    void onInstall(AppContext ctx);
    void onEnable();
    void onDisable();
}
```

Las apps se comunican con el platform vía `PlatformAPI` en lugar de HTTP.
Los módulos se comunican entre sí vía Spring `ApplicationEventPublisher`.

### Nueva estructura

```
blocktics/
├── platform/blocktics-core/     ← UN solo Spring Boot app
├── modules/
│   ├── module-auth/             ← migrado desde auth-service
│   ├── module-users/            ← entidades User unificadas
│   ├── module-permissions/      ← roles y ACL
│   ├── module-events/           ← event bus interno
│   ├── module-app-registry/     ← registro de apps por tenant
│   └── module-lifecycle/        ← install/enable/disable de apps
├── apps/
│   └── app-cms/                 ← migrado desde core-service
├── infrastructure/
│   └── infra-persistence/       ← JPA base, Flyway, repositorios base
└── shared/
    └── shared-common/           ← PlatformApp, PlatformAPI, DTOs, excepciones
```

### Reglas de comunicación

| Desde | Hacia | Mecanismo |
|-------|-------|-----------|
| App → Platform | `PlatformAPI` interface | Inyección de Spring |
| Módulo A → Módulo B | Spring `ApplicationEvent` | `ApplicationEventPublisher` |
| App A → App B | Spring `ApplicationEvent` | Prohibido acceso directo |
| Frontend → Backend | HTTP REST | Igual que antes |

---

## Trade-offs considerados

| Aspecto | Microservicios (ADR-0011) | Modular Monolith (este ADR) |
|---------|--------------------------|------------------------------|
| Deploy | 3 artefactos independientes | 1 JAR |
| Transacciones | Sagas / eventual consistency | ACID local |
| Escalado | Granular por servicio | Horizontal del proceso completo |
| Debugging | Tracing distribuido necesario | Stack trace único en un proceso |
| Límites de módulo | Enforced por red | Enforced por packages + ArchUnit |
| Latencia inter-módulo | HTTP (ms de overhead) | Llamada a método (µs) |
| Blast radius de un bug | Acotado al servicio | Puede afectar todo el proceso |
| Complejidad de infraestructura | Alta (3 contenedores, service discovery) | Baja (1 contenedor) |
| Adecuación al tamaño del equipo | Excesiva | Apropiada |

**Conclusión:** Para el tamaño actual del proyecto y el equipo, el Modular Monolith
ofrece la misma extensibilidad con mucho menor complejidad operativa.

---

## Consecuencias

### Positivas

- **Un solo artefacto de deployment**: `docker run blocktics-core` — fin de los 3
  contenedores de aplicación
- **Transacciones locales**: las operaciones que antes requerirían sagas ahora son
  `@Transactional` normales
- **Debugging simplificado**: un stack trace, un proceso, una JVM para analizar
- **Mismo ciclo de deploy** para todas las funcionalidades — no hay que coordinar
  deploys entre servicios
- **Latencia cero** entre módulos — llamadas a método en vez de HTTP
- **Menor costo de infraestructura** — 1 contenedor de app en lugar de 3

### Negativas

- **Escalado conjunto**: todos los módulos escalan al mismo tiempo; no es posible
  escalar `module-auth` independientemente de `app-cms`
- **Blast radius mayor**: un error grave (NPE sin capturar, OOM) puede afectar
  toda la plataforma en lugar de solo un servicio
- **Extracción futura costosa**: si en el futuro un módulo requiere extracción como
  microservicio, el refactoring será más invasivo que si siempre hubiera sido separado

### Mitigaciones

- **Límites de módulo via packages**: cada módulo tiene su propio package root. El
  acceso cross-módulo solo vía `PlatformAPI` o Spring Events — no `@Autowired` directo
- **ArchUnit para enforcement**: tests de arquitectura que validan que ningún módulo
  accede a las clases internas de otro módulo
- **Métricas por módulo**: Micrometer con tags de módulo para identificar cuál componente
  es candidato a extracción si el tráfico lo justifica en el futuro
- **Criterios explícitos de extracción futura**: un módulo se extrae a microservicio
  solo cuando se den los tres criterios simultáneamente:
  1. Necesidad comprobada de escalado independiente (datos de producción)
  2. Límite de dominio claro y estable (sin cambios frecuentes cross-módulo)
  3. Presión operativa real (no hipotética)

---

## Implementación

La migración es incremental — los directorios `src/` originales se mantienen hasta
completar cada fase:

| Fase | Descripción |
|------|-------------|
| 1 | Setup estructura Maven nueva (`platform/`, `modules/`, `apps/`) |
| 2 | Migrar `src/auth-service/` → `modules/module-auth/` |
| 3 | Migrar entidades User y unificar en `modules/module-users/` |
| 4 | Crear platform shell: AppRegistry, AppLifecycleManager, PlatformAPI impl |
| 5 | Migrar `src/core/core-service/` → `apps/app-cms/` + implementar stubs |
| 6 | Consolidar frontend (ver ADR-0050) |
| 7 | Archivar directorios `src/` originales |

Ver detalles de cada fase en docs/development/MIGRATION_PLAN.md.

Ver contratos de plataforma en [docs/architecture/PLATFORM_CONTRACTS.md](../PLATFORM_CONTRACTS.md).
