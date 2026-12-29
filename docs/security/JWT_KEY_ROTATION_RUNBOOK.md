# Runbook: rotación de claves JWT RSA

Baseline operativo: Java 25 / Spring Boot 3.5.16, modular monolith y RS256.

## Estados

1. **prepared**: la clave privada se carga desde un secret mount/gestor seguro;
   su pública ya aparece en JWKS, pero no firma tokens.
2. **active**: `activeKid` firma nuevos access y refresh tokens. Las claves
   anteriores permanecen verificables.
3. **retired**: la clave se elimina explícitamente del conjunto JWKS y deja de
   validar tokens.

## Procedimiento normal

1. Generar una RSA de al menos 2048 bits fuera del repositorio.
2. Ejecutar `JwtKeyRotationService.prepare(kid, privateKey, publicKey)` desde
   una operación administrativa autenticada. Nunca enviar el material por URL,
   body público, header, log o auditoría.
3. Verificar que el nuevo `kid` aparece en `/.well-known/jwks.json` y que el ETag
   cambió.
4. Ejecutar `activate(kid)`. La emisión cambia de forma atómica; los tokens
   firmados por la clave anterior continúan validando sin downtime.
5. Esperar como mínimo `refreshTtl + clockSkew + deploymentWindow`.
6. Ejecutar `retire(kid-anterior)` explícitamente. El servicio rechaza el retiro
   prematuro y nunca permite retirar la clave activa.

## Rollback

Ejecutar `rollback(kid-anterior)` mientras su clave privada continúe disponible
en el gestor seguro. Esto cambia la firma al kid anterior sin retirar ninguna
clave. Una clave configurada únicamente como pública no puede usarse para
rollback.

## Compromiso de clave

Detener la emisión del kid comprometido, activar una clave de contingencia,
mantener la evidencia del incidente y revocar sesiones/familias afectadas por
`jti`. El logout y la revocación almacenan únicamente el `jti`, con TTL igual al
tiempo restante; nunca se persiste el JWT completo.
