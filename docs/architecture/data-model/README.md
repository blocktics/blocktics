# Modelo de Datos - BlockTics

Este directorio contiene la documentación del modelo de datos de BlockTics.

## Documentos

- **Esquema vigente:** las migraciones de `infrastructure/infra-persistence/src/main/resources/db/migration/`
- [Esquema Base](./schema.md) - Esquema base (referencia)

## Estructura Jerárquica

```
Instance (Instancia)
  └── Organization (Organización)
        └── Site (Sitio)
              └── Page (Página)
                    └── Content (Contenido)
```

## Principios

1. **Multi-Tenancy**: Instancias completamente aisladas
2. **Jerarquía Flexible**: Instancia → Organización → Sitio → Página
3. **Tipos de Página**: Configurables y extensibles
4. **Contenidos Configurables**: Estructura y plantillas por tipo
5. **Versionamiento**: Integrado en todas las entidades principales

## Referencias

- [ADR-0015: Modelo de Datos Multi-Tenant](../adr/0015-modelo-datos-multitenant.md)
- [ADR-0010: Versionamiento de Contenido](../adr/0010-versionamiento-contenido.md)

