# ADR-0046: Optimización de Búsquedas de Usuarios con Datos Encriptados

## Estado

Aceptado

## Fecha

2025-01-11

## Contexto

Con la implementación de encriptación selectiva para datos de usuario (ADR-0045), los campos `profile_data` y `preferences` se encriptan antes de almacenarse en la base de datos. Esto presenta desafíos de rendimiento para las búsquedas de usuarios:

**Problemas identificados:**
1. **Búsquedas en campos encriptados**: No se pueden buscar dentro de `profile_data` y `preferences` encriptados sin desencriptar cada registro
2. **Índices GIN en JSONB**: Los índices GIN en campos JSONB no funcionan con datos encriptados
3. **Carga innecesaria**: En listados de usuarios, no se necesitan `profile_data` y `preferences`, pero se cargan y desencriptan
4. **Rendimiento**: Desencriptar datos para cada usuario en un listado es muy costoso

**Requisitos:**
- Las búsquedas de usuarios deben ser rápidas (no afectadas por encriptación)
- Los listados no deben cargar datos encriptados innecesariamente
- Solo desencriptar cuando se accede al detalle del usuario
- Mantener búsquedas eficientes en campos no encriptados

## Decisión

Implementar **estrategia de carga diferida (lazy loading)** y **proyecciones JPA** para optimizar búsquedas de usuarios:

1. **Campos de búsqueda no encriptados**: Mantener campos de búsqueda (username, email, firstName, lastName) sin encriptar
2. **Proyecciones para listados**: Usar proyecciones JPA para no cargar `profile_data` y `preferences` en listados
3. **Lazy loading**: Desencriptar `profile_data` y `preferences` solo cuando se accede al detalle del usuario
4. **DTOs diferenciados**: Crear DTOs ligeros para listados y DTOs completos para detalles
5. **Caché de listados**: Cachear listados sin datos encriptados

### Estrategia de Optimización

#### 1. Campos de Búsqueda vs. Datos Sensibles

**Campos NO encriptados (para búsquedas):**
- `username` - Búsqueda por nombre de usuario
- `email` - Búsqueda por email
- `first_name` - Búsqueda por nombre
- `last_name` - Búsqueda por apellido
- `status` - Filtro por estado
- `organization_id` - Filtro por organización
- `instance_id` - Filtro por instancia

**Campos encriptados (solo en detalle):**
- `profile_data` - Datos personales sensibles (solo se desencripta en detalle)
- `preferences` - Preferencias privadas (solo se desencripta en detalle)

#### 2. Proyecciones JPA para Listados

```java
// Proyección para listados (sin datos encriptados)
public interface UserSummaryProjection {
    UUID getId();
    String getKeycloakId();
    UUID getInstanceId();
    UUID getOrganizationId();
    String getUsername();
    String getEmail();
    String getFirstName();
    String getLastName();
    String getLocale();
    String getTimezone();
    User.UserStatus getStatus();
    LocalDateTime getLastLoginAt();
    LocalDateTime getCreatedAt();
    LocalDateTime getUpdatedAt();
    // NO incluye profile_data ni preferences
}

// Repositorio con proyección
@Repository
public interface UserRepository extends JpaRepository<User, UUID> {
    
    // Listado con proyección (sin datos encriptados)
    @Query("SELECT u FROM User u WHERE u.instanceId = :instanceId")
    Page<UserSummaryProjection> findSummaryByInstanceId(
        @Param("instanceId") UUID instanceId,
        Pageable pageable
    );
    
    // Búsqueda con proyección (sin datos encriptados)
    @Query("""
        SELECT u FROM User u 
        WHERE u.instanceId = :instanceId
        AND (:username IS NULL OR LOWER(u.username) LIKE LOWER(CONCAT('%', :username, '%')))
        AND (:email IS NULL OR LOWER(u.email) LIKE LOWER(CONCAT('%', :email, '%')))
        AND (:firstName IS NULL OR LOWER(u.firstName) LIKE LOWER(CONCAT('%', :firstName, '%')))
        AND (:lastName IS NULL OR LOWER(u.lastName) LIKE LOWER(CONCAT('%', :lastName, '%')))
        AND (:status IS NULL OR u.status = :status)
        AND (:organizationId IS NULL OR u.organizationId = :organizationId)
        """)
    Page<UserSummaryProjection> findSummaryByInstanceIdWithFilters(
        @Param("instanceId") UUID instanceId,
        @Param("username") String username,
        @Param("email") String email,
        @Param("firstName") String firstName,
        @Param("lastName") String lastName,
        @Param("status") User.UserStatus status,
        @Param("organizationId") UUID organizationId,
        Pageable pageable
    );
}
```

#### 3. DTOs Diferenciados

```java
// DTO ligero para listados (sin datos encriptados)
@Data
@Builder
public class UserSummaryDto {
    private UUID id;
    private String keycloakId;
    private UUID instanceId;
    private UUID organizationId;
    private String username;
    private String email;
    private String firstName;
    private String lastName;
    private String locale;
    private String timezone;
    private User.UserStatus status;
    private LocalDateTime lastLoginAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    // NO incluye profileData ni preferences
}

// DTO completo para detalles (con datos encriptados desencriptados)
@Data
@Builder
public class UserDetailDto extends UserSummaryDto {
    private Map<String, Object> profileData; // Desencriptado solo en detalle
    private Map<String, Object> preferences; // Desencriptado solo en detalle
    private List<String> roles;
}
```

#### 4. Servicio Optimizado

```java
@Service
public class KeycloakUserService {
    
    private final UserEncryptionService userEncryptionService;
    
    /**
     * Lista usuarios (sin datos encriptados) - RÁPIDO
     */
    public Page<UserSummaryDto> findSummaryByInstanceId(
            UUID instanceId, 
            Pageable pageable) {
        log.debug("Listando usuarios de instancia: {} (sin datos encriptados)", instanceId);
        
        // Usar proyección para no cargar datos encriptados
        Page<UserSummaryProjection> projections = userRepository
            .findSummaryByInstanceId(instanceId, pageable);
        
        // Mapear a DTO ligero (sin desencriptar)
        return projections.map(this::toSummaryDto);
    }
    
    /**
     * Busca usuarios (sin datos encriptados) - RÁPIDO
     */
    public Page<UserSummaryDto> searchUsersSummary(
            UUID instanceId,
            UserSearchRequest searchRequest,
            Pageable pageable) {
        log.debug("Buscando usuarios de instancia: {} (sin datos encriptados)", instanceId);
        
        // Usar proyección para no cargar datos encriptados
        Page<UserSummaryProjection> projections = userRepository
            .findSummaryByInstanceIdWithFilters(
                instanceId,
                searchRequest.getUsername(),
                searchRequest.getEmail(),
                searchRequest.getFirstName(),
                searchRequest.getLastName(),
                searchRequest.getStatus(),
                searchRequest.getOrganizationId(),
                pageable
            );
        
        // Mapear a DTO ligero (sin desencriptar)
        return projections.map(this::toSummaryDto);
    }
    
    /**
     * Obtiene detalle de usuario (con datos encriptados desencriptados) - MÁS LENTO
     */
    public UserDetailDto findDetailById(UUID userId) {
        log.debug("Obteniendo detalle de usuario: {} (con datos encriptados)", userId);
        
        User user = userRepository.findById(userId)
            .orElseThrow(() -> new EntityNotFoundException("Usuario no encontrado: " + userId));
        
        // Mapear campos básicos (sin desencriptar aún)
        UserDetailDto dto = toDetailDto(user);
        
        // Desencriptar profile_data solo si existe
        if (user.getProfileData() != null && !user.getProfileData().isEmpty()) {
            try {
                // Obtener datos encriptados desde BD
                EncryptedUserData encryptedProfileData = getEncryptedProfileData(user);
                
                // Desencriptar solo cuando se necesita
                String decryptedProfileData = userEncryptionService.decryptUserData(
                    userId, 
                    encryptedProfileData
                );
                
                dto.setProfileData(parseJson(decryptedProfileData));
            } catch (Exception e) {
                log.warn("Error desencriptando profile_data para usuario: {}", userId, e);
                dto.setProfileData(Map.of());
            }
        }
        
        // Desencriptar preferences solo si existe
        if (user.getPreferences() != null && !user.getPreferences().isEmpty()) {
            try {
                // Obtener datos encriptados desde BD
                EncryptedUserData encryptedPreferences = getEncryptedPreferences(user);
                
                // Desencriptar solo cuando se necesita
                String decryptedPreferences = userEncryptionService.decryptUserData(
                    userId, 
                    encryptedPreferences
                );
                
                dto.setPreferences(parseJson(decryptedPreferences));
            } catch (Exception e) {
                log.warn("Error desencriptando preferences para usuario: {}", userId, e);
                dto.setPreferences(Map.of());
            }
        }
        
        return dto;
    }
    
    private UserSummaryDto toSummaryDto(UserSummaryProjection projection) {
        return UserSummaryDto.builder()
            .id(projection.getId())
            .keycloakId(projection.getKeycloakId())
            .instanceId(projection.getInstanceId())
            .organizationId(projection.getOrganizationId())
            .username(projection.getUsername())
            .email(projection.getEmail())
            .firstName(projection.getFirstName())
            .lastName(projection.getLastName())
            .locale(projection.getLocale())
            .timezone(projection.getTimezone())
            .status(projection.getStatus())
            .lastLoginAt(projection.getLastLoginAt())
            .createdAt(projection.getCreatedAt())
            .updatedAt(projection.getUpdatedAt())
            .build();
    }
}
```

#### 5. Almacenamiento de Datos Encriptados

**Opción A: Campos separados (recomendado)**
```sql
-- Almacenar datos encriptados en campos separados
ALTER TABLE users ADD COLUMN profile_data_encrypted BYTEA;
ALTER TABLE users ADD COLUMN preferences_encrypted BYTEA;
ALTER TABLE users ADD COLUMN profile_data_iv BYTEA;
ALTER TABLE users ADD COLUMN preferences_iv BYTEA;
ALTER TABLE users ADD COLUMN profile_data_key_id VARCHAR(255);
ALTER TABLE users ADD COLUMN preferences_key_id VARCHAR(255);

-- Mantener profile_data y preferences como NULL en BD
-- Solo se usan para desencriptar cuando se necesita
```

**Opción B: Tabla encrypted_fields (actual)**
```sql
-- Usar tabla encrypted_fields existente
-- profile_data y preferences se almacenan en encrypted_fields
-- users.profile_data y users.preferences se mantienen como NULL
```

#### 6. Caché de Listados

```java
@Service
public class KeycloakUserService {
    
    @Cacheable(value = "user-summaries", key = "#instanceId + '_' + #pageable.pageNumber + '_' + #pageable.pageSize")
    public Page<UserSummaryDto> findSummaryByInstanceId(
            UUID instanceId, 
            Pageable pageable) {
        // Implementación con proyección
    }
    
    @CacheEvict(value = "user-summaries", allEntries = true)
    public UserDto updateUser(UUID userId, UserUpdateRequest request) {
        // Invalidar caché al actualizar
    }
}
```

### Ventajas

1. **Rendimiento mejorado**:
   - Listados no cargan datos encriptados (más rápido)
   - Búsquedas solo en campos no encriptados (índices funcionan)
   - Desencriptación solo cuando se necesita (lazy loading)

2. **Escalabilidad**:
   - Búsquedas eficientes incluso con muchos usuarios
   - Caché de listados reduce carga en BD
   - Proyecciones JPA reducen memoria

3. **Seguridad**:
   - Datos sensibles solo se desencriptan cuando se accede al detalle
   - Menos exposición de datos encriptados
   - Auditoría solo en accesos a detalles

4. **Compatibilidad**:
   - No afecta búsquedas existentes
   - APIs pueden usar DTOs diferenciados
   - Migración gradual posible

### Desventajas

1. **Complejidad adicional**:
   - Requiere proyecciones JPA
   - DTOs diferenciados
   - Lógica de desencriptación en servicio

2. **Búsquedas limitadas**:
   - No se puede buscar dentro de `profile_data` o `preferences` encriptados
   - Solo búsquedas en campos no encriptados

3. **Migración**:
   - Requiere migración de datos existentes
   - Actualizar APIs para usar DTOs diferenciados

### Mitigaciones

1. **Búsquedas en datos encriptados**:
   - Si se necesita buscar en `profile_data`, mantener campos de búsqueda no encriptados
   - Ejemplo: `profile_data_search` (no encriptado) para búsquedas, `profile_data` (encriptado) para datos completos

2. **Migración gradual**:
   - Implementar proyecciones primero
   - Migrar APIs gradualmente
   - Mantener compatibilidad con DTOs antiguos

3. **Documentación**:
   - Documentar qué campos son encriptados
   - Guías de uso de DTOs diferenciados
   - Ejemplos de uso

## Implementación

### Fase 1: Proyecciones y DTOs
1. Crear `UserSummaryProjection`
2. Crear `UserSummaryDto` y `UserDetailDto`
3. Agregar métodos de repositorio con proyecciones

### Fase 2: Servicio Optimizado
1. Implementar métodos de listado con proyecciones
2. Implementar método de detalle con lazy loading
3. Agregar caché de listados

### Fase 3: APIs
1. Actualizar endpoints de listado para usar `UserSummaryDto`
2. Actualizar endpoints de detalle para usar `UserDetailDto`
3. Documentar cambios en APIs

### Fase 4: Migración
1. Migrar datos existentes
2. Actualizar tests
3. Monitorear rendimiento

## Referencias

- [ADR-0045: Encriptación de Datos de Usuario con Claves en Keycloak](./0045-encriptacion-datos-usuario-keycloak.md)
- [ADR-0024: Optimización de Consultas e Indexación](./0024-optimizacion-consultas-indexacion.md)
- [Spring Data JPA Projections](https://docs.spring.io/spring-data/jpa/docs/current/reference/html/#projections)

