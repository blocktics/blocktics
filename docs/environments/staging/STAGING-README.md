# Entorno de staging

Sirve para probar una versión antes de llevarla a [producción](../../DEPLOYMENT_PRODUCTION.md). Lo define
`infrastructure/docker/compose/docker-compose.staging.yml`.

| Servicio | Contenedor | Puerto (solo en `127.0.0.1`) |
|----------|------------|------------------------------|
| `blocktics-core-staging` | `blocktics-core-staging` | 8081 |
| `postgres-staging` | `blocktics-postgres-staging` | 5433 |
| `redis-staging` | `blocktics-redis-staging` | 6380 |

Para llegar a PostgreSQL o Redis desde otro equipo, usar un túnel: `ssh -L 5433:127.0.0.1:5433 usuario@servidor`.

## Arrancar

Desde `infrastructure/docker/compose/`:

1. Copiar `env.staging.example` como `.env.staging` (está fuera de git).
2. Definir `POSTGRES_PASSWORD`, `JWT_ACTIVE_KID` y `JWT_PRIVATE_KEY_BASE64`, con valores **distintos de los de producción**.
3. Si la base es nueva, definir `BLOCKTICS_SETUP_TOKEN` para crear el administrador en `/setup`.
4. Construir y arrancar:

   ```bash
   docker compose -f docker-compose.staging.yml --env-file .env.staging up -d --build
   curl -fsS http://127.0.0.1:8081/actuator/health
   ```

## Operar

```bash
C="docker compose -f docker-compose.staging.yml --env-file .env.staging"
$C ps
$C logs -f blocktics-core-staging
$C restart blocktics-core-staging
$C down        # conserva los datos
```

`down -v` **borra** la base, las imágenes y los plugins de staging. Usarlo solo para empezar de cero.

## Diferencias con producción

- El perfil `staging` no tiene archivo propio: usa los valores de `application.yml`, no los de `application-prod.yml`. Por
  ejemplo, la cookie de sesión no fuerza `Secure`.
- Redis no tiene contraseña, por eso su puerto no debe salir del servidor.

## Antes de pasar a producción

- [ ] El core arranca y aplica las migraciones sobre una copia de los datos reales, tratada con el mismo cuidado que producción
- [ ] Se entra al panel con MFA
- [ ] Se crea, publica y ve una página
- [ ] Los plugins instalados cargan
- [ ] No hay errores nuevos en el log
