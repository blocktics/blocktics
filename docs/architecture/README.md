# Arquitectura — BlockTics Platform

> Definida por [ADR-0049](./adr/0049-modular-monolith-core-orchestrator.md) (un solo proceso con módulos) y
> [ADR-0051](./adr/0051-frontend-thymeleaf-htmx-alpine.md) (frontend).

---

## Filosofía de diseño

BlockTics sigue el principio **"Modular Monolith First, Extract Later"**:

- La extensibilidad se logra mediante **contratos claros entre módulos**, no mediante
  procesos distribuidos
- Un único proceso Spring Boot aloja todo — la complejidad de distribución se introduce
  solo cuando existe evidencia operativa real que lo justifica
- El panel y los sitios se generan en el servidor con Thymeleaf, HTMX y Alpine.js

Inspiración: Liferay, Backstage (Spotify), Shopify Core.

---

## Sistema — visión general

```
┌─────────────────────────────────────────────────────────┐
│                    Clientes HTTP                         │
│          (Navegador / API externa / CLI)              │
└───────────────────────┬─────────────────────────────────┘
                        │ HTTP / REST
                        ▼
┌─────────────────────────────────────────────────────────┐
│              blocktics-core (Spring Boot)               │
│                                                         │
│  ┌──────────────────────────────────────────────────┐  │
│  │                  API Layer                        │  │
│  │  Spring MVC controllers — routing por app/módulo  │  │
│  └─────────────────────┬────────────────────────────┘  │
│                         │                               │
│  ┌──────────────────────▼────────────────────────────┐  │
│  │              Platform Core (módulos)               │  │
│  │                                                    │  │
│  │  module-auth      module-users   module-permissions│  │
│  │  module-objects   module-app-registry              │  │
│  │  module-lifecycle module-notifications module-backup│  │
│  │                                                    │  │
│  │  Comunicación: Spring ApplicationEventPublisher   │  │
│  └──────────────────────┬────────────────────────────┘  │
│                          │  PlatformAPI                  │
│  ┌───────────────────────▼───────────────────────────┐  │
│  │                 App Layer                          │  │
│  │                                                    │  │
│  │  app-cms    app-workflows    plugins (PF4J)        │  │
│  │                                                    │  │
│  │  Cada app implementa PlatformApp interface         │  │
│  └───────────────────────┬───────────────────────────┘  │
│                           │                              │
│  ┌────────────────────────▼──────────────────────────┐  │
│  │           Infrastructure Layer                     │  │
│  │  infra-persistence (JPA/Hibernate, Flyway)         │  │
│  │  blocktics-sdk (contratos y tipos compartidos)     │  │
│  └────────────────────────┬──────────────────────────┘  │
└───────────────────────────┼─────────────────────────────┘
                            │
         ┌──────────────────┼───────────────────┐
         ▼                  ▼                   ▼
    PostgreSQL           Redis            SeaweedFS
    (datos primarios)    (caché/sesiones)  (archivos)
```

---

## Módulos de plataforma (`modules/`)

Los módulos son capacidades de infraestructura del platform. Siempre activos, no
instalables por tenant. Se comunican vía Spring Events.

| Módulo | Package | Responsabilidad |
|--------|---------|-----------------|
| `module-auth` | `io.blocktics.auth` | JWT, TOTP MFA, lockout de cuentas, sesiones, blacklist de tokens |
| `module-users` | `io.blocktics.users` | Entidad User unificada, perfiles, dispositivos, roles |
| `module-permissions` | `io.blocktics.permissions` | Roles de plataforma, ACL, resolución de permisos por tenant |
| `module-app-registry` | `io.blocktics.registry` | Registro de apps instaladas por tenant, lookup de apps activas |
| `module-lifecycle` | `io.blocktics.lifecycle` | Ciclo de vida de las apps (instalar, activar, desactivar), plugins PF4J y Marketplace |
| `module-objects` | `io.blocktics.objects` | Objetos configurables, vistas y tableros |
| `module-site-initializer` | `io.blocktics.initializer` | Configuración inicial e initializers declarativos |
| `module-notifications` | `io.blocktics.notifications` | Notificaciones en el panel y por correo |
| `module-backup` | `io.blocktics.backup` | Respaldos `.btbak` |
| `module-monitoring` | `io.blocktics.monitoring` | Estado de la plataforma: recursos, errores por app e hilos |

---

## Capa de apps (`apps/`)

Las apps son funcionalidades de negocio instalables por tenant. Implementan la interfaz
`PlatformApp` y son descubiertas automáticamente por el `AppRegistry`.

| App | Package | Contenido |
|-----|---------|-----------|
| `app-cms` | `io.blocktics.apps.cms` | Sitios, páginas, contenidos y widgets |
| `app-workflows` | `io.blocktics.apps.workflows` | Flujos de trabajo y formularios |

Cada app:
- Declara sus rutas HTTP vía `routes()`
- Declara sus permisos vía `permissions()`
- Ejecuta migraciones propias en `onInstall()`
- Accede al platform solo vía `PlatformAPI`

Ver contratos completos: [PLATFORM_CONTRACTS.md](./PLATFORM_CONTRACTS.md)

---

## Frontend

Thymeleaf genera las páginas en el servidor, HTMX actualiza partes de ellas y Alpine.js resuelve la interacción local. Los estilos son
de Tailwind. Las plantillas viven en `src/main/resources/templates/` de cada módulo. Decisión:
[ADR-0051](./adr/0051-frontend-thymeleaf-htmx-alpine.md).

---

## Arquitectura de datos

El modelo de datos usa una jerarquía multi-tenant:

```
Instance (tenant)
  └── Organization
       └── Site
            └── Page
                 └── Content
  └── User
```

- Toda consulta a DB debe incluir `instance_id` en el WHERE
- Toda entidad hereda de `BaseEntity` (UUID id, timestamps, version para optimistic locking)
- Hibernate Envers activo para audit trail automático en todas las entidades
- Flyway para migraciones de schema (versionadas)

Ver modelo completo: [docs/business/DOMAIN_MODEL.md](../business/DOMAIN_MODEL.md)

---

## Arquitectura de seguridad

La autenticación es nativa (sin Keycloak u otros proveedores externos):

```
Request HTTP
  → Spring Security filter chain
  → JWT validation (module-auth)
  → Permission check (module-permissions)
  → Controller
  → Service (con PlatformAPI para contexto de tenant y usuario)
```

Reglas clave documentadas en [docs/business/BUSINESS_RULES.md](../business/BUSINESS_RULES.md):
- Lockout: 5 intentos → 15min (RULE-AUTH-002)
- Sesiones: máx 3 concurrentes, 60min absoluto, 30min inactividad
- MFA: TOTP obligatorio para ADMIN/SUPER_ADMIN
- Passwords: mín 12 chars, complejidad OWASP

---

## Stack tecnológico

| Componente | Versión | Propósito |
|-----------|---------|-----------|
| Java | 25 | Ejecución |
| Spring Boot | 4.2.1 | Framework, con Spring Security 7 e Hibernate 7 |
| Gradle | 9.1 | Compilación |
| PF4J | 3.14 | Plugins con carga en caliente |
| PostgreSQL + Flyway | 17 | Datos y migraciones |
| Redis | 8 | Caché, sesiones y tokens revocados |
| SeaweedFS | 4 | Documentos, imágenes y videos (S3) |
| Docker Compose | — | Entorno local y servidores |

---

## Sub-documentos

| Documento | Descripción |
|-----------|-------------|
| [PLATFORM_CONTRACTS.md](./PLATFORM_CONTRACTS.md) | Interfaces `PlatformApp` y `PlatformAPI` — spec completa |
| [data-model/](./data-model/) | Schema de base de datos detallado |
| [adr/](./adr/) | Decisiones de arquitectura |
| [docs/business/BUSINESS_RULES.md](../business/BUSINESS_RULES.md) | Catálogo de reglas de negocio |
| [docs/business/DOMAIN_MODEL.md](../business/DOMAIN_MODEL.md) | Modelo de entidades y relaciones |
| [docs/guides/app-development.md](../guides/app-development.md) | Cómo crear una nueva app |
