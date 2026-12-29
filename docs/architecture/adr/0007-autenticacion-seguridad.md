# ADR-0007: Autenticación y Seguridad - Migración a Sistema Nativo

## Estado

Actualizado (2026) - Migrado a autenticación nativa

## Fecha

2024

## Contexto

Necesitamos implementar un sistema de autenticación y autorización robusto que cumpla con los estándares OWASP. El usuario sugiere Keycloak, pero también considera desarrollar una solución a medida que sea fácil de configurar. La configuración debe ser lo más sencilla posible, especialmente considerando múltiples contenedores.

Requisitos:
- Cumplimiento con estándares OWASP Top 10
- Autenticación robusta y segura
- Fácil de configurar
- Soporte para múltiples tipos de autenticación (OAuth2, JWT, etc.)
- Integración con Spring Boot
- Idealmente open source y sin restricciones de licencia

## Decisión

Usar **Keycloak** como solución de autenticación y autorización, con integración a través de Spring Security.

### Razones de Elección: Keycloak

1. **Open Source (Apache 2.0)**: Sin restricciones de licencia
2. **Cumplimiento OWASP**: Implementa mejores prácticas de seguridad
3. **Features completas**:
   - OAuth2 / OpenID Connect
   - JWT tokens
   - Single Sign-On (SSO)
   - Multi-factor Authentication (MFA)
   - Social login (Google, Facebook, etc.)
   - User federation (LDAP, Active Directory)
   - Fine-grained authorization
4. **Fácil de configurar**: Panel de administración web intuitivo
5. **Integración con Spring Boot**: Spring Security OAuth2 Resource Server
6. **Escalable**: Puede ejecutarse en cluster
7. **Administración**: Panel web completo para gestión de usuarios, roles, clientes
8. **Estándares**: Implementa estándares de la industria (OAuth2, OIDC, SAML)

### Alternativa Considerada: Solución Custom

**Desventajas de solución custom:**
- Desarrollo desde cero de seguridad crítica
- Mayor riesgo de vulnerabilidades
- Más tiempo de desarrollo
- Mantenimiento continuo de seguridad
- Menos features out-of-the-box
- Mayor complejidad para cumplir OWASP completamente

**Ventajas de solución custom:**
- Control total
- Más liviano (pero Keycloak puede dockerizarse)

### Decisión: Sistema Nativo (Actualizado 2026)

Inicialmente se eligió Keycloak por su robustez y características enterprise. Sin embargo, después de la implementación, se decidió migrar a un **sistema de autenticación nativo** por las siguientes razones:

**Razones de la migración:**
- ✅ **Simplicidad**: Eliminación de dependencias externas complejas
- ✅ **Mantenibilidad**: Control total sobre el código de autenticación
- ✅ **Performance**: Reducción de latencia al eliminar intermediarios
- ✅ **Flexibilidad**: Adaptación perfecta a los requisitos específicos

**El sistema nativo implementa:**
- JWT tokens con Spring Security
- Hashing BCrypt para contraseñas
- Gestión nativa de usuarios y roles
- Multi-tenancy a nivel de instancia

### Arquitectura

```
┌─────────────────────────────────────┐
│   Frontend (VanillaJS)              │
│   - Login UI                        │
└──────────────┬──────────────────────┘
               │ OAuth2/OIDC
               ▼
┌─────────────────────────────────────┐
│   API Layer (Spring Boot)            │
│   - Spring Security OAuth2          │
│   - JWT Validation                   │
└──────────────┬──────────────────────┘
               │ Token Validation
               ▼
┌─────────────────────────────────────┐
│   Keycloak Container                 │
│   - Authentication Server            │
│   - User Management                  │
│   - Token Issuance                   │
└─────────────────────────────────────┘
```

### Integración con Spring Boot

- **Spring Security OAuth2 Resource Server**: Para validar tokens JWT
- **Keycloak Spring Boot Adapter** (deprecated) o **Spring Security OAuth2** (recomendado)
- **Keycloak Admin Client**: Para gestión de usuarios desde la aplicación

### Configuración

1. **Docker Compose**: Incluir contenedor de Keycloak
2. **Configuración Automática**: Configuración automática desde BlockTics usando Keycloak Admin REST API
3. **Panel de Administración**: Gestión completa de Keycloak desde interfaz de BlockTics
4. **Variables de entorno**: Para configuración de conexión (credenciales de admin)
5. **Sincronización Bidireccional**: Sincronización automática de usuarios entre BlockTics y Keycloak

**Nota:** Ver ADR-0039: Configuración Automática de Keycloak desde BlockTics para detalles de la configuración automática.

### Características de Seguridad OWASP

Keycloak implementa:
- ✅ A01:2021 – Broken Access Control (RBAC, ABAC)
- ✅ A02:2021 – Cryptographic Failures (HTTPS, encriptación)
- ✅ A03:2021 – Injection (SQL injection prevention)
- ✅ A04:2021 – Insecure Design (mejores prácticas)
- ✅ A05:2021 – Security Misconfiguration (configuración segura)
- ✅ A07:2021 – Identification and Authentication Failures (autenticación robusta)
- ✅ A08:2021 – Software and Data Integrity Failures (tokens firmados)

## Consecuencias

### Positivas
- **Seguridad enterprise-grade**: Solución probada y auditada
- **Cumplimiento OWASP**: Implementa mejores prácticas
- **Features completas**: MFA, SSO, social login out-of-the-box
- **Fácil configuración**: Panel web intuitivo
- **Open source**: Sin restricciones de licencia
- **Escalabilidad**: Soporta alta carga
- **Estándares**: OAuth2, OIDC, SAML

### Negativas
- **Recursos adicionales**: Otro contenedor Docker más
- **Curva de aprendizaje**: Requiere conocimiento de OAuth2/OIDC
- **Complejidad inicial**: Setup inicial puede ser más complejo que solución custom básica

### Mitigaciones
- Dockerizar Keycloak para facilitar deployment
- Crear documentación y guías de configuración
- Scripts de setup automático
- Templates de configuración pre-configurados
- Documentar flujos de autenticación comunes

## Implementación

### Docker Compose

```yaml
keycloak:
  image: quay.io/keycloak/keycloak:latest
  environment:
    KEYCLOAK_ADMIN: admin
    KEYCLOAK_ADMIN_PASSWORD: ${KEYCLOAK_ADMIN_PASSWORD}
  ports:
    - "8080:8080"
  command: start-dev
```

### Spring Boot Integration

```yaml
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          issuer-uri: http://keycloak:8080/realms/blocktics
```

## Notas

- Keycloak puede configurarse en modo "development" para desarrollo local
- Para producción, usar modo "production" con base de datos externa
- Considerar alta disponibilidad si es necesario
- Documentar flujos de autenticación comunes (login, refresh token, logout)

