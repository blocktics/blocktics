# Problemas comunes en desarrollo

Para un servidor, ver el [runbook de producción](../runbooks/TROUBLESHOOTING_RUNBOOK.md). Los comandos de `docker compose` usan
`infrastructure/docker/compose/docker-compose.dev.yml`:

```bash
C="docker compose -f infrastructure/docker/compose/docker-compose.dev.yml"
```

## Compilar y arrancar

| Síntoma | Solución |
|---------|----------|
| `UnsupportedClassVersionError` | El JAR exige Java 25. Usar ese JDK, no el del `PATH` si es otro |
| `Unable to establish loopback connection` (Windows) | Añadir `-Djdk.net.unixdomain.tmpdir=C:/Temp` |
| `gradlew` falla con rutas con espacios | Usar rutas sin espacios en sus argumentos |
| Los tests de integración fallan al empezar | Testcontainers necesita Docker en marcha |
| `ClassNotFoundException: com.fasterxml.jackson.databind…` | Código o plugin de la generación 1.x ([migración](../development/SPRING_BOOT_4_MIGRATION.md)) |

## Un puerto está ocupado

Los habituales son 8081 (core), 5432 (PostgreSQL), 6379 (Redis) y 9200 (OpenSearch, opcional).

```powershell
Get-NetTCPConnection -LocalPort 8081 -State Listen | Select-Object OwningProcess
```

```bash
ss -ltnp | grep :8081
```

Identificar el proceso antes de cerrarlo: puede ser otro proyecto.

## Base de datos

```bash
$C logs postgres
$C exec postgres psql -U blocktics -d blocktics_dev \
  -c "SELECT version, description, success FROM blocktics_schema_history ORDER BY installed_rank DESC LIMIT 5;"
```

- **Checksum distinto:** se editó una migración ya aplicada. Restaurarla y crear otra con el número siguiente.
- **Empezar de cero:** `$C down -v` borra **todos** los datos locales, incluidas las imágenes.

## Acceso

- **Cuenta bloqueada:** esperar 15 minutos.
- **MFA:** el perfil `dev` lo tiene desactivado. En los demás, revisar la hora del equipo y del teléfono.
- **Quitar el MFA propio:** desde el panel, o por la API con un código válido:

  ```bash
  curl -X DELETE -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
    -d '{"mfaCode":"123456"}' http://localhost:8081/api/v1/auth/mfa
  ```

- **La sesión se cierra al abrir otro portal en `localhost`:** comparten la cookie. Definir un `SESSION_COOKIE_NAME` por portal.

## Un plugin no carga

1. Está en `plugins/enabled/`, y su `MANIFEST.MF` lleva `Plugin-Id`, `Plugin-Version` y `Spring-Boot-Version: 4.x`.
2. El log explica el rechazo: buscar el identificador del plugin.
3. Si dice que es incompatible, recompilarlo contra el SDK 2.x ([estándar](../guides/PLUGIN_STANDARD.md)).

## Los estilos no cambian

Tailwind se compila aparte: ejecutar el comando `tailwindcss … --watch` de [AGENTS.md](../../AGENTS.md#comandos).
