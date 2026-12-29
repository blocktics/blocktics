# ADR-0015: Modelo de Datos Multi-Tenant con Jerarquía de Instancias, Organizaciones y Sitios

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita un modelo de datos que soporte multi-tenancy (instancias), organizaciones por instancia, sitios por organizaciones, y páginas públicas/privadas con diferentes tipos configurables. El objetivo es crear un sistema portal enterprise con multi-tenancy y jerarquía flexible.

Requisitos:
- Manejo de instancias (multi-tenancy)
- Organizaciones por instancia
- Sitios por organizaciones
- Páginas públicas y/o privadas
- Diferentes tipos de página (Blog, Contenidos, Wiki, Personal/Hoja de vida)
- Contenidos con estructura y plantillas configurables

## Decisión

Implementar un **modelo de datos multi-tenant jerárquico** con estructura flexible que permita diferentes tipos de página y contenidos configurables.

### Estructura Jerárquica

```
Instance (Instancia)
  └── Organization (Organización)
        └── Site (Sitio)
              └── Page (Página)
                    └── Content (Contenido)
```

### Principios de Diseño

1. **Multi-Tenancy**: Instancias completamente aisladas
2. **Jerarquía Flexible**: Instancia → Organización → Sitio → Página
3. **Tipos de Página**: Configurables y extensibles
4. **Contenidos Configurables**: Estructura y plantillas por tipo
5. **Permisos Granulares**: Páginas públicas/privadas por nivel
6. **Versionamiento**: Integrado en todas las entidades principales

### Modelo de Datos

#### 1. Instancias (Instances)
- Representa una instancia completa del sistema (tenant)
- Cada instancia tiene su propio conjunto de organizaciones
- Aislamiento completo de datos entre instancias

#### 2. Organizaciones (Organizations)
- Pertenece a una instancia
- Puede tener múltiples sitios
- Representa una organización/cliente dentro de una instancia
- Puede tener sub-organizaciones (jerarquía)

#### 3. Sitios (Sites)
- Pertenece a una organización
- Puede tener múltiples páginas
- Representa un sitio web o portal dentro de una organización
- Configuración independiente (dominio, tema, etc.)

#### 4. Páginas (Pages)
- Pertenece a un sitio
- Tiene un tipo de página (Blog, Contenidos, Wiki, Personal, etc.)
- Puede ser pública o privada
- Puede tener estructura y plantilla configurables
- Versionamiento completo

#### 5. Contenidos (Contents)
- Pertenece a una página
- Estructura configurable según tipo de página
- Plantillas configurables
- Versionamiento completo

#### 6. Tipos de Página (Page Types)
- Configurables y extensibles
- Cada tipo tiene su propia estructura y plantillas
- Definen comportamiento y UI de la página

#### 7. Estructuras de Contenido (Content Structures)
- Define la estructura de campos para contenidos
- Asociado a tipos de página
- Configurable y extensible

#### 8. Plantillas (Templates)
- Plantillas de visualización para páginas y contenidos
- Asociadas a tipos de página
- Configurables y extensibles

## Consecuencias

### Positivas
- **Multi-Tenancy**: Aislamiento completo entre instancias
- **Escalabilidad**: Jerarquía flexible para diferentes necesidades
- **Flexibilidad**: Tipos de página configurables y extensibles
- **Reutilización**: Estructuras y plantillas compartidas
- **Seguridad**: Permisos granulares por nivel jerárquico

### Negativas
- **Complejidad**: Modelo de datos más complejo
- **Queries**: Queries más complejas con múltiples JOINs
- **Performance**: Necesita índices optimizados
- **Mantenimiento**: Más tablas y relaciones

### Mitigaciones
- Índices optimizados para queries comunes
- Caching estratégico para jerarquías
- Documentación clara de relaciones
- Tests comprehensivos de queries

## Implementación

### Tecnología
- **PostgreSQL**: Base de datos principal (prioritaria)
- **Spring Data JPA**: Para abstracción de acceso a datos
- **Hibernate**: Como ORM
- **Flyway/Liquibase**: Para migraciones

### Consideraciones
- Índices en claves foráneas
- Índices compuestos para queries comunes
- Constraints de base de datos para integridad
- Soft deletes para auditoría

## Notas

- El modelo es extensible para agregar nuevos tipos de página
- Estructuras y plantillas pueden ser compartidas entre sitios si es necesario
- Versionamiento se integra con Hibernate Envers (ADR-0010)
- Permisos se manejan a través de Keycloak (ADR-0007)

