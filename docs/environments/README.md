# Entornos

| Entorno | Perfil | Cómo se levanta | Guía |
|---------|--------|-----------------|------|
| Desarrollo | `dev` | `docker-compose.dev.yml`, o la infraestructura en Docker y el JAR a mano | [README de Docker Compose](../../infrastructure/docker/compose/README.md) y [comandos](../../AGENTS.md#comandos) |
| Pruebas | — | `./gradlew check`: Testcontainers crea PostgreSQL y Redis | [Estrategia de testing](../architecture/adr/0013-estrategia-testing.md) |
| Staging | `staging` | `docker-compose.staging.yml` | [Staging](./staging/STAGING-README.md) |
| Producción | `prod` | `docker-compose.production.yml` | [Despliegue](../DEPLOYMENT_PRODUCTION.md) |

## Reglas

- Cada entorno tiene sus propias contraseñas y su propia clave JWT.
- Los secretos llegan por variables de entorno y nunca se versionan. Las plantillas son `env.example` y `env.staging.example`.
- `application-prod.yml` falla al arrancar si falta una credencial, en lugar de usar un valor por defecto.
- Una variable nueva se añade al compose, a la plantilla y al README en el mismo cambio.
