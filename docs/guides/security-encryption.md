# 🔐 Guía de Seguridad y Encriptación - BlockTics

Esta guía explica cómo BlockTics implementa **seguridad OWASP-compliant** con autenticación nativa, encriptación multi-nivel y protección avanzada contra amenazas.

## 🛡️ Visión General de Seguridad

BlockTics implementa **seguridad enterprise-grade** con múltiples capas de protección:

### 1. 🔐 Autenticación Nativa con MFA
- **Auth Service dedicado** sin dependencias externas
- **Multi-Factor Authentication** (TOTP/Google Authenticator)
- **Dispositivos confiables** con fingerprinting inteligente
- **Políticas de contraseña** OWASP-compliant (12+ caracteres, complejidad)

### 2. 🛡️ Encriptación Multi-Nivel
- **Encriptación a Nivel de Aplicación**: Envelope Encryption para datos sensibles
- **BCrypt para contraseñas**: Hashing seguro con salt y strength configurable
- **Token Blacklist**: Redis para revocación inmediata de JWT
- **Campos sensibles**: Encriptación selectiva de datos personales

### 3. 🚦 Rate Limiting Inteligente
- **Por usuario y endpoint**: Control granular de acceso
- **Protección DDoS**: Límites automáticos por IP
- **Bloqueo automático**: Cuentas suspendidas por intentos fallidos
- **Redis distribuido**: Escalabilidad horizontal

### 4. 🔍 Auditoría y Monitoring
- **Security Audit Service**: Logging estructurado de eventos sensibles
- **Health checks**: Monitoreo continuo de servicios críticos
- **Alertas automáticas**: Detección de patrones sospechosos

## 🔒 Estrategia de Encriptación

### Envelope Encryption para Datos Sensibles

**Arquitectura de Claves:**
```
Master Key (KEK) → Data Encryption Keys (DEK) → Datos Encriptados
```

**Implementación:**
- **KEK (Key Encryption Key)**: Clave maestra para encriptar DEKs
- **DEK (Data Encryption Key)**: Claves únicas por registro sensible
- **AES-256-GCM**: Algoritmo seguro con autenticación integrada
- **Rotación automática**: Claves renovadas periódicamente

### Datos que se Encriptan

**Campos Sensibles de Usuario:**
- `users.profile_data` (información personal: teléfono, dirección, etc.)
- `users.preferences` (configuraciones privadas)
- Campos marcados con `@Encrypted` en entidades

**Credenciales y Tokens:**
- JWT secrets en variables de entorno
- Backup codes de MFA (hash seguro)
- Credenciales temporales de sesión

### Optimización de Performance

**Encriptación Selectiva:**
- Solo datos sensibles requieren encriptación/desencriptación
- Caché inteligente para datos frecuentemente accedidos
- Lazy loading de datos encriptados
## 🛡️ Mitigación de Ataques OWASP

### A01:2021 - Broken Access Control
**✅ IMPLEMENTADO**
- Autenticación nativa con JWT stateless
- Autorización por roles (ADMIN, EDITOR, USER, GUEST)
- Validación de permisos en cada endpoint
- Rate limiting por usuario y endpoint

### A02:2021 - Cryptographic Failures
**✅ IMPLEMENTADO**
- BCrypt para hashing de contraseñas (strength 12)
- JWT con HS256 (HMAC-SHA256) y secrets de 256+ bits
- Token blacklist en Redis para revocación inmediata
- Envelope encryption para datos sensibles

### A03:2021 - Injection
**✅ IMPLEMENTADO**
- Prepared statements en todas las queries
- Validación de entrada en múltiples capas
- Sanitización HTML con DOMPurify
- Escaping automático de SQL parameters

### A04:2021 - Insecure Design
**✅ IMPLEMENTADO**
- Arquitectura de seguridad por defecto
- Principio de menor privilegio
- Defense in depth (múltiples capas)
- Zero-trust approach

### A05:2021 - Security Misconfiguration
**✅ IMPLEMENTADO**
- Configuración segura por defecto
- Variables de entorno para secrets
- Headers de seguridad OWASP completos
- CORS restrictivo por ambiente

### A07:2021 - Identification and Authentication Failures
**✅ IMPLEMENTADO**
- MFA obligatorio para administradores
- Políticas de contraseña robustas
- Bloqueo de cuentas por intentos fallidos
- Sesiones con timeout automático

## 🔐 Configuración de Seguridad

### Variables de Entorno Críticas

```bash
# JWT Configuration
JWT_SECRET=<256-bit-secret>
JWT_ISSUER=blocktics-auth
JWT_AUDIENCE=blocktics-api

# MFA Configuration
MFA_ENABLED=true
MFA_FORCE_ADMIN=true

# Password Policy
SECURITY_PASSWORD_MIN_LENGTH=12
SECURITY_LOGIN_MAX_ATTEMPTS=5

# Rate Limiting
RATE_LIMIT_REQUESTS_PER_MINUTE=60
```

### Headers de Seguridad Automáticos

```java
// SecurityHeadersFilter - Aplicado automáticamente
X-Content-Type-Options: nosniff
X-Frame-Options: SAMEORIGIN
X-XSS-Protection: 1; mode=block
Strict-Transport-Security: max-age=31536000
Content-Security-Policy: default-src 'self'
Referrer-Policy: strict-origin-when-cross-origin
```

## 📊 Monitoreo de Seguridad

### Métricas de Seguridad

```java
// SecurityAuditService - Eventos auditados
- LOGIN_SUCCESS/FAILURE
- MFA_ENABLED/VERIFIED/FAILED
- PASSWORD_CHANGED
- SESSION_CREATED/EXPIRED
- RATE_LIMIT_EXCEEDED
- DEVICE_FINGERPRINT_CHANGED
```

### Alertas Automáticas

```yaml
# Alert rules para patrones sospechosos
- Multiple login failures from same IP
- Unusual rate limit triggers
- MFA failures in sequence
- Session concurrency violations
```

## 🔧 Configuración de Producción

### Secrets Management

```bash
# AWS Secrets Manager o HashiCorp Vault
/blocktics/prod/jwt-secret
/blocktics/prod/database-credentials
/blocktics/prod/mfa-backup-codes
```

### Backup Strategy

```sql
-- Backups encriptados automáticamente
-- Rotación de claves cada 90 días
-- Recovery testing mensual
-- Point-in-time recovery disponible
```

## 📚 Referencias de Seguridad

- [OWASP Top 10 2021](https://owasp.org/Top10/)
- [JWT Security Best Practices](https://tools.ietf.org/html/rfc8725)
- [BCrypt Security Analysis](https://security.stackexchange.com/questions/4781/bcrypt-vs-scrypt)
- [Envelope Encryption Pattern](https://cloud.google.com/kms/docs/envelope-encryption)

- **Least Privilege**: Solo servicios específicos pueden desencriptar
- **Auditoría**: Log de todos los accesos a datos encriptados
- **Rate Limiting**: Limitar accesos a datos sensibles

### Backup y Recuperación

- **Backups encriptados**: Backups también encriptados
- **Recuperación de claves**: Procedimiento seguro de recuperación
- **Documentación**: Documentar procedimientos de recuperación

## Encriptación a Nivel de Base de Datos (TDE Opcional)

### Transparent Data Encryption (TDE) - Selectivo

BlockTics implementa **TDE opcional** para encriptar **solo datos privados/sensibles** en reposo de forma transparente:

1. **Encriptación Selectiva**: Solo tablas con datos privados/sensibles se encriptan
2. **Desencriptación Transparente**: Los datos se desencriptan automáticamente al leerse
3. **Performance Optimizado**: El motor de base de datos optimiza la encriptación/desencriptación
4. **Protección contra Robos**: Incluso si se roba el archivo de base de datos, los datos privados están encriptados
5. **Balance Performance/Seguridad**: Datos públicos no se encriptan para mantener performance óptimo

### Configuración por Base de Datos

**PostgreSQL:**
- **Versión 17+**: TDE nativo (experimental, disponible desde PostgreSQL 17)
- **Versiones anteriores**: 
  - Extensiones: `pgcrypto` para encriptación a nivel de aplicación (columnas específicas)
  - Herramientas externas: `pg_tde` u otras extensiones de terceros para TDE a nivel de tablespace
- Tablespaces encriptados (solo para tablas privadas)
- Encriptación de logs de transacciones (opcional)

**MySQL/MariaDB:**
- InnoDB tablespace encryption
- Encriptación de tablas individuales
- Encriptación de logs binarios

### Optimizaciones de Performance

**Estrategias para Minimizar Impacto:**
- Caché de datos desencriptados (TTL corto)
- Encriptación lazy para campos sensibles
- Encriptación asíncrona cuando sea posible
- Encriptación por lotes para operaciones masivas
- Hardware acceleration (AES-NI) cuando esté disponible

**Objetivos de Performance:**
- Overhead de TDE: < 5% de impacto en performance
- Overhead de Aplicación: < 10% para campos encriptados
- Latencia Adicional: < 50ms por operación

## Estrategias de Mitigación de Ataques

### Protección contra SQL Injection

**Prepared Statements:**
```java
// ✅ Siempre usar prepared statements
String query = "SELECT * FROM contents WHERE id = ?";
PreparedStatement stmt = connection.prepareStatement(query);
stmt.setString(1, id);
```

**Validación Estricta:**
- Validar todos los inputs
- Usar tipos seguros (UUID, Integer, etc.)
- Sanitizar strings antes de usar
- Validar formato y longitud

### Protección contra Acceso No Autorizado

**Principio de Menor Privilegio:**
- Usuario de aplicación: Solo permisos CRUD necesarios
- Usuario de administración: DDL solo cuando sea necesario
- Usuario de backup: Solo permisos de lectura

**Separación de Roles:**
- Diferentes usuarios para diferentes propósitos
- Sin permisos de DDL para usuario de aplicación
- Acceso restringido a funciones sensibles

### Protección contra Exfiltración de Datos

**Rate Limiting:**
- Limitar cantidad de registros accedidos por hora/día
- Detectar patrones de acceso masivo
- Bloquear automáticamente en detección de anomalías

**Detección de Anomalías:**
- Monitoreo continuo de patrones de acceso
- Alertas en acceso sospechoso
- Bloqueo automático en detección de ataques

### Protección contra Ataques de Fuerza Bruta

**Rate Limiting de Autenticación:**
- Máximo de intentos fallidos por usuario/IP
- Bloqueo temporal después de intentos fallidos
- Delay progresivo con cada intento
- Alertas en detección de ataques

### Protección contra Ataques de Denegación de Servicio (DDoS)

**Rate Limiting Global:**
- Limitar requests por minuto/hora
- Circuit breaker para endpoints sobrecargados
- Detección temprana de patrones de ataque
- Bloqueo automático de IPs sospechosas

### Protección contra Ataques de Inyección

**Validación Estricta:**
- Detectar patrones peligrosos (SQL injection, XSS, etc.)
- Validar formato y longitud
- Sanitizar inputs antes de usar
- Logging de intentos de inyección

### Protección contra Ataques de Manipulación

**Integridad de Datos:**
- Checksums SHA-256 para verificar integridad
- Verificación periódica de integridad
- Restauración automática desde backup si se detecta manipulación
- Alertas en detección de manipulación

### Detección Temprana

**Monitoreo Continuo:**
- Logs de todas las operaciones
- Alertas en patrones sospechosos
- Monitoreo de performance
- Detección de anomalías

**Alertas Automáticas:**
- Alertas inmediatas en detección de ataques
- Notificaciones a administradores
- Bloqueo automático en casos críticos

### Respuesta Rápida

**Bloqueo Automático:**
- Bloqueo automático de usuarios/IPs sospechosos
- Rollback automático de cambios sospechosos
- Restauración desde backup si es necesario
- Notificación inmediata a administradores

## Referencias

- [ADR-0030: Encriptación de Datos Sensibles](../architecture/adr/0030-encriptacion-datos-sensibles.md)
- [ADR-0031: Encriptación a Nivel de Base de Datos y Protección contra Robos](../architecture/adr/0031-encriptacion-db-proteccion-robos.md)
- [ADR-0032: Estrategias de Mitigación de Ataques y Seguridad](../architecture/adr/0032-mitigacion-ataques-seguridad.md)

