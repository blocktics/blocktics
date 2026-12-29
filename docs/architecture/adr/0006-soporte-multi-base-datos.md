# ADR-0006: Soporte Multi-Base de Datos con Panel de Instalación

## Estado

Aceptado

## Fecha

2024

## Contexto

Necesitamos que BlockTics soporte múltiples tipos de bases de datos para ofrecer flexibilidad a diferentes clientes. Cada cliente puede tener preferencias o restricciones de infraestructura que requieran diferentes bases de datos. Además, necesitamos un proceso de instalación sencillo que permita configurar la base de datos elegida.

Requisitos:
- Soporte para múltiples bases de datos (PostgreSQL, MySQL, MariaDB, etc.)
- Prioridad a PostgreSQL (primer proyecto)
- Panel de instalación que permita elegir y configurar la base de datos
- Proceso de instalación sencillo y guiado
- Facilidad de cambio de base de datos si es necesario

## Decisión

Implementar **soporte multi-base de datos** con abstracción a través de Spring Data JPA y un **panel de instalación web** que guíe la configuración inicial.

### Estrategia de Abstracción

1. **Spring Data JPA**: Abstracción sobre JPA que permite cambiar de base de datos con mínimos cambios
2. **Hibernate**: ORM que soporta múltiples bases de datos
3. **Perfiles de Spring**: Diferentes configuraciones por tipo de base de datos
4. **Repository Pattern**: Acceso a datos independiente de la base de datos específica

### Bases de Datos Soportadas (Inicialmente)

1. **PostgreSQL** (Prioridad)
   - Base de datos principal recomendada
   - Excelente para aplicaciones empresariales
   - Soporte completo para JSON, arrays, full-text search
   - Open source

2. **MySQL/MariaDB**
   - Ampliamente usado
   - Compatible con Spring Data JPA
   - Open source

3. **H2** (Solo desarrollo)
   - Base de datos en memoria para desarrollo/testing
   - No requiere configuración externa

### Panel de Instalación

Implementar un **wizard de instalación web** que:

1. **Paso 1: Selección de Base de Datos**
   - Dropdown con opciones: PostgreSQL, MySQL, MariaDB
   - Validación automática de conexión

2. **Paso 2: Configuración de Conexión**
   - Host, puerto, nombre de base de datos
   - Usuario y contraseña
   - Test de conexión en tiempo real

3. **Paso 3: Creación de Esquema**
   - Detección automática si el esquema existe
   - Opción de crear esquema inicial
   - Migraciones automáticas (Flyway/Liquibase)

4. **Paso 4: Configuración Inicial**
   - Usuario administrador inicial
   - Configuración básica del sistema

5. **Paso 5: Verificación**
   - Resumen de configuración
   - Test completo del sistema
   - Activación del sistema

### Implementación Técnica

- **Spring Data JPA**: Para abstracción de acceso a datos
- **Flyway o Liquibase**: Para migraciones de esquema
- **Spring Profiles**: Para configuraciones específicas por BD
- **Connection Pool**: HikariCP (incluido en Spring Boot)

## Consecuencias

### Positivas
- **Flexibilidad**: Los clientes pueden elegir su base de datos preferida
- **Facilidad de migración**: Cambiar de base de datos sin modificar código de negocio
- **Instalación sencilla**: Wizard guiado simplifica setup inicial
- **Testing**: Fácil cambiar a H2 para tests rápidos

### Negativas
- **Complejidad**: Más configuración y pruebas para múltiples bases de datos
- **Limitaciones de SQL**: Algunas features pueden ser específicas de una BD
- **Testing**: Debe probarse en todas las bases de datos soportadas
- **Mantenimiento**: Más casos de prueba y documentación

### Mitigaciones
- Usar SQL estándar siempre que sea posible
- Documentar diferencias entre bases de datos
- Tests automatizados para cada base de datos soportada
- Detección automática de características específicas de cada BD
- Priorizar PostgreSQL como base de desarrollo principal

## Implementación

### Estructura de Configuración

```yaml
# application.yml
spring:
  profiles:
    active: ${DB_TYPE:postgresql}
  datasource:
    url: ${DB_URL}
    username: ${DB_USER}
    password: ${DB_PASSWORD}
    driver-class-name: ${DB_DRIVER}
```

### Panel de Instalación

- Endpoint inicial: `/install` que muestra el wizard
- Una vez instalado, redirige a `/login`
- Configuración almacenada en archivo `.env` o variables de entorno
- Bloqueo de reinstalación después de setup completo

## Notas

- PostgreSQL es la base de datos recomendada y prioritaria
- El panel de instalación debe ser accesible y fácil de usar
- Considerar migración automática de datos entre bases de datos si es necesario
- Documentar diferencias y limitaciones por base de datos

