# Runbook de operaciones

Tareas habituales en un servidor con `docker-compose.production.yml`. Para instalar o actualizar, ver
[Despliegue en producción](../DEPLOYMENT_PRODUCTION.md); si algo falla, el
[runbook de problemas](./TROUBLESHOOTING_RUNBOOK.md).

Los comandos se ejecutan desde `infrastructure/docker/compose/` y usan este atajo:

```bash
C="docker compose -f docker-compose.production.yml --env-file .env.production"
```

Si cambiaste `POSTGRES_USER` o `POSTGRES_DB`, ajusta `blocktics` y `blocktics_prod` en los ejemplos.

## Revisión diaria

```bash
$C ps                                                      # todos "healthy"
curl -fsS http://127.0.0.1:8081/actuator/health
$C logs --since 24h blocktics-core | grep -E 'ERROR|SEGURIDAD'
docker stats --no-stream
df -h
```

## Respaldos

El panel, en **Respaldos** (`/admin/backups`), exporta la configuración y los datos de los módulos
([ADR-0060](../architecture/adr/0060-estandar-respaldos-modulos-y-configuracion.md)). No incluye contraseñas, así que
**no sustituye** al respaldo completo.

### Respaldos programados

1. Definir `BLOCKTICS_BACKUP_KEY` en el `.env` (`openssl rand -base64 32`) y ejecutar `up -d`. Guardar una copia de la clave
   fuera del servidor: sin ella los respaldos no se pueden abrir.
2. Activarlos en `/admin/backups`. Se ejecutan a las 03:00 UTC; la hora se cambia con `BLOCKTICS_BACKUP_SCHEDULE_CRON`.
3. Al día siguiente, comprobar que aparece uno en la lista. Si falla, el motivo está en el log del core.

Se guardan junto a los archivos del CMS: en `/app/media`, o en S3 o SeaweedFS si se definen las variables
`BLOCKTICS_MEDIA_S3_*`. En el primer caso quedan en el mismo servidor, así que conviene descargarlos o copiarlos fuera.

**Restaurarlos desde el panel** (`/admin/backups`): se sube el archivo, se revisa la simulación y se aplica. Crea lo que
falta y devuelve lo existente a como estaba en el respaldo; no borra nada. Si algo falla, no se aplica ningún cambio.

- Recupera ajustes, roles propios, sitios, plantillas, menús, tableros, definiciones de objetos y flujos. Con la casilla
  de datos marcada, también páginas, contenidos, archivos, registros de objetos, usuarios y ejecuciones de flujos.
- Los archivos multimedia solo se recuperan si el respaldo los incluyó.
- **Los usuarios recuperados no tienen contraseña ni MFA**: un administrador debe asignarles una contraseña nueva. Las
  cuentas que ya existen no se modifican, ni tampoco sus roles de instancia.
- Los roles y usuarios solo los restaura un ADMIN o SUPER_ADMIN; el rol SUPER_ADMIN, solo otro SUPER_ADMIN.
- Se puede restaurar en otra instancia u otro servidor: los identificadores se adaptan.
- **No incluye** credenciales, secretos, historial de versiones de contenidos, qué apps estaban activas ni los datos de las
  apps sin respaldo propio (`catalog`, `feedback`, `gamification`, `ai-assistant` y módulos externos). Para eso hace falta
  el respaldo completo.

### Respaldo completo

```bash
D=respaldo-$(date +%Y%m%d-%H%M); mkdir -m 700 "$D"
$C exec -T postgres pg_dump -U blocktics -d blocktics_prod -Fc > "$D/base.dump"
$C cp blocktics-core:/app/media "$D/media"
$C cp blocktics-core:/app/plugins "$D/plugins"
```

- Contiene datos personales: cifrarlo y guardarlo fuera del servidor.
- Guardar `.env.production` aparte, en un gestor de secretos.
- Si los archivos están en S3 o SeaweedFS, respaldarlos allí (`scripts/backup-seaweedfs.py`).

### Restaurar

Reemplaza los datos actuales. Hacer antes otro respaldo completo.

```bash
$C stop blocktics-core
$C exec -T postgres dropdb -U blocktics --force blocktics_prod
$C exec -T postgres createdb -U blocktics blocktics_prod
$C exec -T postgres pg_restore -U blocktics -d blocktics_prod --exit-on-error < "$D/base.dump"
$C cp "$D/media/." blocktics-core:/app/media
$C cp "$D/plugins/." blocktics-core:/app/plugins
$C start blocktics-core
$C exec -u root blocktics-core chown -R blocktics:blocktics /app/media /app/plugins
$C restart blocktics-core
```

La copia de archivos añade y reemplaza, pero no borra los que se crearon después del respaldo. Probar la restauración en
[staging](../environments/staging/STAGING-README.md) de forma periódica.

## Claves y contraseñas

- **Clave JWT:** [runbook de rotación](../security/JWT_KEY_ROTATION_RUNBOOK.md).
- **Usuario comprometido:** cambiar su contraseña en el panel. Cierra sus sesiones, invalida sus tokens de la API y quita
  sus passkeys.
- **Cuentas base:** fuera de desarrollo se desactivan si conservan la contraseña inicial (RULE-USER-004).

## Respuesta a un incidente

1. **Medir el alcance:** qué falla, desde cuándo y qué cambió antes.
2. **Guardar evidencia** antes de reiniciar: `$C logs --timestamps > incidente.log`.
3. **Contener:** volver a la [versión anterior](../DEPLOYMENT_PRODUCTION.md#volver-a-la-versión-anterior) o detener el core.
   Si hay un acceso indebido, cambiar contraseñas y rotar la clave JWT.
4. **Verificar** el servicio y vigilar el log.
5. **Documentar** la causa y añadirla al runbook de problemas.

## Mantenimiento

| Cada | Tarea |
|------|-------|
| Semana | Comprobar que hay respaldos y que el disco no se llena |
| Mes | Reconstruir la imagen para recibir parches del JDK y del sistema; revisar el vencimiento del certificado |
| Trimestre | Probar una restauración completa; revisar administradores y permisos |
