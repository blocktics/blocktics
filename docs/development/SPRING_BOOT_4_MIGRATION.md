# Plan de migración: Spring Boot 3.5.16 → 4.2.x

**Estado:** BlockTics en Spring Boot 4.2.1, SDK y `workspace-template` 2.0.0 listos (Fases 0–3 y parte de repo de la Fase 4). Pendiente: migrar los workspaces de clientes. Rama `chore/spring-boot-4`.
**Fecha:** 2026-12-21
**Ejecuta:** segundo salto de [ADR-0052](../architecture/adr/0052-compatibilidad-java25-spring-boot4.md) (cambia el objetivo de 4.1.x a 4.2.x)
**Prerrequisito de:** primer piloto de [ADR-0061](../architecture/adr/0061-arquitectura-modular-pf4j-componentes.md) (PF4J por capas)

---

## 1. Por qué y por qué ahora

- **Línea actual:** Java 25 + Spring Boot 3.5.16 + Gradle 9.1 (`gradle/libs.versions.toml`).
  CLAUDE.md dice "Spring Boot 4.x", pero eso es el objetivo, no lo que corre.
- **Objetivo:** Spring Boot **4.2.1** (publicada el 2026-12-17), sobre Spring Framework 7.1,
  Spring Security 7, Hibernate ORM 7.4 y Jackson 3.
- **Línea 4.0:** ya no tiene soporte gratuito (4.0.11 fue la última). Por eso el
  objetivo deja de ser 4.1 y pasa a ser 4.2.
- **Antes de ADR-0061:** el puente dinámico de plugins (`DynamicSpringPluginBridge`,
  `Pf4jPluginRuntime`, `DynamicPluginRouteRegistry`) toca justo lo que cambia en Boot 4:
  `RequestMappingHandlerMapping`, Spring Security 7 y Jackson. Migrar después
  obligaría a reescribirlo.

---

## 2. Inventario de impacto (medido en el repo, 2026-12-21)

| Área | Hallazgo | Impacto |
|---|---|---|
| **Jackson** | 56 archivos importan `com.fasterxml.jackson` (2 usan `JsonNode.fields()`, que no existe en Jackson 3: pasar a `properties()`) (app-cms 18, app-workflows 13, module-backup 9, module-objects 4, module-site-initializer 4, module-auth 3, module-lifecycle 3, app-ai-assistant 2). `jackson-databind` declarado en 5 `build.gradle.kts`. | **Alto.** Jackson 3 cambia el paquete a `tools.jackson.*` (las anotaciones `com.fasterxml.jackson.annotation` se mantienen), `ObjectMapper` pasa a ser inmutable (`JsonMapper.builder()`) y las excepciones dejan de ser checked. |
| **Redis** | `RedisConfig` (module-auth) usa `GenericJackson2JsonRedisSerializer` para los valores de hash. | **Medio.** Cambiar a `GenericJacksonJsonRedisSerializer` (Jackson 3, `org.springframework.data.redis.serializer`, confirmado en la doc de Spring Data Redis 4.2.1). Hoy un valor de hash se guarda como `"LOGOUT"` (JSON); el test de humo fija ese formato. **Riesgo de datos:** valores ya guardados en Redis con el formato anterior (blacklist JWT, introspección). Hay que verificar la compatibilidad o vaciar esas claves en el despliegue. |
| **Paquetes de autoconfiguración** | `FlywayMigrationStrategy` (1), `EntityScan` (1), `EntityManagerFactoryDependsOnPostProcessor` (4) bajo `org.springframework.boot.autoconfigure.*`. `ConditionalOnProperty` (8) no cambia (confirmado en el javadoc de 4.2). | **Medio, mecánico.** Nuevos paquetes (según la guía de migración y el javadoc, a confirmar al compilar): `org.springframework.boot.persistence.autoconfigure.EntityScan` (`spring-boot-persistence`), `org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy` (`spring-boot-flyway`), `org.springframework.boot.jpa.autoconfigure.EntityManagerFactoryDependsOnPostProcessor` (`spring-boot-jpa`). |
| **Starters** | Se usan `starter-web`, `thymeleaf`, `security`, `data-jpa`, `data-redis`, `validation`, `actuator`, `test`. Flyway se declara como `flyway-core` suelto. | **Medio.** La guía de 4.0 pide `spring-boot-starter-flyway`. `starter-web` pasa a `starter-webmvc` (el nombre viejo sigue, deprecado). Para tests: `spring-boot-starter-webmvc-test` (trae `starter-test`) y `spring-boot-starter-security-test` para `@WithMockUser`. |
| **Flyway por módulo** | 9 clases usan la API de Flyway directamente (`FlywayConfig` y `*FlywayConfig` en notifications, ai-assistant, feedback, gamification). | **Bajo-medio.** Flyway sube de versión mayor con el BOM; revisar la API usada y que `flyway-database-postgresql` siga presente. |
| **Hibernate** | 12 entidades con `@JdbcTypeCode(SqlTypes.JSON)`. Sin Envers en el código (aunque existe `V9__Envers_revinfo_table.sql`). Boot 4.2.1 trae Hibernate 7.4.18. | **Medio.** Hibernate 7 serializa JSON con el `FormatMapper` de Jackson 3. El test de humo cubre la ida y vuelta de `users.preferences`. Hay que probar la lectura de los JSONB existentes. Revisar también `hibernate.*` en los `application*.yml`. |
| **Spring Security** | 4 clases con `HttpSecurity`; ya usan DSL lambda y `PathPatternRequestMatcher`. No hay `authorizeRequests` ni `AntPathRequestMatcher`. | **Bajo-medio.** Buena base. Revisar los cambios de 7.0 en sesiones concurrentes, CSRF para HTMX y el orden de las cadenas, incluida la `@Order(0)` de plugins. |
| **Thymeleaf** | `thymeleaf-extras-springsecurity6`, `thymeleaf-layout-dialect` 3.4.0 (versión fijada a mano), 3 clases con API Thymeleaf. | **Bajo (confirmado).** El BOM de Boot 4.2.1 gestiona `thymeleaf-extras-springsecurity6` 3.1.7 (no existe `springsecurity7`) y `thymeleaf-layout-dialect` 4.0.1: quitar la versión fijada y dejar que la gestione el BOM. **Hecho (2026-12-21):** se usaba 3.4.0 por el pin; ahora resuelve 4.0.1 del BOM. Los 100 `layout:decorate` usan `~{…}` y no hay `layout:decorator`, la sintaxis que retiró la 4.0. El test de humo verifica que `sec:authorize` se evalúa en el dashboard. |
| **PF4J** | ~~Se declaraba `pf4j-spring` 0.10.0~~ | **Resuelto en la Fase 0:** reemplazado por `org.pf4j:pf4j` 3.13.0 (core, sin dependencia de Spring). |
| **JWT** | `jjwt-jackson` 0.12.6 (Jackson 2). | **Bajo.** El BOM de 4.2.1 sigue gestionando Jackson 2 (2.21.9), así que puede convivir. Alternativa: `jjwt-gson` / `jjwt-orgjson` para no arrastrar Jackson 2. |
| **Tests** | Sin `@MockBean`, `@WebMvcTest` ni `TestRestTemplate`. Dos tests con Testcontainers 1.21 (incluido el de humo de la Fase 0, con `@SpringBootTest` + `@AutoConfigureMockMvc`). | **Bajo.** El BOM de 4.2.1 gestiona Testcontainers 2.0.5; revisar los artifactIds (`org.testcontainers:junit-jupiter`, `org.testcontainers:postgresql`) contra el BOM de Testcontainers 2. `@AutoConfigureMockMvc` cambia de paquete (`org.springframework.boot.webmvc.test.autoconfigure`, a confirmar). |
| **Clientes HTTP** | Sin `RestTemplate` ni `WebClient`. | **Ninguno.** (`RestTemplate` está deprecado en Framework 7.1.) |
| **`javax.*`** | 0 imports. | **Ninguno.** |
| **Plugin de dependencias** | `io.spring.dependency-management` 1.1.7, igual en `sdk/workspace-template`. | **Bajo.** Subir a la versión que recomiende Boot 4.2, o pasar a `platform(...)` de Gradle con el BOM. |
| **Workspaces externos** | `sdk/workspace-template` fija `springBootVersion = "3.5.16"`. Los plugins de clientes compilan contra el SDK y se cargan con el runtime del core. | **Alto (coordinación).** Todo JAR de plugin hay que recompilarlo contra Boot 4.2. Subir `coreVersionRange` para que el core rechace JAR viejos en vez de fallar en runtime. |

---

## 3. Estrategia: saltos escalonados en una rama técnica

Spring recomienda no saltarse versiones menores: en cada salto se eliminan las APIs
deprecadas en la versión anterior (4.2 elimina lo deprecado en 4.1). Por eso:

```text
3.5.16 ──▶ 4.0.11 ──▶ 4.1.4 ──▶ 4.2.1
 (hoy)    salto grande   ajustes de     destino
          (rompe código)  deprecaciones
```

Rama: `chore/spring-boot-4`, cortada de `develop` **después** de commitear el trabajo
en curso (ADR-0060 / ADR-0061). Cada salto es un commit (o un PR pequeño) con
`./gradlew clean check` en verde. Durante la migración no entran features nuevas
en esa rama.

### Fase 0 — Preparación (en 3.5.16, sin cambiar de versión)

Estado al 2026-12-21: hecho (ver **Resultados de la Fase 0** más abajo). La rama `chore/spring-boot-4` se cortó con `./gradlew check` en verde (481 tests).

1. [x] Commitear el trabajo en curso (`e8350e7`, `1d99bb8`, `42128fb` en `develop`) y dejar `SiteBlueprintCatalogTest`
   en verde (espera 9 presets, con `cyber-obsidian`).
2. [x] Reemplazar `pf4j-spring` por `org.pf4j:pf4j` 3.13.0 y confirmar que `Pf4jPluginRuntimeTest` pasa.
3. [x] Agregar los tests de humo que la migración necesita como red de seguridad
   (`platform/blocktics-core/src/test/java/io/blocktics/core/smoke/PlatformSmokeIntegrationTest.java`).
   Arranca el contexto completo contra PostgreSQL 16 y Redis 7 reales (Testcontainers) y cubre:
   - arranque y `/actuator/health` en `UP`; Flyway sin migraciones fallidas y hasta V51;
   - página de login con token CSRF; login rechazado sin CSRF; login con contraseña errónea;
   - login de formulario de un SUPER_ADMIN y render del dashboard con `sec:authorize`;
   - ida y vuelta de un `Map` anidado en una columna JSONB (`users.preferences`) por Hibernate;
   - blacklist de JWT en Redis y formato JSON de los valores de hash;
   - hot-deploy real de un módulo PF4J: ruta pública responde, ruta privada sigue protegida
     y al descargar la ruta pública se revoca;
   - cadena de ADR-0061: un módulo `service` exporta su bean al contexto compartido y un `widget-web`
     hermano lo inyecta y registra un componente en el Page Builder (incluye el rechazo por `requires`).
   Pendiente para la Fase 1: MFA de punta a punta y un fragmento HTMX con CSRF.
4. [x] Compilar con `-Xlint:deprecation -Xlint:removal` para listar deprecaciones.
5. [x] Spike para confirmar los puntos "por confirmar" de la sección 2.

#### Resultados de la Fase 0

**Línea base.** `./gradlew check` sobre JDK 25: 471 tests, 1 fallo (`SiteBlueprintCatalogTest`), que viene
del trabajo en curso en temas del CMS y no de esta migración. En Windows, Gradle necesita
`JAVA_TOOL_OPTIONS=-Djdk.net.unixdomain.tmpdir=C:/Temp` (si no, falla con *Unable to establish loopback connection*).

**Deprecaciones (32 avisos, ninguno de Spring Boot ni de Spring Framework).**

| Aviso | Dónde | Acción |
|---|---|---|
| `JsonNode.fields()` | app-cms (1), app-workflows (1) | Cambiar a `properties()`: `fields()` no existe en Jackson 3. Hacerlo en la Fase 1b. |
| `JwtBuilder.signWith(Key, SignatureAlgorithm)` | module-auth: 1 en main, 7 en tests | Cambiar a `signWith(Key, Jwts.SIG.RS256)` (jjwt 0.12). Independiente de Boot. |
| `Locale(String, String)` | module-objects (3) | `Locale.of(...)`. Independiente de Boot. |
| `LettuceConnectionFactory.setTimeout` | module-auth, tests (2) | Configurar el timeout por `LettuceClientConfiguration`. |
| `AbstractAssert.asList()` | app-cms, tests (9) | AssertJ; no afecta a la migración. |

**Spike: versiones del BOM `spring-boot-dependencies` 4.2.1** (leídas del POM en Maven Central):
Spring Framework 7.1.1, Spring Security 7.2.1, Spring Data 2026.1.1, Hibernate ORM 7.4.18.Final,
Jackson 3.1.9 (`tools.jackson`) y **Jackson 2 todavía gestionado** (2.21.9, con `spring-boot-jackson2` 4.2.1 presente),
Flyway 12.11.0, Thymeleaf 3.1.7 (`thymeleaf-extras-springsecurity6` 3.1.7; no hay `springsecurity7`),
`thymeleaf-layout-dialect` 4.0.1, Testcontainers 2.0.5, PostgreSQL JDBC 42.7.15, Lettuce 7.8.0, Micrometer 1.18.1.
Que Jackson 2 siga disponible en 4.2.1 permite el paso 1a de la Fase 1, pero sigue deprecado: no debe quedarse.

**Hallazgos que destaparon los tests de humo**

1. **Bug en el puente PF4J (corregido).** `DynamicSpringPluginBridge` pedía `RequestMappingHandlerMapping` por tipo;
   con Actuator hay dos beans (`requestMappingHandlerMapping` y `controllerEndpointHandlerMapping`) y la carga del
   módulo fallaba con `NoUniqueBeanDefinitionException`. En la app real, ningún controlador de un módulo PF4J se
   habría registrado. Ahora se pide por nombre (`@Qualifier("requestMappingHandlerMapping")`). Los tests unitarios
   no lo veían porque usan mocks.
2. **El asistente `/setup` no corre en una base limpia.** Las migraciones V11 y V13 siembran una instancia
   `ACTIVE` (`localhost`) y usuarios base, así que `SetupService.isAlreadySetup()` devuelve `true` desde el primer
   arranque. Por eso el test de humo crea su propio SUPER_ADMIN.
3. **`SetupService.executeSetup` asignaría una organización inexistente.** Usa `organizationId = instance.getId()`
   sin crear la fila en `organizations`; la misma asignación en el test violó `users_organization_id_fkey`.
   Hoy no se manifiesta por el punto 2, pero rompería el asistente si se arregla el punto 2.
4. **La cadena `/api/**` responde 403 (no 401) a peticiones anónimas**: no define un entry point 401. Es el
   comportamiento actual; el test acepta ambos. Conviene decidir cuál es el correcto antes de migrar Security.

### Fase 1 — Salto a 4.0.11 (el grueso del trabajo)

Estado al 2026-12-21: completa. `./gradlew check` en verde en 4.0.11 (484 tests, incluido el smoke test con
PostgreSQL y Redis reales) sin `spring-boot-jackson2`.

1. [x] `springBoot = "4.0.11"`. El plugin `io.spring.dependency-management` 1.1.7 funciona sin cambios.
2. [x] Starters: `spring-boot-starter-flyway` en `infra-persistence` (en lugar de `flyway-core` suelto) y
   `spring-boot-starter-webmvc-test` en los tests del core. `starter-web` se mantiene por ahora
   (el nombre viejo sigue disponible, deprecado): renombrarlo a `starter-webmvc` en la Fase 2.
3. [x] Imports movidos (confirmados al compilar):
   `org.springframework.boot.persistence.autoconfigure.EntityScan`,
   `org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy`,
   `org.springframework.boot.jpa.autoconfigure.EntityManagerFactoryDependsOnPostProcessor`,
   `org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc`.
4. **Jackson, en dos pasos:**
   - [x] **1a (desbloquear):** Boot 4 ya no trae Jackson 2 de forma transitiva ni crea su `ObjectMapper`.
     Se agregó `spring-boot-jackson2` al core (15 clases inyectan el `ObjectMapper` de Jackson 2) y
     `jackson-databind` 2 explícito en `app-cms`, `module-auth` y `module-objects`.
     Está deprecado y se eliminará en una 4.x posterior: **no puede llegar a la Fase 3**.
     Mientras tanto, las respuestas HTTP JSON ya salen con Jackson 3 (el conversor de MVC por defecto).
   - [x] **1b (migrar):** hecho en los 8 módulos (`module-lifecycle`, `module-auth`, `app-ai-assistant`, `module-objects`,
     `module-site-initializer`, `module-backup`, `app-workflows`, `app-cms`). `spring-boot-jackson2` y Jackson 2 explícito
     retirados; `libs.jackson.databind` apunta ahora a `tools.jackson.core:jackson-databind`. Jackson 2 solo queda en el
     classpath como dependencia interna de `jjwt-jackson` y `flyway-core` (ningún código propio lo usa).
     Las anotaciones siguen en `com.fasterxml.jackson.annotation` (Jackson 3 las comparte).
     Diferencias de Jackson 3 que se tuvieron en cuenta:
     - **API de árbol:** `asText()`→`asString()`, `isTextual()`→`isString()`, `textValue()`→`stringValue()`,
       `fields()`→`properties()`; los mappers son inmutables (`copy()`→`rebuild()…build()`,
       `new ObjectMapper().enable(…)`→`JsonMapper.builder().enable(…).build()`).
     - **Coerción estricta:** `asString()`/`asInt()`/`asBoolean()`… sin argumento lanzan `JsonNodeException` con objetos,
       arreglos o texto no convertible (Jackson 2 devolvía `""`/`0`/`false`). En código de producción se usan las
       variantes con valor por defecto (`asString("")`, `asInt(0)`…), que conservan la tolerancia anterior.
     - **Excepciones unchecked:** `JacksonException` ya no es `IOException`. Los `catch (IOException e)` alrededor de
       `readValue`/`readTree` pasan a `JacksonException` (o `IOException | JacksonException` si el bloque también hace E/S),
       para que un JSON mal formado siga dando el mismo mensaje de error.
     - **Valores por defecto:** `FAIL_ON_NULL_FOR_PRIMITIVES` y `FAIL_ON_TRAILING_TOKENS` activos,
       `FAIL_ON_UNKNOWN_PROPERTIES` desactivado y `SORT_PROPERTIES_ALPHABETICALLY` activo.
       Se mantiene la tolerancia a `null` en primitivos en el bean de Spring
       (`spring.jackson.deserialization.fail-on-null-for-primitives: false`, cubierto por el smoke test) y en el
       catálogo del Marketplace. El orden alfabético cambia el orden de las claves del JSON que se genera
       (manifiestos de backup, exportaciones), no su contenido.
5. [x] Redis: `GenericJacksonJsonRedisSerializer` (Jackson 3) sin tipado polimórfico. Los valores de hash son `String`
   y se escriben igual que con el de Jackson 2 (`"LOGOUT"` entre comillas), así que las claves existentes de
   blacklist e introspección se siguen leyendo: no hace falta vaciar Redis en el despliegue. El smoke test fija ese formato.
6. [x] Spring Security 7: `SecurityConfig` compila sin cambios de API. El smoke test cubre login, CSRF, panel,
   logout (solo `POST /admin/logout` con CSRF: un GET o un POST sin token no cierran la sesión) y el límite de
   sesiones. La prueba destapó un fallo previo a la migración en RULE-SESSION-001: el límite se aplicaba, pero la
   sesión expirada recibía un **200 con un texto plano en inglés** de Spring Security en lugar de volver al login.
   Corregido: `expiredUrl("/login?expired")` con aviso en la página de login, `HttpSessionEventPublisher`
   (sin él el registro de sesiones nunca olvida las cerradas) y el límite se lee de `security.session.max-concurrent`.
   Pendiente fuera de la migración: cuatro cadenas comparten `@Order(0)` (plugins dinámicos, ai, feedback,
   gamification); no chocan porque sus `securityMatcher` son disjuntos, pero el orden entre ellas no está definido.
7. [x] Hibernate 7 (7.2.26 en Boot 4.0.11): JSONB de ida y vuelta en verde. Se quitó `hibernate.dialect`
   explícito (Hibernate lo detecta solo). `spring-boot-properties-migrator` no reportó propiedades renombradas
   en `application.yml`.
8. [x] Testcontainers 2.0.5, versión del BOM de Boot (se quitó la fijada en el catálogo). Artefactos renombrados
   (`testcontainers-junit-jupiter`, `testcontainers-postgresql`) y `PostgreSQLContainer` en
   `org.testcontainers.postgresql`, ya sin genérico.
9. [x] Validación: `./gradlew check` (481 tests) y `bootJar` con el `PropertiesLauncher` de Boot 4.0.11.
   Falta probar el JAR contra los plugins de los workspaces (ver Fase 4).

### Fase 2 — Salto a 4.1.4

Estado al 2026-12-21: completa. `./gradlew clean check` en verde (484 tests) con `-Xlint:deprecation,removal`
y **0 avisos**. El JAR trae Spring Framework 7.0.12, Security 7.1.4, Hibernate 7.4.18, Flyway 12.4.0 y Tomcat 11.0.30;
el salto de Hibernate 7.2→7.4 y de Flyway 11→12 no rompió migraciones ni JSONB.

1. [x] `springBoot = "4.1.4"`. Compiló sin cambios.
2. [x] Deprecaciones eliminadas (44 avisos):
   - Spring Data Redis: `expire(K, long, TimeUnit)` y `opsForValue().set(K, V, long, TimeUnit)` → variantes con
     `Duration`; `LettuceConnectionFactory.setTimeout` → `LettuceClientConfiguration.commandTimeout` (tests).
   - `org.springframework.lang.NonNull` → `org.jspecify.annotations.NonNull` (`SetupFilter`).
   - Starter `spring-boot-starter-web` → `spring-boot-starter-webmvc` (alias `libs.spring.boot.starter.webmvc`).
   - Fuera de Spring: jjwt `signWith(Key, SignatureAlgorithm)` → `Jwts.SIG.RS256`; `new Locale(…)` → `Locale.of(…)`;
     AssertJ `asList()` → `asInstanceOf(InstanceOfAssertFactories.LIST)`.
3. [x] `spring-boot-jackson2` ya se había retirado en la Fase 1b.
4. [x] Validación completa; `spring-boot-properties-migrator` no reporta propiedades renombradas.
   `sdk/workspace-template` sigue en 3.5 a propósito: se actualiza en la Fase 4.

### Fase 3 — Salto a 4.2.1 (destino)

Estado al 2026-12-21: completa.

1. [x] `springBoot = "4.2.1"`. Compila sin errores y con **0 avisos** de `-Xlint:deprecation,removal`
   (la Fase 2 ya había quitado lo que 4.2 elimina). El plugin `io.spring.dependency-management` 1.1.7 sigue sirviendo.
2. [x] Configuración: `spring-boot-properties-migrator` no reporta claves renombradas en el perfil por defecto, y
   `application-dev.yml` / `application-prod.yml` no usan ninguna de las propiedades retiradas
   (`spring.mvc.pathmatch.*`, Jackson 2, `hibernate.dialect`).
3. [x] Validación:
   - `./gradlew check`: 484 tests en verde (smoke test con PostgreSQL y Redis reales: 13/13).
   - Arranque real del `bootJar` (Spring-Boot-Version 4.2.1) sobre PostgreSQL 16 y Redis 7 vacíos: arranca en ~20 s,
     aplica todas las migraciones con Flyway y no registra errores. Health `UP`, JWKS publicado, cabeceras de
     seguridad (CSP, `X-Frame-Options`, `Referrer-Policy`) presentes, `/admin` y `/api` protegidos.
   - Carga corta (30 clientes concurrentes, 1.500 peticiones por ruta): `/login` p99 12 ms, JWKS p99 4 ms,
     health p99 11 ms, `/` (redirección del portal) p99 9 ms; 0 errores HTTP y 0 `ERROR` en el log.
     Con la base vacía no hay sitio público publicado, así que el render de páginas del portal no entró en la carga.
   - **Ojo al arrancar a mano:** el JAR exige Java 25. En esta máquina el `java` del PATH es el 21
     (`UnsupportedClassVersionError`); hay que usar el JDK 25 (p. ej. `C:\Program Files\Zulu\zulu-25`).

### Fase 4 — Ecosistema y documentación

> **Secuencia obligatoria:** los 8 workspaces de clientes no se migran en paralelo con este trabajo.
> Primero se cierra BlockTics en 4.2 (Fase 3, sin `spring-boot-jackson2`) y se publican el `blocktics-sdk`
> y el `workspace-template` nuevos; recién entonces se migran los workspaces, una sola vez y contra la
> versión final. Hacerlo antes obligaría a tocar cada repo dos veces (Jackson 2 → 1a → Jackson 3).

Estado al 2026-12-21: hecho todo lo que vive en este repo (pasos 1, 2, 4 y 5); queda el paso 3 (workspaces externos).

1. [x] `sdk/workspace-template`: `springBootVersion = "4.2.1"`, `blockticsSdkVersion = "2.0.0-SNAPSHOT"`,
   `spring-boot-starter-webmvc`, toolchain Java 25, `junit-platform-launcher` y la imagen `blocktics/core:2.0.0`
   (`docker-compose.yml`, `.env.example`). El README trae la guía para migrar un workspace 1.x.
   Probado: un workspace nuevo desde la plantilla compila un plugin con Jackson 3 y el SDK 2.0, sus tests pasan y
   el JAR sale con `Spring-Boot-Version: 4.2.1`.
2. [x] **Generación 2.x y rechazo de JAR de Boot 3.5.**
   - Versión de plataforma y SDK `2.0.0-SNAPSHOT`; `blocktics.marketplace.core-version` = `2.0.0`.
     El SDK 2.0.0-SNAPSHOT está publicado en `~/.m2` **junto al 1.0.0-SNAPSHOT**, que se conserva para que los
     workspaces sin migrar sigan compilando. Publicar en el registro remoto lo hace el CI (`BLOCKTICS_REGISTRY_URL`).
   - `coreVersionRange` no bastaba: un rango abierto (`>=1.0.0`) o ausente acepta cualquier core. Ahora
     `PluginBuildCompatibility` exige `Spring-Boot-Version: 4.x` en el `MANIFEST.MF` antes de cargar, tanto en
     `Pf4jPluginRuntime` como en el `PluginLoader` heredado; un JAR sin la marca o de 3.x se rechaza con un mensaje
     que explica cómo recompilarlo. El build raíz y el `workspace-template` escriben la marca. Cubierto por
     `PluginBuildCompatibilityTest` y por el smoke test (`pf4jRejectsModulesBuiltAgainstSpringBoot3`).
   - Los `plugin.json` de este repo (`app-ai-assistant`, `app-feedback`, `app-gamification`) pasan a
     `>=2.0.0 <3.0.0`. Las entradas del catálogo del Marketplace se dejan en `>=1.0.0 <2.0.0` a propósito:
     describen los artefactos 1.0.0 de los workspaces, que el Marketplace mostrará como incompatibles hasta que
     se recompilen.
   - **Límite:** los JAR montados en `./extensions` (`LOADER_PATH`) entran al classpath al arrancar y no pasan por
     esta validación; un JAR 1.x ahí hace fallar el arranque del contenedor (documentado en la plantilla).
3. [ ] Recompilar y probar los plugins de cada proyecto contra el SDK 2.0 y la imagen `blocktics/core:2.0.0`.
4. [x] Documentación: CLAUDE.md (stack 4.2 y convenciones de Jackson 3, starters y marca de plugins; aviso de Java 25
   al arrancar el JAR), README, ADR-0052 (segundo salto completado), ADR-0061 (Spring Boot 4.2+) y el nombre del job
   de CI.
5. [x] Subagentes: `@backend-architect` y `@app-scaffolder` piden Jackson 3, `spring-boot-starter-webmvc` y la
   marca/rango de plugins. Pendiente fuera de la migración: `@app-scaffolder` aún habla de `pom.xml`, pero el
   proyecto usa Gradle.

---

## 4. Validación obligatoria en cada salto

Hereda la lista de ADR-0052, adaptada a Gradle:

```text
./gradlew clean check
./gradlew :platform:blocktics-core:bootJar -x test
java -Dspring.profiles.active=dev -Djdk.net.unixdomain.tmpdir=C:\Temp -jar platform/blocktics-core/build/libs/blocktics-core.jar
```

- [ ] Compilan todos los módulos del reactor y los ~400 tests pasan.
- [ ] Auth: login con usuario y con email, lockout, MFA y backup codes, sesiones concurrentes, logout con blacklist.
- [ ] Arranque y `/actuator/health` en verde.
- [ ] Flyway: base limpia (V1–V51) y base existente sin renumerar versiones; Flyway aislado de los plugins.
- [ ] JPA: lectura y escritura de entidades con JSONB existentes (datos creados con 3.5).
- [ ] Redis: blacklist e introspección con la estrategia de claves definida.
- [ ] PF4J: carga, enable, disable, unload y recarga de un módulo; rutas dinámicas revocadas al descargar.
- [ ] Admin: navegación, `sec:authorize`, formularios HTMX con CSRF, Page Builder.
- [ ] Portal público: páginas CMS, widgets, client extensions, páginas de error.
- [ ] Respaldos (ADR-0060): crear, descargar y descifrar un `.btbak.enc` (verifica Jackson en el formato).
- [ ] Imagen Docker `eclipse-temurin:25-jre` con usuario no-root.

---

## 5. Riesgos y mitigaciones

| Riesgo | Mitigación |
|---|---|
| Jackson 3 cambia la forma del JSON (fechas, nulos, orden) y rompe datos persistidos (JSONB, `.btbak`, Redis, `config.theme`) | Tests de ida y vuelta con datos reales anonimizados; `use-jackson2-defaults` solo donde un test lo justifique. |
| Plugins de clientes compilados contra 3.5 fallan en runtime (`NoSuchMethodError`) | Subir `coreVersionRange`; el core los rechaza al cargar con un mensaje claro. |
| Una librería de terceros sin soporte de Spring 7 (Thymeleaf extras, pf4j-spring) | Spike de la Fase 0; `pf4j-spring` se elimina; para Thymeleaf hay alternativas (exponer la autorización desde el modelo). |
| Mezclar migración y features hace imposible aislar regresiones | Rama técnica dedicada, un salto por PR, sin features. |
| Desalineación entre core y workspaces durante la transición | Ventana de corte coordinada; los workspaces se actualizan en la Fase 4 antes de desplegar el core 4.2 en sus entornos. |

---

## 6. Esfuerzo estimado (orientativo)

| Fase | Esfuerzo |
|---|---|
| 0 — Preparación y spike | 2–3 días |
| 1 — 4.0.11 (incluye Jackson 3) | 5–8 días |
| 2 — 4.1.4 | 1–2 días |
| 3 — 4.2.1 | 1 día |
| 4 — Ecosistema y docs | 2–4 días (según el número de workspaces activos) |

---

## Referencias

- [Spring Boot 4.0 Migration Guide](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide)
- [Spring Boot 4.2.1 available now](https://spring.io/blog/2026/12/17/spring-boot-4-2-1-available-now/)
- [Spring Boot 4.0.11 available now (fin de soporte OSS de 4.0)](https://spring.io/blog/2026/12/17/spring-boot-4-0-11-available-now/)
- [Spring Boot — JSON (Jackson 3 y compatibilidad Jackson 2)](https://docs.spring.io/spring-boot/reference/features/json.html)
- [Introducing Jackson 3 support in Spring](https://spring.io/blog/2025/10/07/introducing-jackson-3-support-in-spring/)
- [Spring Security — Migrating to 7.0](https://docs.spring.io/spring-security/reference/migration/)
- [pf4j-spring — issue #94 (soporte Spring Framework 7)](https://github.com/pf4j/pf4j-spring/issues)
