# ADR-0053: Identidad externa con JWT RS256, JWKS y rotación gradual

## Estado

Aceptado para diseño; implementación P0-05-02 a P0-05-04 pendiente.

## Fecha

2026-08-01

## Contexto

El `module-auth` actual firma tokens con HS256 y un secreto compartido. Ese
modelo obliga a cada consumidor a conocer material capaz de firmar, no ofrece
JWKS ni `kid`, y no permite una rotación externa verificable. La revocación
existente está basada en el token completo y la validación de refresh todavía
no separa access tokens de refresh tokens.

La plataforma sigue siendo un único modular monolith con Java 17 y Spring Boot
3.4.5. Los consumidores externos usarán REST `/api/v1/`, no accederán a
PostgreSQL y no podrán controlar el `instanceId` mediante URL, body o headers.

## Decisión

### Algoritmo y claims

- Firmar exclusivamente con **RS256** y claves RSA de al menos 2048 bits.
- Incluir `kid` en el header y rechazar algoritmos distintos de RS256, `none`,
  `kid` ausente o desconocido.
- Emitir como mínimo `iss`, `aud`, `sub`, `jti`, `iat`, `exp`, `instanceId` y
  `token_type` (`access` o `refresh`).
- Validar issuer, audience, expiración y clock skew configurado. Access y
  refresh tendrán validadores y TTL distintos.
- El tenant autorizado se deriva del contexto autenticado; un valor enviado por
  el cliente nunca puede sustituirlo.
- La emisión, refresh e introspection resuelven el tenant desde la asociación
  servidor-usuario/cliente ya autorizada. No existe token exchange que acepte
  `instanceId` externo; la autorización es deny-by-default y cada endpoint
  aplica permisos/scopes además del tenant scope.

### Almacenamiento y exposición

- La clave privada activa se carga desde un secret mount o gestor de secretos,
  nunca desde Git, YAML versionado, logs o JWKS.
- El key store mantiene la clave privada activa y las claves públicas de
  transición. Solo se publica material público RSA (`n`, `e`, `kid`, `kty`,
  `alg`, `use`) en `GET /.well-known/jwks.json`.
- JWKS será público, cacheable con `Cache-Control` corto y `ETag`, sin PII ni
  detalles del almacenamiento.

### Activación, rotación y retiro

1. Cargar la nueva clave en estado preparada y comprobar formato, tamaño y
   correspondencia pública/privada.
2. Publicar su clave pública en JWKS sin usarla todavía para firmar.
3. Activar el nuevo `kid` para emisión.
4. Mantener la clave anterior durante `refreshTtl + clockSkew` y la ventana de
   despliegue de consumidores.
5. Retirar la anterior solo cuando no existan tokens válidos que deban
   verificarse con ella, registrando la operación en auditoría.

La rotación no revoca automáticamente tokens válidos. La revocación se realiza
por `jti` y familia de refresh tokens, con TTL igual al tiempo restante.

### Revocación y rollback

- Redis almacena revocaciones por `jti` y familias de refresh con operaciones
  atómicas (compare-and-set/Lua) y TTL. Una carrera entre dos refresh del mismo
  `jti` solo puede consumir uno; el segundo revoca la familia. Un fallo de Redis
  no puede convertir un token revocado en válido en endpoints protegidos:
  se aplica fail-closed.
- Un refresh token es de un solo uso. Su reutilización revoca la familia.
- Rollback normal: volver el `activeKid` al `kid` RSA anterior y conservar su
  clave privada de forma segura hasta cerrar la ventana definida.
- No se mantiene HS256 como fallback permanente. Una compatibilidad temporal
  requiere feature flag, fecha de expiración, auditoría y eliminación
  planificada.

### Abuso, límites y auditoría

- Login, refresh e introspection requieren rate limiting por IP, cliente y
  usuario cuando exista; los límites y respuestas `429` se configuran por
  entorno y se prueban contra bypasses. JWKS requiere límites de tamaño y
  protección de disponibilidad aunque sea público.
- El `jti` se genera con aleatoriedad criptográfica y se persiste como referencia
  técnica; nunca se registra el JWT. Auditoría incluye actor técnico, tenant
  resuelto, `kid`, operación, resultado, timestamp y request ID, con retención y
  acceso restringidos. `Authorization`, refresh tokens, secretos y PII quedan
  redactados.
- Ante compromiso de clave: detener emisión del `kid`, retirar su clave del JWKS
  según procedimiento de emergencia, revocar sesiones/familias afectadas,
  activar el `kid` de contingencia y conservar evidencia del incidente.

### Despliegue por fases

1. Desplegar verificadores compatibles con `kid` y JWKS.
2. Publicar y comprobar JWKS.
3. Activar emisión RS256 con el nuevo `kid`.
4. Monitorizar validaciones, refresh, revocaciones y errores de consumidores.
5. Retirar HS256 y documentar la evidencia del cambio.

## Alternativas consideradas

- **Mantener HS256:** rechazado; comparte capacidad de firma y no resuelve la
  confianza con consumidores externos.
- **Keycloak o proveedor externo:** rechazado; contradice la arquitectura
  nativa vigente y añade un servicio no aprobado.
- **Spring Cloud Gateway:** rechazado; no existe Gateway ni HTTP interno.
- **RS512/ES256:** no seleccionados para este baseline; RS256 ofrece amplia
  interoperabilidad con JJWT/JWK.

## Consecuencias

### Positivas

- Los consumidores solo reciben claves públicas.
- La rotación y la transición son verificables sin downtime.
- `kid`, issuer, audience, tipo y tenant forman parte de la validación.
- La revocación por `jti` evita almacenar tokens completos.

### Negativas

- Se requiere un key store seguro, sincronización de configuración y runbook.
- JWKS necesita estrategia de caché y manejo de claves anteriores.
- Redis pasa a ser crítico para revocación y refresh rotation.
- La migración HS256 requiere una ventana controlada y telemetría.

## Criterios de aceptación

- Tests positivos y negativos de algoritmo, `kid`, issuer, audience, expiry,
  clock skew, tipo, tenant y revocación.
- Tests que demuestren que JWKS no expone claves privadas.
- Prueba de rotación sin downtime y rollback en staging.
- Threat model aprobado y sin secretos versionados.

## Referencias

- [Baseline OWASP](../../security/OWASP_SECURITY_BASELINE.md)
