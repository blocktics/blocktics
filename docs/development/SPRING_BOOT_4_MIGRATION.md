# Migrar a la generación 2.x

BlockTics 2.x usa Java 25, Spring Boot 4.2 y Jackson 3. Los plugins compilados para 1.x (Spring Boot 3.5) no cargan: hay que
recompilarlos con `blocktics-sdk` 2.x. La decisión está en [ADR-0052](../architecture/adr/0052-compatibilidad-java25-spring-boot4.md).

## Plugins y proyectos

1. **Versiones:** `blockticsSdkVersion = "2.0.0"` y `springBootVersion = "4.2.1"`, con el toolchain de Java 25.
2. **Dependencias:** `spring-boot-starter-web` pasa a `spring-boot-starter-webmvc`. Las pruebas con MockMvc usan
   `spring-boot-starter-webmvc-test`, y Flyway, `spring-boot-starter-flyway`.
3. **Manifiesto del JAR:** debe llevar `Spring-Boot-Version: 4.x`. La plantilla de
   [blocktics-sdk](https://github.com/blocktics/blocktics-sdk) lo escribe sola; sin esa marca, el core rechaza el JAR.
4. **`plugin.json`:** `"coreVersionRange": ">=2.0.0 <3.0.0"`.
5. **Imagen:** `BLOCKTICS_CORE_IMAGE=blocktics/core:2.0.0`.

Los JAR de `deploy/extensions` entran al classpath del core y no pasan por esa validación. Recompílalos antes de cambiar la imagen:
uno de 1.x impide que la aplicación arranque.

## Cambios en el código

| Antes | Ahora |
|---|---|
| `com.fasterxml.jackson.databind.*` y `core.*` | `tools.jackson.databind.*` y `core.*`. Las anotaciones no cambian de paquete |
| `new ObjectMapper()` y luego configurarlo | `JsonMapper.builder()…build()`; es inmutable |
| `asText()`, `isTextual()`, `fields()` | `asString()`, `isString()`, `properties()` |
| `asInt()` devolvía 0 si no podía convertir | Lanza un error. Con JSON de usuarios usa `asInt(0)`, `asString("")`… |
| `JacksonException` era `IOException` | No es comprobada: captúrala alrededor de `readValue` y `readTree` |
| Redis con `TimeUnit` | Redis con `Duration` |
| `EntityScan`, `FlywayMigrationStrategy`, `AutoConfigureMockMvc` | Mismas clases en paquetes nuevos |

## Comprobar

- `./gradlew check` en verde y sin avisos de APIs obsoletas.
- El plugin aparece activo en `/admin/lifecycle` y su widget, en el editor de páginas.
- Haz un respaldo antes de actualizar un servidor: los cambios en la base de datos no se deshacen al volver a la versión anterior.
