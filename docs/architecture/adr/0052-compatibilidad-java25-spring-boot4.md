# ADR-0052: Actualización escalonada a Java 25 y Spring Boot 4

## Estado

Aceptado para planificación; implementación pendiente en rama técnica.

## Fecha

2026-07-31

## Contexto

El repositorio compila actualmente con `maven.compiler.release=17` y Spring Boot
3.4.5. La estrategia de plataforma define Java 25 y Spring Boot 4.1.x como
objetivo, pero el sistema incluye auth, JPA/Flyway, Thymeleaf, Redis y hot-deploy
PF4J. Actualizar todas esas capas en un único cambio dificultaría distinguir una
regresión de compatibilidad de una regresión funcional o de seguridad.

Además, la máquina de validación tiene JDK 21 en `PATH`, mientras Maven usa JDK
17 mediante `JAVA_HOME`. Esta diferencia debe hacerse explícita en CI.

## Decisión

La actualización se hará en dos saltos verificables:

1. JDK 17 → JDK 25 manteniendo Spring Boot 3.4.5.
2. Spring Boot 3.4.5 → 4.1.x solo después de aprobar el primer salto.

del monolito y pruebas de regresión para seguridad, persistencia y plugins. El
baseline Java 17 / Boot 3.4.5 se mantiene como fallback hasta completar ambos
saltos.

No se añadirá Spring Cloud porque el reactor actual no lo utiliza. Si una futura
capacidad lo requiere, se elegirá el Release Train compatible con el BOM aprobado,
en un ADR separado.

## Validación mínima obligatoria

```text
mvn -B clean verify
mvn -B spring-boot:run -pl platform/blocktics-core
```

La validación debe incluir:

- compilación de los diez módulos del reactor;
- tests de auth, JWT, MFA, lockout y sesiones;
- arranque y healthcheck de `blocktics-core`;
- lectura/escritura JPA y ejecución Flyway en una base limpia;
- migración contra una base existente sin renumerar versiones;
- carga, enable, disable y unload de un plugin PF4J;
- comprobación de que no aparecen imports `javax.*` de Jakarta EE;
- imagen Docker con el JDK objetivo y usuario no-root.

## Consecuencias

### Positivas

- El riesgo queda acotado por capa y cada salto puede revertirse.
- El baseline actual sigue disponible mientras se valida el objetivo.
- Las regresiones de auth y persistencia se detectan antes de exponer APIs externas.

### Negativas

- Se mantienen temporalmente dos líneas de runtime.
- La migración tarda más que cambiar una propiedad de versión.
- PF4J, Hibernate y Spring Security requieren pruebas específicas adicionales.

## Actualización 2026-12-16: Java 25 como mínimo (primer salto hecho)

Por decisión del responsable de la plataforma, **todo BlockTics y los workspaces
de clientes compilan y corren sobre Java 25** (o una versión más reciente). Java 17
deja de ser baseline y fallback. Primer salto de este ADR completado:

- `gradle/libs.versions.toml`: `java = "25"` (release 25 en todos los módulos).
- Gradle 9.1.0 (la primera versión que corre y compila con Java 25). Gradle 9 ya no
  aporta el lanzador de JUnit: se declara `junit-platform-launcher` en el
  `build.gradle.kts` raíz.
- Spring Boot 3.4.5 → 3.5.16: la línea 3.4 está fuera de soporte y su Spring
  Framework no lee clases de Java 25. Sigue siendo Boot 3; el salto a Boot 4 es el
  segundo paso de este ADR y sigue pendiente.
- Imágenes: `eclipse-temurin:25-jdk` (build) y `eclipse-temurin:25-jre` (runtime).
- `sdk/workspace-template` y CI en Java 25 / Boot 3.5.16.

Validado: los 400 tests del reactor en verde sobre JDK 25 (antes, también con JDK 21
como paso intermedio).

## Actualización 2026-12-21: el segundo salto apunta a Spring Boot 4.2.x

La línea 4.0 terminó su soporte gratuito (4.0.11, 2026-12-17) y la versión estable
más reciente es la 4.2.1. El objetivo del segundo salto pasa de 4.1.x a **4.2.x**,
con pasos intermedios 4.0.11 → 4.1.4 → 4.2.1 para ir eliminando las APIs deprecadas.
El salto debe completarse antes del primer piloto de ADR-0061.

Plan detallado, inventario de impacto y checklist de validación:
[SPRING_BOOT_4_MIGRATION.md](../../development/SPRING_BOOT_4_MIGRATION.md).

## Actualización 2026-12-21: segundo salto completado (Spring Boot 4.2.1)

BlockTics corre sobre **Spring Boot 4.2.1** (Spring Framework 7, Spring Security 7, Hibernate 7.4, Jackson 3,
Flyway 12, Testcontainers 2), pasando por 4.0.11 y 4.1.4. Sin `spring-boot-jackson2` ni APIs deprecadas.
Plataforma, `blocktics-sdk` y `workspace-template` pasan a la generación **2.0.0**; el core rechaza al cargar los
plugins que no declaran `Spring-Boot-Version: 4.x` en su `MANIFEST.MF` (los compilados contra 3.5).
Pendiente: migrar los workspaces de clientes contra el SDK 2.0
([SPRING_BOOT_4_MIGRATION.md](../../development/SPRING_BOOT_4_MIGRATION.md), Fase 4).
