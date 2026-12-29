# ADR-0030: Encriptación de Datos Sensibles con Claves Únicas por Registro

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita almacenar información sensible de manera segura. La información sensible debe estar codificada usando un algoritmo o clave diferente en cada registro para maximizar la seguridad.

Requisitos:
- Encriptación de datos sensibles
- Clave única por registro
- Algoritmo de encriptación robusto
- Gestión segura de claves
- Performance aceptable
- Recuperación de datos

## Decisión

Implementar **sistema de encriptación de datos sensibles** con **clave única por registro** usando **Envelope Encryption** (encriptación por sobre).

### Estrategia de Encriptación

#### 1. Envelope Encryption (Encriptación por Sobre)

**Arquitectura:**
```
Data Encryption Key (DEK) - Clave única por registro
  ↓ (encriptado con)
Key Encryption Key (KEK) - Clave maestra
  ↓ (almacenado en)
Key Management Service (KMS) o Key Vault
```

**Proceso:**
1. **Generar DEK**: Clave única de encriptación de datos (DEK) por registro
2. **Encriptar Datos**: Usar DEK para encriptar datos sensibles
3. **Encriptar DEK**: Encriptar DEK con KEK (clave maestra)
4. **Almacenar**: Almacenar datos encriptados + DEK encriptado

#### 2. Modelo de Datos

```sql
CREATE TABLE encrypted_fields (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    entity_type VARCHAR(100) NOT NULL, -- CONTENT, USER, CONFIGURATION, etc.
    entity_id UUID NOT NULL, -- ID de la entidad
    field_name VARCHAR(100) NOT NULL, -- Nombre del campo encriptado
    encrypted_value BYTEA NOT NULL, -- Valor encriptado
    encrypted_dek BYTEA NOT NULL, -- DEK encriptado con KEK
    algorithm VARCHAR(50) NOT NULL DEFAULT 'AES-256-GCM', -- Algoritmo usado
    iv BYTEA NOT NULL, -- Initialization Vector (único por registro)
    key_id VARCHAR(255), -- ID de la clave maestra (KEK) usada
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT encrypted_fields_unique UNIQUE (entity_type, entity_id, field_name)
);

CREATE INDEX idx_encrypted_fields_entity ON encrypted_fields(entity_type, entity_id);
CREATE INDEX idx_encrypted_fields_field ON encrypted_fields(field_name);
```

#### 3. Servicio de Encriptación

```java
@Service
public class EncryptionService {
    
    @Autowired
    private KeyManagementService keyManagementService;
    
    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int KEY_SIZE = 256; // 256 bits
    private static final int IV_SIZE = 12; // 12 bytes para GCM
    private static final int TAG_SIZE = 128; // 128 bits para GCM
    
    /**
     * Encriptar datos sensibles con clave única por registro
     */
    public EncryptedData encrypt(String data, String entityType, UUID entityId, String fieldName) {
        try {
            // 1. Generar DEK único para este registro
            SecretKey dek = generateDEK();
            
            // 2. Generar IV único
            byte[] iv = generateIV();
            
            // 3. Encriptar datos con DEK
            byte[] encryptedData = encryptWithDEK(data, dek, iv);
            
            // 4. Obtener KEK (clave maestra)
            SecretKey kek = keyManagementService.getMasterKey();
            String keyId = keyManagementService.getCurrentKeyId();
            
            // 5. Encriptar DEK con KEK
            byte[] encryptedDEK = encryptDEK(dek, kek);
            
            // 6. Crear objeto de datos encriptados
            EncryptedData encrypted = new EncryptedData();
            encrypted.setEncryptedValue(encryptedData);
            encrypted.setEncryptedDEK(encryptedDEK);
            encrypted.setIV(iv);
            encrypted.setAlgorithm(ALGORITHM);
            encrypted.setKeyId(keyId);
            
            return encrypted;
            
        } catch (Exception e) {
            throw new EncryptionException("Failed to encrypt data", e);
        }
    }
    
    /**
     * Desencriptar datos sensibles
     */
    public String decrypt(EncryptedData encryptedData) {
        try {
            // 1. Obtener KEK (clave maestra)
            SecretKey kek = keyManagementService.getMasterKey(encryptedData.getKeyId());
            
            // 2. Desencriptar DEK con KEK
            SecretKey dek = decryptDEK(encryptedData.getEncryptedDEK(), kek);
            
            // 3. Desencriptar datos con DEK
            String decryptedData = decryptWithDEK(
                encryptedData.getEncryptedValue(),
                dek,
                encryptedData.getIV()
            );
            
            return decryptedData;
            
        } catch (Exception e) {
            throw new EncryptionException("Failed to decrypt data", e);
        }
    }
    
    /**
     * Generar DEK único (Data Encryption Key)
     */
    private SecretKey generateDEK() {
        KeyGenerator keyGenerator = KeyGenerator.getInstance("AES");
        keyGenerator.init(KEY_SIZE);
        return keyGenerator.generateKey();
    }
    
    /**
     * Generar IV único (Initialization Vector)
     */
    private byte[] generateIV() {
        SecureRandom random = new SecureRandom();
        byte[] iv = new byte[IV_SIZE];
        random.nextBytes(iv);
        return iv;
    }
    
    /**
     * Encriptar datos con DEK
     */
    private byte[] encryptWithDEK(String data, SecretKey dek, byte[] iv) 
            throws Exception {
        Cipher cipher = Cipher.getInstance(ALGORITHM);
        GCMParameterSpec parameterSpec = new GCMParameterSpec(TAG_SIZE, iv);
        cipher.init(Cipher.ENCRYPT_MODE, dek, parameterSpec);
        return cipher.doFinal(data.getBytes(StandardCharsets.UTF_8));
    }
    
    /**
     * Desencriptar datos con DEK
     */
    private String decryptWithDEK(byte[] encryptedData, SecretKey dek, byte[] iv) 
            throws Exception {
        Cipher cipher = Cipher.getInstance(ALGORITHM);
        GCMParameterSpec parameterSpec = new GCMParameterSpec(TAG_SIZE, iv);
        cipher.init(Cipher.DECRYPT_MODE, dek, parameterSpec);
        byte[] decrypted = cipher.doFinal(encryptedData);
        return new String(decrypted, StandardCharsets.UTF_8);
    }
    
    /**
     * Encriptar DEK con KEK
     */
    private byte[] encryptDEK(SecretKey dek, SecretKey kek) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        GCMParameterSpec parameterSpec = new GCMParameterSpec(128, iv);
        cipher.init(Cipher.ENCRYPT_MODE, kek, parameterSpec);
        
        // Incluir IV en el resultado
        byte[] encryptedDEK = cipher.doFinal(dek.getEncoded());
        return combineIVAndData(iv, encryptedDEK);
    }
    
    /**
     * Desencriptar DEK con KEK
     */
    private SecretKey decryptDEK(byte[] encryptedDEKWithIV, SecretKey kek) 
            throws Exception {
        byte[][] parts = separateIVAndData(encryptedDEKWithIV);
        byte[] iv = parts[0];
        byte[] encryptedDEK = parts[1];
        
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        GCMParameterSpec parameterSpec = new GCMParameterSpec(128, iv);
        cipher.init(Cipher.DECRYPT_MODE, kek, parameterSpec);
        
        byte[] dekBytes = cipher.doFinal(encryptedDEK);
        return new SecretKeySpec(dekBytes, "AES");
    }
}
```

#### 4. Gestión de Claves Maestras (KEK)

```java
@Service
public class KeyManagementService {
    
    @Autowired
    private KeyVaultService keyVaultService; // Key Vault externo o interno
    
    /**
     * Obtener clave maestra actual
     */
    public SecretKey getMasterKey() {
        return getMasterKey(null); // Usar clave actual
    }
    
    /**
     * Obtener clave maestra por ID
     */
    public SecretKey getMasterKey(String keyId) {
        if (keyId == null) {
            keyId = getCurrentKeyId();
        }
        
        // Obtener desde Key Vault
        byte[] keyBytes = keyVaultService.getKey(keyId);
        return new SecretKeySpec(keyBytes, "AES");
    }
    
    /**
     * Obtener ID de clave maestra actual
     */
    public String getCurrentKeyId() {
        return keyVaultService.getCurrentKeyId();
    }
    
    /**
     * Rotar clave maestra
     */
    public void rotateMasterKey() {
        // Generar nueva clave maestra
        String newKeyId = keyVaultService.generateNewKey();
        
        // Re-encriptar todas las DEKs con nueva KEK
        reencryptAllDEKs(newKeyId);
        
        // Marcar nueva clave como actual
        keyVaultService.setCurrentKeyId(newKeyId);
    }
    
    /**
     * Re-encriptar todas las DEKs con nueva KEK
     */
    private void reencryptAllDEKs(String newKeyId) {
        // Este proceso debe ser cuidadoso para no perder datos
        // Idealmente hacer en background con backup
        List<EncryptedField> fields = encryptedFieldRepository.findAll();
        
        SecretKey oldKEK = keyVaultService.getKey(getCurrentKeyId());
        SecretKey newKEK = keyVaultService.getKey(newKeyId);
        
        for (EncryptedField field : fields) {
            try {
                // Desencriptar DEK con KEK antigua
                SecretKey dek = decryptDEK(field.getEncryptedDEK(), oldKEK);
                
                // Re-encriptar DEK con KEK nueva
                byte[] newEncryptedDEK = encryptDEK(dek, newKEK);
                
                // Actualizar campo
                field.setEncryptedDEK(newEncryptedDEK);
                field.setKeyId(newKeyId);
                encryptedFieldRepository.save(field);
                
            } catch (Exception e) {
                log.error("Failed to re-encrypt DEK for field: " + field.getId(), e);
                // Manejar error apropiadamente
            }
        }
    }
}
```

#### 5. Key Vault (Almacenamiento de Claves)

```java
@Service
public class KeyVaultService {
    
    // Opción 1: Key Vault interno (encriptado en base de datos)
    @Autowired
    private KeyVaultRepository keyVaultRepository;
    
    // Opción 2: Key Vault externo (HashiCorp Vault, AWS KMS, etc.)
    // private ExternalKeyVaultClient keyVaultClient;
    
    /**
     * Obtener clave desde Key Vault
     */
    public byte[] getKey(String keyId) {
        // Opción 1: Desde base de datos (encriptado)
        KeyVaultEntry entry = keyVaultRepository.findByKeyId(keyId)
            .orElseThrow(() -> new KeyNotFoundException(keyId));
        
        // Desencriptar con clave raíz (en memoria, nunca en BD)
        return decryptWithRootKey(entry.getEncryptedKey());
        
        // Opción 2: Desde Key Vault externo
        // return keyVaultClient.getKey(keyId);
    }
    
    /**
     * Generar nueva clave maestra
     */
    public String generateNewKey() {
        // Generar clave AES-256
        KeyGenerator keyGenerator = KeyGenerator.getInstance("AES");
        keyGenerator.init(256);
        SecretKey newKey = keyGenerator.generateKey();
        
        // Encriptar con clave raíz y almacenar
        String keyId = UUID.randomUUID().toString();
        byte[] encryptedKey = encryptWithRootKey(newKey.getEncoded());
        
        KeyVaultEntry entry = new KeyVaultEntry();
        entry.setKeyId(keyId);
        entry.setEncryptedKey(encryptedKey);
        entry.setCreatedAt(LocalDateTime.now());
        entry.setIsActive(true);
        
        keyVaultRepository.save(entry);
        
        return keyId;
    }
    
    /**
     * Obtener ID de clave actual
     */
    public String getCurrentKeyId() {
        return keyVaultRepository.findCurrentKey()
            .map(KeyVaultEntry::getKeyId)
            .orElseThrow(() -> new KeyNotFoundException("No current key found"));
    }
    
    /**
     * Establecer clave actual
     */
    public void setCurrentKeyId(String keyId) {
        // Desactivar clave anterior
        keyVaultRepository.findAll().forEach(entry -> {
            entry.setIsActive(false);
            keyVaultRepository.save(entry);
        });
        
        // Activar nueva clave
        KeyVaultEntry entry = keyVaultRepository.findByKeyId(keyId)
            .orElseThrow(() -> new KeyNotFoundException(keyId));
        entry.setIsActive(true);
        keyVaultRepository.save(entry);
    }
}
```

#### 6. Tabla de Key Vault

```sql
CREATE TABLE key_vault (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    key_id VARCHAR(255) UNIQUE NOT NULL,
    encrypted_key BYTEA NOT NULL, -- Clave encriptada con clave raíz
    algorithm VARCHAR(50) NOT NULL DEFAULT 'AES-256',
    is_active BOOLEAN NOT NULL DEFAULT false,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    rotated_at TIMESTAMP,
    metadata JSONB,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT key_vault_key_id_unique UNIQUE (key_id)
);

CREATE INDEX idx_key_vault_active ON key_vault(is_active);
CREATE INDEX idx_key_vault_key_id ON key_vault(key_id);
```

### Uso de Encriptación

#### Encriptar Campo Sensible

```java
@Service
public class ContentService {
    
    @Autowired
    private EncryptionService encryptionService;
    
    @Autowired
    private EncryptedFieldRepository encryptedFieldRepository;
    
    public Content create(ContentDTO dto) {
        Content content = new Content();
        content.setTitle(dto.getTitle());
        content.setBody(dto.getBody());
        
        // Guardar contenido normal
        content = contentRepository.save(content);
        
        // Encriptar campos sensibles
        if (dto.getSensitiveData() != null) {
            EncryptedData encrypted = encryptionService.encrypt(
                dto.getSensitiveData(),
                "CONTENT",
                content.getId(),
                "sensitive_data"
            );
            
            EncryptedField field = new EncryptedField();
            field.setEntityType("CONTENT");
            field.setEntityId(content.getId());
            field.setFieldName("sensitive_data");
            field.setEncryptedValue(encrypted.getEncryptedValue());
            field.setEncryptedDEK(encrypted.getEncryptedDEK());
            field.setIV(encrypted.getIV());
            field.setAlgorithm(encrypted.getAlgorithm());
            field.setKeyId(encrypted.getKeyId());
            
            encryptedFieldRepository.save(field);
        }
        
        return content;
    }
    
    public Content getContent(UUID id) {
        Content content = contentRepository.findById(id)
            .orElseThrow(() -> new EntityNotFoundException("CONTENT", id));
        
        // Desencriptar campos sensibles
        Optional<EncryptedField> field = encryptedFieldRepository
            .findByEntityTypeAndEntityIdAndFieldName("CONTENT", id, "sensitive_data");
        
        if (field.isPresent()) {
            EncryptedData encrypted = new EncryptedData();
            encrypted.setEncryptedValue(field.get().getEncryptedValue());
            encrypted.setEncryptedDEK(field.get().getEncryptedDEK());
            encrypted.setIV(field.get().getIV());
            encrypted.setAlgorithm(field.get().getAlgorithm());
            encrypted.setKeyId(field.get().getKeyId());
            
            String decrypted = encryptionService.decrypt(encrypted);
            // Agregar a contenido (en memoria, no persistir desencriptado)
            content.setSensitiveData(decrypted);
        }
        
        return content;
    }
}
```

### Campos Sensibles Comunes

#### Campos que Requieren Encriptación

1. **Información Personal (PII)**
   - Emails personales
   - Números de teléfono
   - Direcciones
   - Información personal identificable

2. **Datos Financieros**
   - Información bancaria
   - Números de tarjeta
   - Información fiscal

3. **Datos de Configuración Sensibles**
   - API keys
   - Passwords
   - Tokens
   - Credenciales

4. **Datos de Usuario Sensibles**
   - Información personal
   - Datos de contacto privados
   - Preferencias sensibles

### Algoritmos de Encriptación

#### Algoritmo Principal: AES-256-GCM

**Razones:**
- **AES-256**: Estándar robusto, 256 bits
- **GCM (Galois/Counter Mode)**: Autenticación integrada
- **Performance**: Eficiente para encriptación/desencriptación
- **Seguridad**: Probado y ampliamente usado

**Características:**
- Autenticación integrada (AEAD)
- IV único por registro
- Protección contra manipulación
- Performance optimizada

### Gestión de Claves

#### Opciones de Key Vault

1. **Key Vault Interno** (Base de Datos)
   - Claves encriptadas en BD
   - Clave raíz en memoria (variable de entorno)
   - Más simple pero menos seguro

2. **Key Vault Externo** (Recomendado)
   - **HashiCorp Vault**: Open source
   - **AWS KMS**: Cloud key management
   - **Azure Key Vault**: Cloud key management
   - Más seguro, separación de responsabilidades

#### Rotación de Claves

**Estrategia:**
- Rotar clave maestra periódicamente (ej: cada 90 días)
- Re-encriptar todas las DEKs con nueva KEK
- Mantener claves antiguas para datos antiguos
- Proceso en background con backup

### Seguridad Adicional

#### 1. Clave Raíz

- **Nunca en base de datos**: Clave raíz solo en memoria
- **Variable de entorno**: O desde servicio externo
- **Separación de responsabilidades**: Diferente persona/máquina

#### 2. Acceso a Datos Encriptados

- **Least Privilege**: Solo servicios específicos pueden desencriptar
- **Auditoría**: Log de todos los accesos a datos encriptados
- **Rate Limiting**: Limitar accesos a datos sensibles

#### 3. Backup y Recuperación

- **Backups encriptados**: Backups también encriptados
- **Recuperación de claves**: Procedimiento seguro de recuperación
- **Documentación**: Documentar procedimientos de recuperación

## Consecuencias

### Positivas
- **Seguridad Máxima**: Cada registro con clave única
- **Protección de Datos**: Datos sensibles protegidos
- **Cumplimiento**: Cumplimiento de regulaciones (GDPR, etc.)
- **Flexibilidad**: Puede usar Key Vault externo

### Negativas
- **Performance**: Encriptación/desencriptación agrega overhead
- **Complejidad**: Sistema más complejo
- **Gestión de Claves**: Requiere gestión cuidadosa de claves
- **Recuperación**: Más complejo recuperar datos

### Mitigaciones
- Caché de datos desencriptados (en memoria, con TTL corto)
- Optimización de algoritmos de encriptación
- Documentación clara de gestión de claves
- Procedimientos de recuperación bien documentados

## Implementación

### Herramientas

**Backend:**
- **Java Cryptography Extension (JCE)**: Para algoritmos de encriptación
- **Key Vault**: HashiCorp Vault, AWS KMS, Azure Key Vault, o interno
- **Spring Vault**: Para integración con HashiCorp Vault

## Notas

- Cada registro tiene su propia DEK única
- DEKs están encriptados con KEK (clave maestra)
- KEK debe estar en Key Vault seguro
- Rotar claves periódicamente
- Documentar procedimientos de recuperación
- Nunca almacenar claves en código o logs

