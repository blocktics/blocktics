# ADR-0045: Encriptación de Datos Sensibles - Sistema Nativo

## Estado

Actualizado (2026) - Adaptado para sistema nativo

## Fecha

2026 (Actualización)

## Contexto

Después de migrar a autenticación nativa, necesitamos una estrategia de encriptación que:

1. **Encripte datos sensibles de usuarios** (contraseñas, tokens, información personal)
2. **Almacene claves de encriptación de forma segura** fuera de la base de datos
3. **Use servicios nativos** de Spring Security y AWS KMS para gestión de claves

**Problema actual:**
- Los datos sensibles están en texto plano o con encriptación básica
- Las DEKs (Data Encryption Keys) se almacenan en la base de datos (tabla `encrypted_fields`)
- Esto puede impactar el rendimiento al encriptar/desencriptar datos que no son críticos
- Si se roba la base de datos, las DEKs también están comprometidas

**Requisitos:**
- Encriptación selectiva solo para datos de usuario
- Claves de encriptación fuera de la base de datos
- Mejor rendimiento (menos operaciones de encriptación)
- Mayor seguridad (claves separadas de los datos)
- Integración con Keycloak

## Decisión

Implementar **encriptación selectiva solo para datos de usuario** con **claves almacenadas en Keycloak** como atributos personalizados del usuario.

### Estrategia de Encriptación para Datos de Usuario

#### 1. Encriptación Selectiva

**Solo se encriptan:**
- Datos de usuario sensibles:
  - `users.profile_data` (datos personales sensibles)
  - `users.preferences` (preferencias privadas)
  - Cualquier campo marcado como `@Encrypted` en la entidad User

**No se encriptan:**
- Datos de configuración (KeycloakConfiguration.clientSecret se mantiene con encriptación actual)
- Datos de contenido público
- Metadatos
- Configuraciones generales

#### 2. Almacenamiento de Claves en Keycloak

**Arquitectura:**
```
Usuario en BlockTics
  ↓
Datos sensibles del usuario
  ↓
Generar DEK único por usuario
  ↓
Encriptar datos con DEK
  ↓
Almacenar DEK encriptado en Keycloak (atributo personalizado)
  ↓
Almacenar datos encriptados en BlockTics BD
```

**Proceso:**
1. **Generar DEK**: Clave única de encriptación de datos (DEK) por usuario
2. **Encriptar Datos**: Usar DEK para encriptar datos sensibles del usuario
3. **Encriptar DEK con KEK**: Encriptar DEK con KEK (clave maestra)
4. **Almacenar DEK encriptado en Keycloak**: Como atributo personalizado del usuario (`user_encryption_key`)
5. **Almacenar datos encriptados en BlockTics**: En la tabla `users` o `encrypted_fields`

#### 3. Modelo de Datos

**Keycloak User Attributes:**
```json
{
  "user_encryption_key": "<DEK encriptado con KEK>",
  "user_encryption_key_id": "<ID de la KEK usada>",
  "user_encryption_algorithm": "AES-256-GCM"
}
```

**BlockTics Database:**
```sql
-- Tabla users (sin cambios en estructura)
-- profile_data y preferences se almacenan encriptados
-- La DEK encriptada se almacena en Keycloak, no en BD
```

#### 4. Proceso de Encriptación

```java
@Service
public class UserEncryptionService {
    
    @Autowired
    private KeycloakUserService keycloakUserService;
    
    @Autowired
    private KeyManagementService keyManagementService;
    
    /**
     * Encriptar datos sensibles de usuario
     */
    public EncryptedUserData encryptUserData(UUID userId, String plainText) {
        // 1. Generar DEK único para este usuario
        SecretKey dek = generateDEK();
        
        // 2. Encriptar datos con DEK
        byte[] encryptedData = encryptWithDEK(plainText, dek);
        
        // 3. Obtener KEK (clave maestra)
        SecretKey kek = keyManagementService.getActiveMasterKey();
        String keyId = keyManagementService.getActiveMasterKeyId();
        
        // 4. Encriptar DEK con KEK
        byte[] encryptedDEK = encryptDEK(dek, kek);
        
        // 5. Almacenar DEK encriptado en Keycloak (atributo personalizado)
        String keycloakUserId = getUserKeycloakId(userId);
        keycloakUserService.setUserAttribute(
            keycloakUserId, 
            "user_encryption_key", 
            Base64.encode(encryptedDEK)
        );
        keycloakUserService.setUserAttribute(
            keycloakUserId, 
            "user_encryption_key_id", 
            keyId
        );
        
        // 6. Retornar datos encriptados (para almacenar en BD)
        return new EncryptedUserData(encryptedData, keyId);
    }
    
    /**
     * Desencriptar datos sensibles de usuario
     */
    public String decryptUserData(UUID userId, EncryptedUserData encryptedData) {
        // 1. Obtener DEK encriptado desde Keycloak
        String keycloakUserId = getUserKeycloakId(userId);
        String encryptedDEKBase64 = keycloakUserService.getUserAttribute(
            keycloakUserId, 
            "user_encryption_key"
        );
        
        if (encryptedDEKBase64 == null) {
            throw new EncryptionException("DEK no encontrado en Keycloak para usuario: " + userId);
        }
        
        // 2. Obtener KEK (clave maestra)
        SecretKey kek = keyManagementService.getActiveMasterKey();
        
        // 3. Desencriptar DEK con KEK
        byte[] encryptedDEK = Base64.decode(encryptedDEKBase64);
        SecretKey dek = decryptDEK(encryptedDEK, kek);
        
        // 4. Desencriptar datos con DEK
        return decryptWithDEK(encryptedData.getEncryptedValue(), dek);
    }
}
```

### Ventajas

1. **Mejor Rendimiento:**
   - Solo se encriptan datos de usuario (no todos los datos sensibles)
   - Menos operaciones de encriptación/desencriptación
   - Mejor rendimiento general del sistema

2. **Mayor Seguridad:**
   - Claves de encriptación (DEKs) fuera de la base de datos
   - Almacenadas en Keycloak (sistema separado)
   - Si se roba la BD, las claves no están comprometidas
   - Keycloak ya tiene medidas de seguridad robustas

3. **Separación de Responsabilidades:**
   - Keycloak maneja identidad y claves de encriptación
   - BlockTics maneja datos de negocio
   - Separación clara de concerns

4. **Integración Natural:**
   - Keycloak ya gestiona usuarios
   - Atributos personalizados son una feature estándar
   - No requiere infraestructura adicional

5. **Escalabilidad:**
   - Keycloak puede escalar independientemente
   - No impacta la base de datos principal
   - Gestión de claves centralizada

### Desventajas

1. **Dependencia de Keycloak:**
   - Si Keycloak está caído, no se pueden desencriptar datos
   - Requiere estrategia de resiliencia (caché, fallback)

2. **Complejidad Adicional:**
   - Requiere sincronización entre BlockTics y Keycloak
   - Manejo de errores más complejo

3. **Migración:**
   - Datos existentes necesitan migración
   - DEKs existentes deben moverse a Keycloak

### Estrategia de Resiliencia

1. **Caché de DEKs:**
   - Cachear DEKs desencriptadas en memoria (con TTL corto)
   - Reducir llamadas a Keycloak

2. **Fallback:**
   - Si Keycloak no está disponible, usar DEKs desde BD (modo legacy)
   - Migrar gradualmente a Keycloak

3. **Circuit Breaker:**
   - Implementar circuit breaker para llamadas a Keycloak
   - Fallback automático si Keycloak falla

### Implementación

#### Fase 1: Preparación
1. Crear `UserEncryptionService` con soporte para Keycloak
2. Agregar métodos en `KeycloakUserService` para gestionar atributos personalizados
3. Implementar caché de DEKs

#### Fase 2: Migración
1. Migrar DEKs existentes a Keycloak
2. Actualizar servicios para usar Keycloak
3. Mantener compatibilidad con modo legacy

#### Fase 3: Optimización
1. Remover encriptación de datos no críticos
2. Optimizar consultas
3. Monitorear rendimiento

### Alternativas Consideradas

1. **HashiCorp Vault:**
   - Más robusto pero requiere infraestructura adicional
   - Más complejo de configurar
   - Overhead innecesario para este caso

2. **AWS KMS / Azure Key Vault:**
   - Requiere servicios cloud
   - No es portable
   - Costos adicionales

3. **Mantener en BD:**
   - Más simple pero menos seguro
   - Claves comprometidas si se roba BD
   - Impacto en rendimiento

### Decisión Final

**Usar Keycloak para almacenar DEKs de usuarios** porque:
- Ya está en la infraestructura
- Maneja datos sensibles de usuarios
- Separación natural de responsabilidades
- Mejor seguridad (claves fuera de BD)
- Mejor rendimiento (solo datos de usuario)

## Consecuencias

### Positivas
- ✅ Mejor rendimiento (menos encriptación)
- ✅ Mayor seguridad (claves fuera de BD)
- ✅ Separación de responsabilidades
- ✅ Integración natural con Keycloak

### Negativas
- ⚠️ Dependencia de Keycloak (requiere resiliencia)
- ⚠️ Complejidad adicional (sincronización)
- ⚠️ Migración de datos existentes

### Mitigaciones
- Implementar caché de DEKs
- Circuit breaker para Keycloak
- Modo legacy como fallback
- Migración gradual

## Revisión de Seguridad y Optimización

**IMPORTANTE:** Ver [Revisión de Seguridad y Optimización](./0045-revision-seguridad-optimizacion.md) para:
- Análisis detallado de vulnerabilidades
- Mejores prácticas de seguridad
- Optimizaciones de rendimiento
- Mejoras recomendadas (prioridad alta, media, baja)

## Referencias

- [ADR-0030: Encriptación de Datos Sensibles](./0030-encriptacion-datos-sensibles.md)
- [ADR-0031: Encriptación a Nivel de Base de Datos](./0031-encriptacion-db-proteccion-robos.md)
- [Revisión de Seguridad y Optimización](./0045-revision-seguridad-optimizacion.md)
- [Keycloak User Attributes Documentation](https://www.keycloak.org/docs/latest/server_admin/#_user-attributes)
- [Keycloak Admin Client API](https://www.keycloak.org/docs-api/latest/rest-api/index.html#_users_resource)

