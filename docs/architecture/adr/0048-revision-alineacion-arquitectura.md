# ADR-0048: Revisión de Alineación con Arquitectura Inicial

## Estado

Aceptado

## Fecha

2025-01-11

## Contexto

Con la implementación de encriptación de datos de usuario (ADR-0045), optimizaciones de búsquedas (ADR-0046) y mejoras de resiliencia (ADR-0047), es crítico revisar que todo esté alineado con el planteamiento inicial de arquitectura.

**Objetivo:**
- Verificar que la implementación sigue el planteamiento inicial
- Identificar desviaciones o inconsistencias
- Decidir si cambiar el planteamiento o adaptar la implementación
- Asegurar coherencia arquitectónica

## Revisión de Alineación

### 1. Encriptación de Datos de Usuario (ADR-0045)

#### Planteamiento Inicial

**Según ADR-0045:**
- Encriptar solo datos de usuario (`profile_data`, `preferences`)
- Almacenar DEKs en Keycloak como atributos personalizados
- Datos encriptados almacenados en BD de BlockTics
- Proceso: Generar DEK → Encriptar datos → Encriptar DEK con KEK → Almacenar DEK en Keycloak → Almacenar datos encriptados en BD

#### Implementación Actual

**✅ Alineado:**
- ✅ DEKs almacenadas en Keycloak como atributos personalizados
- ✅ Caché en memoria local (sin infraestructura adicional)
- ✅ Rate limiting implementado
- ✅ Validación de integridad con HMAC
- ✅ Circuit Breaker y Retry para Keycloak

**⚠️ Desviación Identificada:**

**Problema:** Los datos encriptados (`profile_data` y `preferences`) se almacenan actualmente como JSONB en la tabla `users`, pero según el planteamiento inicial deberían almacenarse en la tabla `encrypted_fields` o como BYTEA encriptado.

**Análisis:**
- **Opción A (Actual)**: `profile_data` y `preferences` como JSONB en `users` (no encriptado actualmente)
- **Opción B (Planteamiento)**: Datos encriptados en `encrypted_fields` o como BYTEA encriptado

**Decisión:** Adaptar implementación al planteamiento inicial.

**Razón:**
1. **Seguridad**: Separar datos encriptados de datos no encriptados
2. **Consistencia**: Usar la misma estrategia que otros datos sensibles
3. **Auditoría**: Facilita auditoría de accesos a datos encriptados
4. **Escalabilidad**: Permite optimizaciones específicas para datos encriptados

**Implementación Propuesta:**
```java
// Almacenar datos encriptados en tabla encrypted_fields
// users.profile_data y users.preferences se mantienen como NULL
// Los datos encriptados se almacenan en encrypted_fields con:
// - entity_type = "USER"
// - entity_id = userId
// - field_name = "profile_data" o "preferences"
```

### 2. Optimizaciones de Búsquedas (ADR-0046)

#### Planteamiento Inicial

**Según ADR-0046:**
- Proyecciones JPA para listados (sin datos encriptados)
- DTOs diferenciados (Summary vs Detail)
- Lazy loading de datos encriptados
- Caché de listados

#### Implementación Actual

**✅ Alineado:**
- ✅ Proyecciones JPA implementadas
- ✅ DTOs diferenciados (UserSummaryDto, UserDetailDto)
- ✅ Lazy loading preparado
- ✅ Métodos optimizados en servicio

**⚠️ Desviación Menor:**

**Problema:** `findDetailById()` actualmente retorna datos sin desencriptar (temporalmente).

**Decisión:** Implementar desencriptación real cuando se integre con `encrypted_fields`.

**Razón:** Es un TODO pendiente, no una desviación del planteamiento.

### 3. Resiliencia y Manejo de Fallos (ADR-0047)

#### Planteamiento Inicial

**Según ADR-0047:**
- Validaciones exhaustivas
- Circuit Breaker y Retry
- Fallbacks cuando sea posible
- Límites de recursos
- Logging y auditoría

#### Implementación Actual

**✅ Alineado:**
- ✅ Validaciones exhaustivas implementadas
- ✅ Circuit Breaker y Retry implementados
- ✅ Fallbacks preparados (BD pendiente)
- ✅ Límites de recursos implementados
- ✅ Logging y auditoría completos

**⚠️ Desviación Menor:**

**Problema:** Fallback a BD no está completamente implementado (retorna null).

**Decisión:** Implementar fallback real cuando se integre con `encrypted_fields`.

**Razón:** Es un TODO pendiente, no una desviación del planteamiento.

## Desviaciones Identificadas

### 1. Almacenamiento de Datos Encriptados

**Problema Principal:**
- Los datos encriptados (`profile_data` y `preferences`) se almacenan actualmente como JSONB en la tabla `users`
- Según el planteamiento inicial, deberían almacenarse en la tabla `encrypted_fields` o como BYTEA encriptado

**Impacto:**
- **Seguridad**: Datos encriptados mezclados con datos no encriptados
- **Consistencia**: Diferente estrategia que otros datos sensibles
- **Auditoría**: Más difícil auditar accesos a datos encriptados
- **Rendimiento**: No se pueden optimizar consultas excluyendo datos encriptados

**Decisión:** Adaptar implementación al planteamiento inicial.

**Cambios Necesarios:**
1. Modificar `UserEncryptionService` para almacenar datos encriptados en `encrypted_fields`
2. Modificar `User` entity para mantener `profile_data` y `preferences` como NULL
3. Actualizar `findDetailById()` para obtener datos desde `encrypted_fields` y desencriptarlos
4. Actualizar métodos de creación/actualización para usar `encrypted_fields`

### 2. Estructura de Datos Encriptados

**Problema:**
- Actualmente `profile_data` y `preferences` son `Map<String, Object>` (JSONB)
- Para encriptación, deben convertirse a String (JSON) antes de encriptar
- Los datos encriptados deben almacenarse como BYTEA

**Decisión:** Adaptar implementación para:
1. Convertir `Map<String, Object>` a JSON String antes de encriptar
2. Almacenar datos encriptados como BYTEA en `encrypted_fields`
3. Desencriptar y convertir de vuelta a `Map<String, Object>` cuando se necesite

## Plan de Corrección

### Fase 1: Adaptar Almacenamiento de Datos Encriptados

1. **Modificar UserEncryptionService**:
   - Agregar métodos para almacenar/recuperar datos desde `encrypted_fields`
   - Convertir `Map<String, Object>` a JSON String antes de encriptar
   - Almacenar datos encriptados como BYTEA en `encrypted_fields`

2. **Modificar User Entity**:
   - Mantener `profile_data` y `preferences` como NULL en BD
   - Usar `@Transient` o campos calculados para datos desencriptados

3. **Actualizar Servicios**:
   - Modificar `KeycloakUserService` para usar `UserEncryptionService` al guardar/actualizar
   - Modificar `findDetailById()` para obtener y desencriptar datos desde `encrypted_fields`

### Fase 2: Implementar Fallback Real a BD

1. **Implementar getDEKFromDatabase()**:
   - Buscar DEK en `encrypted_fields` con `entity_type = "USER"` y `field_name = "dek"`
   - Desencriptar DEK con KEK
   - Retornar DEK desencriptada

2. **Validar Fallback**:
   - Tests de fallback cuando Keycloak no está disponible
   - Validar que fallback funciona correctamente

### Fase 3: Migración de Datos Existentes

1. **Script de Migración**:
   - Migrar datos existentes de `users.profile_data` y `users.preferences` a `encrypted_fields`
   - Generar DEKs para usuarios existentes
   - Almacenar DEKs en Keycloak

2. **Validación**:
   - Verificar que todos los datos se migraron correctamente
   - Validar que desencriptación funciona con datos migrados

## Consecuencias

### Positivas

1. **Seguridad Mejorada**:
   - Datos encriptados separados de datos no encriptados
   - Consistencia con otros datos sensibles
   - Mejor auditoría de accesos

2. **Rendimiento**:
   - Consultas más rápidas (no cargan datos encriptados)
   - Optimizaciones específicas para datos encriptados

3. **Escalabilidad**:
   - Mejor gestión de datos encriptados
   - Facilita rotación de claves

### Negativas

1. **Complejidad Adicional**:
   - Requiere modificar servicios existentes
   - Migración de datos existentes

2. **Tiempo de Implementación**:
   - Requiere desarrollo adicional
   - Tests exhaustivos

## Decisión Final

**Adaptar implementación al planteamiento inicial** porque:

1. **Seguridad**: Mejor separación de datos encriptados
2. **Consistencia**: Misma estrategia que otros datos sensibles
3. **Escalabilidad**: Mejor gestión a largo plazo
4. **Auditoría**: Facilita auditoría de accesos

**Cambios Principales:**
1. Almacenar datos encriptados en `encrypted_fields` en lugar de `users.profile_data` y `users.preferences`
2. Mantener `users.profile_data` y `users.preferences` como NULL
3. Implementar conversión JSON ↔ String para encriptación
4. Implementar fallback real a BD

## Referencias

- [ADR-0045: Encriptación de Datos de Usuario con Claves en Keycloak](./0045-encriptacion-datos-usuario-keycloak.md)
- [ADR-0046: Optimización de Búsquedas de Usuarios con Datos Encriptados](./0046-optimizacion-busquedas-usuarios-encriptados.md)
- [ADR-0047: Revisión de Resiliencia y Manejo de Fallos](./0047-revision-resiliencia-fallos.md)
- [ADR-0030: Encriptación de Datos Sensibles](./0030-encriptacion-datos-sensibles.md)

