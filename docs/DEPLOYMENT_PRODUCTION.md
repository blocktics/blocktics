# Despliegue en producción

BlockTics se despliega como **un solo contenedor** (`blocktics-core`) con PostgreSQL y Redis, detrás de un proxy inverso
que termina el TLS. El detalle de cada variable está en el
[README de Docker Compose](../infrastructure/docker/compose/README.md).

## Qué compose usar

| Archivo | Cuándo |
|---------|--------|
| `docker-compose.production.yml` | **Un servidor.** Es el que sigue esta guía |
| `docker-compose.swarm.yml` | Docker Swarm: usa redes `overlay` y etiquetas de nodo. Sus variables de base son `DB_USER` y `DB_PASSWORD` |

Con cualquiera de los dos, una sola réplica del core ([motivos](../infrastructure/docker/compose/README.md#réplicas)).

## Primera instalación

Desde `infrastructure/docker/compose/`:

1. **Variables.** Copiar `env.example` como `.env.production` (está fuera de git) y definir al menos:

   | Variable | Valor |
   |----------|-------|
   | `POSTGRES_PASSWORD`, `REDIS_PASSWORD` | Contraseñas propias de este servidor |
   | `JWT_ACTIVE_KID`, `JWT_PRIVATE_KEY_BASE64` | Clave de firma: [cómo generarla](../infrastructure/docker/compose/README.md#variables-requeridas-en-producción) |
   | `BLOCKTICS_SETUP_TOKEN` | Código para crear el primer administrador (`openssl rand -hex 16`) |
   | `BLOCKTICS_BACKUP_KEY` | Clave de los respaldos programados (`openssl rand -base64 32`). Guardar una copia fuera del servidor |
   | `BLOCKTICS_IP_HASH_KEY` | Clave que oculta las IP guardadas por el chat y Feedback (`openssl rand -base64 32`). Sin ella se genera una en Redis; si se pierde o cambia, quien ya votó de forma anónima puede votar otra vez |
   | `IMAGE_TAG` | Una etiqueta por versión, para poder volver atrás |

2. **Construir y arrancar:**

   ```bash
   docker compose -f docker-compose.production.yml --env-file .env.production up -d --build
   docker compose -f docker-compose.production.yml --env-file .env.production ps
   ```

3. **Proxy.** Instalar uno con HTTPS a partir de [nginx.conf](../infrastructure/docker/compose/nginx/nginx.conf). El puerto
   8081 solo escucha en `127.0.0.1`; si el proxy está en otro equipo, ver `BLOCKTICS_BIND_ADDRESS`.
4. **Administrador.** Abrir `/setup`, escribir el código y completar los pasos. Después, vaciar `BLOCKTICS_SETUP_TOKEN` y
   repetir `up -d`.
5. **Respaldos.** Activar los [programados](runbooks/OPERATIONS_RUNBOOK.md#respaldos-programados) y programar el completo.
6. **Verificar** con la lista de abajo.

## Actualizar

1. Probar la versión en [staging](environments/staging/STAGING-README.md).
2. Hacer el [respaldo completo](runbooks/OPERATIONS_RUNBOOK.md#respaldo-completo).
3. Cambiar `IMAGE_TAG` y repetir `up -d --build`. Flyway aplica las migraciones al arrancar.
4. Verificar. Hay un corte breve mientras el contenedor se reemplaza, y los usuarios del panel vuelven a iniciar sesión.

## Volver a la versión anterior

Con el `IMAGE_TAG` anterior, cuya imagen sigue en el servidor:

```bash
docker compose -f docker-compose.production.yml --env-file .env.production up -d --no-build
```

Las migraciones no se deshacen. Si la versión nueva aplicó alguna, [restaurar también la base](runbooks/OPERATIONS_RUNBOOK.md#restaurar)
del respaldo previo; se pierde lo escrito desde entonces.

## Verificación

- [ ] `curl -fsS http://127.0.0.1:8081/actuator/health` responde `UP` en el servidor
- [ ] El dominio abre por HTTPS y el puerto 8081 no responde desde fuera
- [ ] `docker exec blocktics-core-prod java -version` muestra `25.0.5.1` o superior
- [ ] No aparece `SEGURIDAD` en el log. Si aparece, cambiar la contraseña de esa cuenta cuanto antes
- [ ] Se entra al panel con contraseña y código MFA
- [ ] Las imágenes y los plugins siguen ahí
- [ ] Hay un respaldo reciente y se ha probado a restaurarlo

## Lo que no está resuelto

- **Alta disponibilidad:** no se admiten varias réplicas del core.
- **Métricas:** el core no publica métricas para Prometheus. La vigilancia mínima es consultar `/actuator/health`.
- **Respaldo de PostgreSQL:** hay que programarlo en el servidor; los compose no lo incluyen.
