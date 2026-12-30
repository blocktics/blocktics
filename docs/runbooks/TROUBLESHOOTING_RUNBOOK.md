# Runbook de problemas en producción

Diagnóstico para `docker-compose.production.yml`. Los comandos usan el atajo `$C` del
[runbook de operaciones](./OPERATIONS_RUNBOOK.md). Para desarrollo local, ver
[Problemas comunes](../troubleshooting/TROUBLESHOOTING.md).

## El sitio no responde (502, 503, 504)

```bash
$C ps
curl -i http://127.0.0.1:8081/actuator/health
$C logs --tail=200 blocktics-core
```

| Qué se ve | Causa probable | Qué hacer |
|-----------|----------------|-----------|
| El health responde `UP` | El fallo está en el proxy | `nginx -t`, su log y el certificado |
| No responde y el proxy está en otro equipo | El puerto 8081 solo escucha en local | Ajustar `BLOCKTICS_BIND_ADDRESS` y el firewall |
| El core reinicia en bucle | Falla el arranque | Sección siguiente |
| `postgres` o `redis` no están `healthy` | Disco lleno o contraseña cambiada | `$C logs postgres redis` y `df -h` |

## El core no arranca

| Mensaje | Solución |
|---------|----------|
| `Defina POSTGRES_PASSWORD…` o similar | Falta esa variable, o no se pasó `--env-file .env.production` |
| Error al leer la clave JWT | `JWT_PRIVATE_KEY_BASE64` debe ser PKCS#8 en DER y base64, en una línea; no el PEM completo |
| `password authentication failed` | PostgreSQL solo usa `POSTGRES_PASSWORD` al crear el volumen. Para cambiarla después, `ALTER USER` |
| Error de Flyway | Ver [Migraciones](#migraciones) |
| `OOMKilled` en `docker inspect` | Subir el límite de memoria del compose |

### Migraciones

```bash
$C exec postgres psql -U blocktics -d blocktics_prod \
  -c "SELECT installed_rank, version, description, success FROM blocktics_schema_history ORDER BY installed_rank DESC LIMIT 5;"
```

Algunas apps tienen la suya (`bt_ai_schema_history`, `bt_notif_schema_history`…). No borrar filas ni editar una migración ya aplicada. Si una falla al actualizar,
[volver a la versión anterior](../DEPLOYMENT_PRODUCTION.md#volver-a-la-versión-anterior).

## Acceso al panel

| Síntoma | Causa y solución |
|---------|------------------|
| "Cuenta bloqueada" | Cinco intentos fallidos: se libera sola a los 15 minutos (RULE-AUTH-002) |
| Muchos usuarios bloqueados a la vez | Comparten la IP de una CDN: definir `BLOCKTICS_TRUSTED_PROXIES` |
| Vuelve a `/login` sin error | El proxy no envía `X-Forwarded-Proto: https`, y la cookie es `Secure` |
| Vuelve a `/login?expired` | Superó el máximo de sesiones; se cerró la más antigua (RULE-SESSION-001). Las páginas públicas se siguen viendo |
| El código MFA no vale | Revisar la hora del servidor (`date`) y del teléfono, o usar un código de respaldo |
| Todos salen tras un despliegue | Es normal: las sesiones viven en la memoria del proceso |
| No aparece "Entrar con passkey" | El dominio no coincide con `BLOCKTICS_PASSKEYS_RP_ID` |

## La API responde 401 o 403

- **401 tras una actualización o un cambio de contraseña:** el token dejó de valer; iniciar sesión otra vez.
- **401 al renovar:** cada token de renovación sirve una sola vez. Guardar siempre el último.
- **403:** falta el permiso `modulo:recurso:accion` ([ADR-0057](../architecture/adr/0057-permisos-por-accion-y-alcance-por-sitio.md)).
- **Un administrador no puede entrar por la API:** debe configurar MFA en el panel, o revisar `BLOCKTICS_MFA_ENFORCE_API`.

## Lentitud, CPU o memoria

```bash
docker stats --no-stream
# Consultas activas desde hace más de 5 segundos
$C exec postgres psql -U blocktics -d blocktics_prod -c "SELECT pid, now() - query_start AS duracion, state, left(query, 100)
  FROM pg_stat_activity WHERE state <> 'idle' AND now() - query_start > interval '5 seconds' ORDER BY 2 DESC;"
# Volcado de hilos: se escribe en el log del contenedor, sin detener el core
docker kill --signal=QUIT blocktics-core-prod && $C logs --tail=2000 blocktics-core > hilos.txt
```

Si falta capacidad, dar más CPU y memoria al contenedor; no subir el número de réplicas.

## Archivos o plugins desaparecidos

- Comprobar que los volúmenes siguen montados: `docker inspect -f '{{json .Mounts}}' blocktics-core-prod`.
- `down -v` los borra. Recuperarlos del [respaldo](./OPERATIONS_RUNBOOK.md#restaurar).
- Un plugin presente que no carga suele ser incompatible: debe declarar `Spring-Boot-Version: 4.x`
  ([estándar de plugins](../guides/PLUGIN_STANDARD.md)).

## Ver más detalle en el log

Definir `LOGGING_LEVEL_IO_BLOCKTICS: DEBUG` en el compose, ejecutar `up -d` y volver a `INFO` al terminar.
