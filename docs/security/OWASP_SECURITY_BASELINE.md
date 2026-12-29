# Baseline OWASP de BlockTics

Este documento es la referencia vigente para revisiones de seguridad. Sustituye
las listas genéricas de planes antiguos que todavía describan microservicios,
Vue, Gateway o Keycloak como arquitectura operativa.

## Controles obligatorios

- **A01 Access Control:** permiso y tenant scope en cada endpoint y servicio.
- **A02 Cryptographic Failures:** BCrypt strength ≥12, claves JWT asimétricas,
  secretos fuera de Git y TLS en producción.
- **A03 Injection:** consultas parametrizadas, validación server-side y
  sanitización de HTML/URL/path.
- **A04 Insecure Design:** rate limiting, lockout, MFA, límites de tamaño y
  threat model para capacidades externas.
- **A05 Security Misconfiguration:** CSP, HSTS, headers, CORS/CSRF por perfil y
  actuator restringido.
- **A07 Authentication Failures:** expiración, rotación de refresh tokens,
  blacklist/logout, introspection segura y JWKS.
- **A08 Software/Data Integrity:** dependencias fijadas, firma de plugins y
  verificación de artefactos.
- **A09 Logging Failures:** auditoría útil sin passwords, hashes, tokens,
  secretos MFA ni PII innecesaria.
- **A10 SSRF:** allowlist de destinos, timeouts, bloqueo de metadata endpoints y
  no aceptar URLs arbitrarias sin validación.

## Reglas no negociables

1. El `instanceId` autorizado procede del JWT/contexto autenticado.
2. Ningún log contiene un token JWT completo, password, hash, secreto TOTP,
   cookie completa o PII innecesaria.
3. Ningún endpoint público queda sin rate limiting o una justificación escrita.
4. CSRF se protege en sesiones/cookies; no se desactiva globalmente por comodidad.
5. Las excepciones de seguridad requieren test de regresión y aprobación SEC.

## Evidencia mínima por cambio

Threat model o justificación, tests positivos y negativos, diff revisado por
`owasp-specialist`, resultado de scans aplicables y actualización de la matriz
de realidad.
