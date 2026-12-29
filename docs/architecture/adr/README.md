# Architecture Decision Records (ADR)

Este directorio contiene los registros de decisiones de arquitectura (ADR) para BlockTics.

## ¿Qué es un ADR?

Un ADR es un documento que captura una decisión arquitectónica importante junto con su contexto y consecuencias. Ayuda a mantener un registro de por qué se tomaron ciertas decisiones y facilita la comunicación con el equipo.

## Formato

Cada ADR sigue el formato estándar:

1. **Título**: Número y nombre descriptivo
2. **Estado**: Propuesto, Aceptado, Rechazado, Deprecado
3. **Contexto**: Situación que requiere una decisión
4. **Decisión**: La decisión tomada
5. **Consecuencias**: Impactos positivos y negativos

## ADRs

- [ADR-0001: Formato de ADR](./0001-formato-adr.md)
- ADR-0002: Stack Tecnológico - Java Backend y VanillaJS Frontend
- ADR-0003: Arquitectura de Capas y Separación Estricta
- [ADR-0004: Solución de Indexación - OpenSearch](./0004-solucion-indexacion-opensearch.md)
- ADR-0005: Dockerización con Contenedores Separados
- [ADR-0006: Soporte Multi-Base de Datos con Panel de Instalación](./0006-soporte-multi-base-datos.md)
- [ADR-0007: Autenticación y Seguridad - Sistema Nativo](./0007-autenticacion-seguridad.md)
- ADR-0008: Configuración Automática y Simplificada para Múltiples Contenedores
- ADR-0009: APIs REST y GraphQL
- [ADR-0010: Versionamiento de Contenido](./0010-versionamiento-contenido.md)
- ADR-0011: Arquitectura de Microservicios para Extensibilidad ⚠ **Supersedido por ADR-0049**
- ADR-0012: Microfrontend con VanillaJS ⚠ **Supersedido por ADR-0050**
- [ADR-0013: Estrategia de Testing Comprehensivo](./0013-estrategia-testing.md)
- [ADR-0014: Validaciones Multi-Capa y Depuración de Datos](./0014-validaciones-multicapa.md)
- [ADR-0015: Modelo de Datos Multi-Tenant con Jerarquía](./0015-modelo-datos-multitenant.md)
- [ADR-0016: Documentación Multiidioma](./0016-documentacion-multiidioma.md)
- [ADR-0017: Principios de Usabilidad y UX/UI Reactiva](./0017-principios-usabilidad-ux.md)
- [ADR-0018: Reactividad y Dinamismo sin Comprometer Performance](./0018-reactividad-dinamismo-performance.md)
- [ADR-0019: Sistema de Configuración Extensible desde Administración](./0019-configuracion-extensible-admin.md)
- [ADR-0020: Sistema de Temas Configurables desde Administración](./0020-sistema-temas-configurables.md)
- [ADR-0021: Export/Import de Configuraciones en JSON](./0021-export-import-configuraciones.md) ⚠ **Supersedido por ADR-0060**
- [ADR-0022: Sistema de Backups y Migración de Base de Datos](./0022-backups-migracion-bd.md) ⚠ **Supersedido por ADR-0060 (nivel aplicación y módulos)**
- [ADR-0023: Sistema de Auditoría y Seguimiento](./0023-auditoria-seguimiento.md)
- [ADR-0024: Optimización de Consultas e Indexación](./0024-optimizacion-consultas-indexacion.md)
- [ADR-0025: Resiliencia con Caché como Capa de Fallback](./0025-resiliencia-cache-fallback.md)
- [ADR-0026: Principios de Código Limpio y Legible](./0026-codigo-limpio-legible.md)
- [ADR-0027: Manejo de Errores Robusto en Cada Capa](./0027-manejo-errores-robusto.md)
- [ADR-0028: Validaciones en Cada Capa para Evitar Errores](./0028-validaciones-por-capa.md)
- [ADR-0029: Arquitectura de Core Básico, Core Opcional y Módulos Extensibles](./0029-arquitectura-core-modulos.md)
- [ADR-0030: Encriptación de Datos Sensibles con Claves Únicas por Registro](./0030-encriptacion-datos-sensibles.md)
- [ADR-0031: Encriptación a Nivel de Base de Datos y Protección contra Robos](./0031-encriptacion-db-proteccion-robos.md)
- [ADR-0039.1: Encriptación de Datos Sensibles - Sistema Nativo](./0045-encriptacion-datos-usuario-keycloak.md) (Deprecado - Sistema Keycloak removido)
- [ADR-0032: Estrategias de Mitigación de Ataques y Seguridad](./0032-mitigacion-ataques-seguridad.md)
- [ADR-0033: Bases de Datos NoSQL para Casos Específicos de Performance](./0033-bases-datos-nosql-casos-especificos.md)
- [ADR-0034: Logging y Observabilidad Comprehensiva](./0034-logging-observabilidad.md)
- [ADR-0035: Gestión de Archivos y Storage](./0035-gestion-archivos-storage.md)
- [ADR-0036: Webhooks y Sistema de Notificaciones](./0036-webhooks-notificaciones.md)
- [ADR-0037: Recomendaciones Adicionales de Arquitectura](./0037-recomendaciones-adicionales.md)
- [ADR-0038: Stack Mínimo vs Stack Completo](./0038-stack-minimo-vs-completo.md)
- ADR-0039: Configuración Automática de Keycloak ⚠ **Supersedido — Keycloak eliminado, auth nativa en module-auth (ADR-0049)**
- [ADR-0040: Estrategia de Instalación Dual - Contenedores vs Paquete Único](./0040-estrategia-instalacion-dual.md)
- [ADR-0041: Constructor Rápido de Sitios con IA - Migraciones y MVP](./0041-constructor-rapido-sitios-ia.md)
- [ADR-0042: Plantillas de Componentes Reutilizables (Application Display Templates)](./0042-plantillas-componentes-reutilizables.md)
- [ADR-0043: Repositorio Documental Externo (Opcional)](./0043-repositorio-documental-externo.md)
- [ADR-0044: Plantillas de Sitio y Estructura Básica](./0044-plantillas-sitio-estructura.md)
- [ADR-0045: Layouts de Página Configurables](./0045-layouts-pagina-configurables.md)
- [ADR-0046: Preprocesadores CSS - SCSS para Código Más Limpio](./0040-preprocesadores-css-scss.md)
- [ADR-0049: Arquitectura Modular Monolith con Core Orchestrator](./0049-modular-monolith-core-orchestrator.md) ✅ **Arquitectura actual — supersede ADR-0011**
- ADR-0050: Consolidación Frontend — Single Vue 3 SPA ⚠ **Supersedido por ADR-0051**
- [ADR-0051: Frontend — Thymeleaf + HTMX + Alpine.js](./0051-frontend-thymeleaf-htmx-alpine.md) ✅ **Frontend actual — supersede ADR-0050**
- [ADR-0053: Identidad externa con JWT RS256, JWKS y rotación gradual](./0053-identidad-externa-jwt-rs256-jwks.md)
- [ADR-0054: Deuda — module-users depende directamente de module-auth](./0054-deuda-users-auth-acoplamiento.md)
- [ADR-0055: Arquitectura de Widgets Extensibles y Micro-Aplicaciones con Flujos y Objetos Dinámicos](./0055-arquitectura-widgets-y-microapps-flujos.md)
- [ADR-0056: Organización del panel "Gestión del Sitio": Apariencia única y herramientas técnicas agrupadas](./0056-organizacion-panel-gestion-sitio.md)
- [ADR-0057: Permisos por acción declarados por los módulos, con alcance por sitio](./0057-permisos-por-accion-y-alcance-por-sitio.md)
- [ADR-0058: Conteo propio de visitas a las páginas públicas, sin cookies ni datos personales](./0058-conteo-de-visitas-propio.md)
- [ADR-0059: Almacenamiento Unificado de Documentos, Imágenes y Videos con SeaweedFS (S3)](./0059-almacenamiento-seaweedfs.md)
- [ADR-0060: Estándar de Respaldos de Configuraciones del Panel y Datos de Módulos](./0060-estandar-respaldos-modulos-y-configuracion.md) ✅ **Estándar actual — supersede ADR-0021 y ADR-0022**
- [ADR-0061: Arquitectura Modular por Capas y Componentes con Hot-Deploy sobre PF4J](./0061-arquitectura-modular-pf4j-componentes.md) ✅ **Estándar actual — taxonomía de módulos, componentes, initializers y seguridad**
- [ADR-0062: Passkeys (WebAuthn) para el acceso al panel](./0062-passkeys-acceso-panel.md)

## Referencias

- [Documentación de ADR por Michael Nygard](https://cognitect.com/blog/2011/11/15/documenting-architecture-decisions)
- [ADR Template](https://github.com/joelparkerhenderson/architecture-decision-record)

