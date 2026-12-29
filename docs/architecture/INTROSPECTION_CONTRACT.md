# Contrato de introspection JWT

## `POST /api/v1/auth/introspect`

Endpoint para clientes externos confidenciales. El cliente se autentica con
HTTP Basic usando `JWT_INTROSPECTION_CLIENT_ID` y
`JWT_INTROSPECTION_CLIENT_SECRET`, configurados fuera del repositorio. El body
solo admite el campo `token`; campos como `instanceId` se rechazan.

```json
{ "token": "<JWT>" }
```

Un token válido devuelve `200` y únicamente claims técnicos, sin email,
username, `instanceId`, secretos ni el JWT:

```json
{
  "active": true,
  "token_type": "Bearer",
  "issuer": "https://auth.example.test",
  "subject": "<user-uuid>",
  "aud": ["blocktics-external"],
  "exp": 1780000000,
  "iat": 1779999100,
  "jti": "<uuid>"
}
```

Tokens inválidos, expirados, con `kid` desconocido, algoritmo distinto de
RS256, issuer/audience incorrectos, clock skew excedido, tipo `refresh` o
revocados devuelven `200 {"active":false}` sin revelar la causa. Un cliente no
autorizado devuelve `401`; el límite por cliente e IP devuelve `429`.

La verificación exige `kid`, RS256, issuer, audience, `exp`, `iat`, `jti`,
`sub`, `instanceId` y `token_type=access`. La consulta de revocación por `jti`
es fail-closed si Redis no está disponible. No se acepta tenant desde URL,
query, body o headers y no se registra el token completo.
