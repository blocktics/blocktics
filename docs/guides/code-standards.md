# Estándares de Código - BlockTics

Esta guía describe los estándares de código para BlockTics, enfatizando en legibilidad, escalabilidad y manejo robusto de errores.

## Principios Fundamentales

### 1. Legibilidad
- Código debe ser fácil de leer y entender
- Nombres descriptivos y claros
- Funciones pequeñas y enfocadas
- Comentarios útiles (explicar "por qué", no "qué")

### 2. Escalabilidad
- Código modular y reutilizable
- Interfaces claras
- Separación de responsabilidades
- Principios SOLID

### 3. Concisión
- Código lo más corto posible sin afectar legibilidad
- Evitar redundancia
- Usar expresiones modernas cuando mejoran legibilidad
- No sacrificar claridad por brevedad

### 4. Manejo de Errores
- Cada capa maneja sus propios errores
- Validaciones en cada capa
- Evitar errores no controlados
- Mensajes de error claros y accionables

## Convenciones de Nombres

### Clases
- Sustantivos en PascalCase: `ContentService`, `UserRepository`
- Interfaces: `ContentRepository`, `Configurable`

### Métodos
- Verbos en camelCase: `getContent()`, `createContent()`, `validateContent()`
- Booleanos: `isPublished()`, `hasPermission()`, `canEdit()`

### Variables
- Sustantivos en camelCase: `contentId`, `pageTitle`, `userName`
- Constantes: `MAX_CONTENT_SIZE`, `DEFAULT_TIMEOUT`

## Estructura de Código

### Funciones Pequeñas
- Máximo 50 líneas
- Una responsabilidad
- Nombres descriptivos

### Clases Enfocadas
- Máximo 500 líneas
- Una responsabilidad principal
- Métodos relacionados

### Complejidad
- Complejidad ciclomática < 10
- Evitar anidación profunda
- Extraer funciones cuando sea necesario

## Manejo de Errores

### Frontend (JavaScript)
- Error boundaries para componentes
- Clases de error personalizadas
- Manejo robusto de APIs
- Retry logic para errores recuperables

### Backend (Java)
- Global exception handler
- Excepciones personalizadas
- Logging detallado
- No exponer detalles internos en producción

## Validaciones

### Multi-Capa
1. Frontend: Validación para UX
2. API Layer: Validación de seguridad
3. Business Logic: Validación de reglas de negocio
4. Data Access: Validación de integridad
5. Database: Constraints como última línea

## Referencias

- [ADR-0026: Principios de Código Limpio](../architecture/adr/0026-codigo-limpio-legible.md)
- [ADR-0027: Manejo de Errores Robusto](../architecture/adr/0027-manejo-errores-robusto.md)
- [ADR-0028: Validaciones en Cada Capa](../architecture/adr/0028-validaciones-por-capa.md)

