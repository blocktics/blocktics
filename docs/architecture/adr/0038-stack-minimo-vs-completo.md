# ADR-0038: Stack Mínimo vs Stack Completo

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics debe adaptarse tanto a proyectos pequeños como empresariales. Necesitamos definir claramente qué componentes son mínimos (requeridos) y cuáles son opcionales (solo para proyectos empresariales o cuando se requieran).

El objetivo es evitar que proyectos pequeños tengan que usar componentes que no necesitan, evitando el consumo innecesario de recursos (similar al problema de plataformas CMS tradicionales donde se usa solo el 20% pero todo consume recursos).

Requisitos:
- Stack mínimo claro para proyectos pequeños
- Stack completo opcional para proyectos empresariales
- Componentes deshabilitables para no consumir recursos
- Configuración flexible según necesidades del proyecto

## Decisión

Definir **Stack Mínimo** (siempre presente) y **Stack Completo** (opcional, según necesidades), con la capacidad de habilitar/deshabilitar componentes opcionales desde el panel de administración.

### Arquitectura de Componentes

Esta decisión complementa [ADR-0029: Arquitectura de Core Básico, Core Opcional y Módulos Extensibles](./0029-arquitectura-core-modulos.md).

#### 1. Core Básico (Stack Mínimo - Siempre Presente)

**Características:**
- Siempre presente, innegociable
- No puede deshabilitarse
- Consume recursos mínimos
- Funcionalidades esenciales del CMS

**Componentes del Stack Mínimo:**

##### Backend
- **Base de Datos Relacional**: PostgreSQL, MySQL o MariaDB (una sola)
- **Core Service**: Microservicio principal del CMS
- **API Gateway**: Punto de entrada único
- **REST API**: API REST básica
- **GraphQL API**: API GraphQL básica

##### Frontend
- **Frontend Shell**: Shell application principal
- **Microfrontend Base**: Módulos básicos necesarios

##### Infraestructura Mínima
- **Redis**: Para cache y sesiones (requerido)
- **OpenSearch**: Para búsqueda básica (requerido)

##### Funcionalidades Core Básico
- **Gestión de Contenido**: CRUD básico
- **Gestión de Usuarios**: Integración con Keycloak
- **Sistema de Permisos**: RBAC básico
- **Autenticación**: Autenticación y autorización
- **Configuración Base**: Sistema de configuración básico
- **Gestión de Jerarquía**: Instancias, Organizaciones, Sitios, Páginas
- **Panel de Instalación**: Wizard web inicial

**Sin Estos Componentes:**
- ❌ Message Queue (cola de mensajes enterprise)
- ❌ Service Registry (registro de servicios dinámico)
- ❌ Bases de Datos NoSQL adicionales
- ❌ Stack completo de observabilidad (solo logs estructurados)
- ❌ Componentes del Core Opcional
- ❌ Módulos Extensibles

#### 2. Core Opcional (Deshabilitable)

**Características:**
- Puede deshabilitarse en BD y funcionalmente
- No consume recursos si está deshabilitado
- Funcionalidades avanzadas del CMS
- Útil para proyectos empresariales

**Componentes del Core Opcional:**
- **Versionamiento**: Versionado completo de contenido
- **Auditoría**: Sistema de auditoría y seguimiento
- **Búsqueda Avanzada**: OpenSearch avanzado (si no está en mínimo)
- **Workflows**: Workflows de aprobación
- **Notificaciones**: Sistema de notificaciones
- **Export/Import**: Exportar e importar configuraciones
- **Backups**: Sistema de backups automáticos

#### 3. Módulos Extensibles (Opcionales)

**Características:**
- Desarrollados para lógica de negocio específica
- Pueden habilitarse/deshabilitarse por proyecto
- Independientes entre sí
- No consumen recursos si están deshabilitados

**Ejemplos:**
- E-commerce
- Blog
- Wiki
- Analytics
- Integraciones específicas (CRM, ERP, etc.)

#### 4. Stack Completo (Opcional - Solo para Proyectos Empresariales)

**Características:**
- Solo para proyectos grandes/empresariales
- Agrega componentes adicionales según necesidad
- Puede habilitarse/deshabilitarse según configuración

**Componentes Adicionales del Stack Completo:**

##### Infraestructura Adicional
- **Message Queue**: Cola de mensajes enterprise (solo si se requiere, proyectos grandes)
- **Service Registry**: Registro de servicios dinámico (opcional, solo para proyectos empresariales con múltiples instancias/auto-scaling)
- **Bases de Datos NoSQL**: Bases de datos NoSQL adicionales (solo cuando aporten mejor rendimiento)
- **Stack Completo de Observabilidad**: Métricas, dashboards y tracing (configurable)

##### Funcionalidades Adicionales
- **Webhooks**: Sistema de webhooks (puede usar Redis pub/sub o Message Queue)
- **Notificaciones Avanzadas**: Sistema completo de notificaciones
- **Analytics Avanzado**: Analytics completo
- **Integraciones**: Integraciones con sistemas externos

### Configuración

#### Panel de Administración

**Gestión de Componentes:**
- Listar componentes por categoría (Core Básico, Core Opcional, Módulos, Stack Completo)
- Habilitar/Deshabilitar componentes opcionales
- Ver estado de cada componente
- Ver recursos consumidos por componente
- Ver dependencias entre componentes

**Configuración de Stack:**
- **Stack Mínimo**: Siempre activo, no configurable
- **Core Opcional**: Habilitar/deshabilitar individualmente
- **Módulos Extensibles**: Instalar/desinstalar según necesidad
- **Stack Completo**: Habilitar componentes adicionales según necesidad

### Optimización de Recursos

#### Estrategia

**Componentes Deshabilitados:**
- No se cargan en memoria
- No consumen CPU
- No consumen recursos de base de datos
- No procesan requests
- No ejecutan tareas en background

**Ejemplo:**
```java
@Component
public class ComponentManager {
    
    public boolean isComponentEnabled(String componentCode) {
        Component component = componentRepository.findByCode(componentCode);
        return component != null && component.isEnabled();
    }
    
    public void processRequest(Request request) {
        // Solo procesar si el componente está habilitado
        if (isComponentEnabled(request.getComponentCode())) {
            // Procesar request
        } else {
            throw new ComponentDisabledException(request.getComponentCode());
        }
    }
}
```

### Diagrama de Stack

```
┌─────────────────────────────────────────────────────────┐
│              Stack Mínimo (Siempre Presente)              │
│  BD Relacional + Redis + OpenSearch + Core Service      │
└─────────────────────────────────────────────────────────┘
                       │
                       ▼
┌─────────────────────────────────────────────────────────┐
│            Core Opcional (Deshabilitable)                │
│  Versionamiento, Auditoría, Workflows, etc.            │
└─────────────────────────────────────────────────────────┘
                       │
                       ▼
┌─────────────────────────────────────────────────────────┐
│         Módulos Extensibles (Opcionales)                 │
│  E-commerce, Blog, Wiki, Analytics, etc.                │
└─────────────────────────────────────────────────────────┘
                       │
                       ▼
┌─────────────────────────────────────────────────────────┐
│      Stack Completo (Opcional - Proyectos Grandes)      │
│  Message Queue, Service Registry, NoSQL adicionales,    │
│  Observabilidad completa, etc.                          │
└─────────────────────────────────────────────────────────┘
```

## Consecuencias

### Positivas
- **Eficiencia de Recursos**: Solo consume recursos de componentes habilitados
- **Adaptabilidad**: Se adapta a proyectos pequeños y empresariales
- **Flexibilidad**: Configuración flexible según necesidades
- **Evita Bloat**: No consume recursos innecesarios como plataformas CMS tradicionales

### Negativas
- **Complejidad de Configuración**: Requiere configuración inicial
- **Gestión de Componentes**: Requiere panel de administración
- **Testing**: Más casos de prueba para diferentes configuraciones

### Mitigaciones
- Panel de administración intuitivo
- Configuración por defecto optimizada
- Documentación clara de qué habilitar según necesidad
- Tests automatizados para diferentes configuraciones

## Implementación

### Base de Datos

**Tabla `components`:**
- Almacena componentes y su estado
- Permite habilitar/deshabilitar componentes
- Gestiona dependencias entre componentes

**Tabla `component_states`:**
- Estado de componentes por nivel (instancia, organización, sitio)
- Configuración específica por nivel

### Panel de Administración

**Gestión de Stack:**
- Vista de Stack Mínimo (solo lectura)
- Vista de Core Opcional (habilitar/deshabilitar)
- Vista de Módulos Extensibles (instalar/desinstalar)
- Vista de Stack Completo (habilitar componentes adicionales)
- Métricas de recursos consumidos por componente

## Notas

- Stack Mínimo siempre presente, no configurable
- Core Opcional y Módulos Extensibles deshabilitables
- Stack Completo opcional, solo para proyectos grandes
- Componentes deshabilitados no consumen recursos
- Configuración flexible según necesidades del proyecto
- Evita el problema de usar solo 20% pero consumir 100% de recursos

