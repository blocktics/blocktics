# Modelo de Dominio — app-cms

`app-cms` es la app de CMS headless incluida por defecto en BlockTics (`bundled = true`).
Extiende la jerarquía del platform agregando sus propias entidades, todas scoped por `instance_id`.

## Jerarquía

```
Instance (platform)
  └── Site         (sitio web dentro del tenant)
        └── Page   (página del sitio — árbol jerárquico parent/child)
              └── Content (artículo o pieza de contenido; page_id opcional)
```

La relación con el platform:
- `Site.instanceId` → `Instance.id` (ID, sin FK entre schemas)
- `Content.authorId` → `User.id` (ID, sin FK entre schemas)

---

## Entidades

### `Site`

Un sitio web dentro de un tenant. Un tenant puede tener múltiples sites.

| Campo | Tipo | Constraint | Notas |
|-------|------|-----------|-------|
| `id` | UUID | PK | |
| `instanceId` | UUID | NOT NULL, indexed | Tenant owner |
| `name` | String | NOT NULL | Nombre legible |
| `domain` | String | UNIQUE por instancia | Dominio del site |
| `slug` | String | UNIQUE por instancia | Identificador URL |
| `status` | Enum | NOT NULL | `ACTIVE`, `INACTIVE` |
| `config` | JSON | nullable | Configuración del site |

---

### `Page`

Página dentro de un site. Soporta árbol jerárquico (parent/child).

| Campo | Tipo | Constraint | Notas |
|-------|------|-----------|-------|
| `id` | UUID | PK | |
| `instanceId` | UUID | NOT NULL, indexed | |
| `siteId` | UUID | FK → Site, NOT NULL | |
| `parentPageId` | UUID | FK → Page, nullable | `null` = página raíz |
| `title` | String | NOT NULL | |
| `slug` | String | UNIQUE por site | Auto-generado si null |
| `status` | Enum | NOT NULL | `DRAFT`, `PUBLISHED`, `ARCHIVED` |
| `template` | String | nullable | Nombre del template Vue |
| `seoTitle` | String | nullable | |
| `seoDescription` | String | nullable | |

---

### `Content`

Artículo o pieza de contenido. Puede estar asociado a una Page o ser standalone.

| Campo | Tipo | Constraint | Notas |
|-------|------|-----------|-------|
| `id` | UUID | PK | |
| `instanceId` | UUID | NOT NULL, indexed | |
| `pageId` | UUID | FK → Page, nullable | null = contenido standalone |
| `authorId` | UUID | NOT NULL | ID del User (platform) |
| `title` | String | NOT NULL | |
| `slug` | String | UNIQUE por instancia | Auto-generado desde title |
| `body` | Text | NOT NULL | |
| `status` | Enum | NOT NULL | Ver RULE-CONTENT-001 |
| `wordCount` | Integer | auto-computed | Ver RULE-CONTENT-002 |
| `readingTimeMinutes` | Integer | auto-computed | Ver RULE-CONTENT-003 |
| `publishedAt` | Instant | nullable | |

---

## Reglas de negocio

Ver [RULES.md](./RULES.md) para las reglas RULE-CONTENT-* de esta app.
