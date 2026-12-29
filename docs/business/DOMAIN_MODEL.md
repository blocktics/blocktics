# Modelo de Dominio — BlockTics Platform

## Jerarquía de entidades del platform

El platform solo conoce las entidades necesarias para multi-tenancy, identidad y permisos.
**No existe ninguna entidad de negocio en el platform.** Las apps definen su propio dominio.

```
Instance (tenant raíz — aislamiento completo)
  │
  ├── Organization (agrupación dentro del tenant — árbol jerárquico)
  │
  └── User (identidad dentro del tenant; organization_id opcional)
```

Toda consulta a DB debe estar scoped por `instance_id`. Ver [RULE-DOMAIN-001](./BUSINESS_RULES.md#rule-domain-001).

Las apps extienden esta jerarquía con sus propias entidades, siempre incluyendo `instance_id`:

```
Instance
  └── [app-cms]  Site → Page → Content
  └── [app-blog] Post → Category → Tag
  └── [app-*]    <cualquier modelo que la app defina>
```

Ver modelos de dominio por app:
- [CMS — Site, Page, Content](../apps/cms/DOMAIN_MODEL.md)

---

## Entidades del platform

### `Instance`

Raíz de la jerarquía multi-tenant. Cada instancia es un tenant completamente aislado.

| Campo | Tipo | Constraint | Notas |
|-------|------|-----------|-------|
| `id` | UUID | PK | Heredado de `BaseEntity` |
| `name` | String | NOT NULL | Nombre legible |
| `domain` | String | UNIQUE, NOT NULL | Dominio único global del tenant |
| `status` | Enum | NOT NULL | `ACTIVE`, `INACTIVE`, `SUSPENDED` |
| `config` | JSON | nullable | Configuración libre del tenant |
| `createdAt` | Instant | auto | Heredado de `BaseEntity` |
| `updatedAt` | Instant | auto | Heredado de `BaseEntity` |

Source: `src/data-access/core-data-access/.../entity/Instance.java`
Target (migración): `modules/module-app-registry/.../domain/Instance.java`

---

### `Organization`

Agrupación dentro de una instancia. Soporta jerarquía de organizaciones (árbol).

| Campo | Tipo | Constraint | Notas |
|-------|------|-----------|-------|
| `id` | UUID | PK | |
| `instanceId` | UUID | FK → Instance, NOT NULL | |
| `parentOrganizationId` | UUID | FK → Organization, nullable | `null` = organización raíz |
| `name` | String | NOT NULL | |
| `code` | String | UNIQUE por instancia | Identificador técnico |
| `type` | Enum | NOT NULL | `STANDARD`, `DEPARTMENT`, `TEAM` |
| `status` | Enum | NOT NULL | `ACTIVE`, `INACTIVE` |
| `config` | JSON | nullable | |

Source: `src/data-access/core-data-access/.../entity/Organization.java`
Target (migración): `modules/module-app-registry/.../domain/Organization.java`

---

### `User`

Identidad de un usuario dentro de un tenant.

> ⚠ **Deuda técnica (Fase 3 de migración):** Actualmente existen dos entidades `User`:
> - `src/auth-service/.../User.java` — campos de seguridad (password, MFA, lockout)
> - `src/data-access/.../User.java` — campos de perfil (preferences, locale, orgId)
>
> Deben unificarse en `modules/module-users/.../domain/User.java`. Ver RULE-USER-003.

| Campo | Tipo | Constraint | Notas |
|-------|------|-----------|-------|
| `id` | UUID | PK | |
| `instanceId` | UUID | FK → Instance, NOT NULL | |
| `organizationId` | UUID | FK → Organization, nullable | |
| `username` | String | UNIQUE por instancia | Ver RULE-USER-001 |
| `email` | String | UNIQUE por instancia | |
| `passwordHash` | String | NOT NULL | bcrypt strength ≥ 12 |
| `status` | Enum | NOT NULL | `ACTIVE`, `INACTIVE`, `SUSPENDED` |
| `roles` | Set\<String\> | | Roles de plataforma |
| `mfaEnabled` | Boolean | default false | |
| `mfaSecret` | String | nullable, encrypted | TOTP secret |
| `failedLoginAttempts` | Integer | default 0 | |
| `lockedUntil` | Instant | nullable | null = no bloqueado |
| `locale` | String | nullable | ej: `es`, `en` |
| `preferences` | JSON | nullable | |

Source target: `modules/module-users/.../domain/User.java`

---

## Convenciones que toda app debe seguir

1. **Toda entidad de negocio incluye `instance_id`** — el campo es `NOT NULL` y tiene índice
2. **El `instance_id` viene de `PlatformAPI.currentTenant().instanceId()`** — nunca de parámetros externos
3. **Las apps no referencian entidades de otras apps** — se comunican vía eventos de dominio
4. **Una app puede referenciar entidades del platform** (Instance, Organization, User) usando solo sus IDs — nunca con FK a tablas de otros módulos
