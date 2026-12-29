# ADR-0027: Manejo de Errores Robusto en Cada Capa

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita un manejo robusto de errores en cada capa para evitar errores no controlados. Cada capa debe manejar sus propios errores, validaciones y controles de fallos.

Requisitos:
- Manejo de errores en cada capa
- Validaciones en cada capa
- Evitar errores no controlados
- Controles de fallos robustos
- Mensajes de error claros y accionables

## Decisión

Implementar **sistema de manejo de errores robusto** con **validaciones en cada capa** y **controles de fallos** para evitar errores no controlados.

### Arquitectura de Manejo de Errores

```
┌─────────────────────────────────────┐
│   Frontend Layer                     │
│   - Error Boundaries                 │
│   - Error Handling                   │
│   - User-Friendly Messages          │
└──────────────┬──────────────────────┘
               │
               ▼
┌─────────────────────────────────────┐
│   API Layer                          │
│   - Global Exception Handler         │
│   - Error Mapping                    │
│   - Validation                       │
└──────────────┬──────────────────────┘
               │
               ▼
┌─────────────────────────────────────┐
│   Business Logic Layer               │
│   - Business Exceptions              │
│   - Validation                       │
│   - Error Handling                   │
└──────────────┬──────────────────────┘
               │
               ▼
┌─────────────────────────────────────┐
│   Data Access Layer                  │
│   - Database Exceptions              │
│   - Transaction Handling             │
│   - Error Recovery                   │
└─────────────────────────────────────┘
```

### 1. Frontend Layer (JavaScript)

#### Error Boundaries

```javascript
// Error Boundary para componentes
class ErrorBoundary {
    constructor(container) {
        this.container = container;
        this.error = null;
        this.errorInfo = null;
    }
    
    catchError(error, errorInfo) {
        this.error = error;
        this.errorInfo = errorInfo;
        this.renderError();
    }
    
    renderError() {
        const errorElement = document.createElement('div');
        errorElement.className = 'error-boundary';
        errorElement.innerHTML = `
            <div class="error-message">
                <h2>Something went wrong</h2>
                <p>${this.getUserFriendlyMessage(this.error)}</p>
                <button onclick="location.reload()">Reload Page</button>
            </div>
        `;
        this.container.innerHTML = '';
        this.container.appendChild(errorElement);
    }
    
    getUserFriendlyMessage(error) {
        if (error instanceof NetworkError) {
            return 'Network error. Please check your connection.';
        }
        if (error instanceof ValidationError) {
            return error.message;
        }
        return 'An unexpected error occurred. Please try again.';
    }
}

// Wrapper para componentes
function withErrorBoundary(component, container) {
    const boundary = new ErrorBoundary(container);
    try {
        return component.render();
    } catch (error) {
        boundary.catchError(error, error.stack);
        return null;
    }
}
```

#### Manejo de Errores en APIs

```javascript
// Cliente API con manejo robusto de errores
class ResilientApiClient {
    constructor() {
        this.errorHandler = new ErrorHandler();
        this.retryConfig = { maxRetries: 3, delay: 1000 };
    }
    
    async request(url, options = {}) {
        try {
            const response = await fetch(url, options);
            
            if (!response.ok) {
                const error = await this.parseError(response);
                throw this.mapHttpError(error, response.status);
            }
            
            return await response.json();
            
        } catch (error) {
            if (this.isRetryable(error)) {
                return this.retryRequest(url, options);
            }
            
            this.errorHandler.handle(error);
            throw error;
        }
    }
    
    parseError(response) {
        try {
            return response.json();
        } catch {
            return { message: response.statusText };
        }
    }
    
    mapHttpError(error, status) {
        switch (status) {
            case 400:
                return new ValidationError(error.message);
            case 401:
                return new AuthenticationError('Authentication required');
            case 403:
                return new AuthorizationError('Insufficient permissions');
            case 404:
                return new NotFoundError(error.message);
            case 500:
            case 502:
            case 503:
                return new ServiceError('Service temporarily unavailable');
            default:
                return new ApiError(error.message);
        }
    }
    
    isRetryable(error) {
        return error instanceof NetworkError || 
               error instanceof ServiceError;
    }
    
    async retryRequest(url, options, attempt = 1) {
        if (attempt > this.retryConfig.maxRetries) {
            throw new MaxRetriesExceededError();
        }
        
        await this.delay(this.retryConfig.delay * attempt);
        
        try {
            return await this.request(url, options);
        } catch (error) {
            return this.retryRequest(url, options, attempt + 1);
        }
    }
}
```

#### Clases de Error Personalizadas

```javascript
// Jerarquía de errores
class BlockTicsError extends Error {
    constructor(message, code, cause = null) {
        super(message);
        this.name = this.constructor.name;
        this.code = code;
        this.cause = cause;
        Error.captureStackTrace(this, this.constructor);
    }
}

class ValidationError extends BlockTicsError {
    constructor(message, field = null) {
        super(message, 'VALIDATION_ERROR');
        this.field = field;
    }
}

class NetworkError extends BlockTicsError {
    constructor(message = 'Network error') {
        super(message, 'NETWORK_ERROR');
    }
}

class ServiceError extends BlockTicsError {
    constructor(message = 'Service error') {
        super(message, 'SERVICE_ERROR');
    }
}

class AuthenticationError extends BlockTicsError {
    constructor(message = 'Authentication required') {
        super(message, 'AUTHENTICATION_ERROR');
    }
}

class AuthorizationError extends BlockTicsError {
    constructor(message = 'Insufficient permissions') {
        super(message, 'AUTHORIZATION_ERROR');
    }
}
```

### 2. API Layer (Java/Spring Boot)

#### Global Exception Handler

```java
@RestControllerAdvice
public class GlobalExceptionHandler {
    
    @Autowired
    private ErrorLogger errorLogger;
    
    @ExceptionHandler(ValidationException.class)
    public ResponseEntity<ErrorResponse> handleValidationException(
            ValidationException ex) {
        errorLogger.log(ex);
        
        ErrorResponse error = ErrorResponse.builder()
            .code("VALIDATION_ERROR")
            .message(ex.getMessage())
            .field(ex.getField())
            .timestamp(LocalDateTime.now())
            .build();
        
        return ResponseEntity.badRequest().body(error);
    }
    
    @ExceptionHandler(EntityNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleEntityNotFound(
            EntityNotFoundException ex) {
        errorLogger.log(ex);
        
        ErrorResponse error = ErrorResponse.builder()
            .code("NOT_FOUND")
            .message(ex.getMessage())
            .timestamp(LocalDateTime.now())
            .build();
        
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error);
    }
    
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ErrorResponse> handleBusinessException(
            BusinessException ex) {
        errorLogger.log(ex);
        
        ErrorResponse error = ErrorResponse.builder()
            .code(ex.getCode())
            .message(ex.getMessage())
            .timestamp(LocalDateTime.now())
            .build();
        
        return ResponseEntity.status(HttpStatus.CONFLICT).body(error);
    }
    
    @ExceptionHandler(DatabaseException.class)
    public ResponseEntity<ErrorResponse> handleDatabaseException(
            DatabaseException ex) {
        errorLogger.log(ex);
        
        // No exponer detalles internos
        ErrorResponse error = ErrorResponse.builder()
            .code("DATABASE_ERROR")
            .message("Database operation failed")
            .timestamp(LocalDateTime.now())
            .build();
        
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
    }
    
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleGenericException(
            Exception ex) {
        errorLogger.log(ex);
        
        // No exponer detalles internos en producción
        ErrorResponse error = ErrorResponse.builder()
            .code("INTERNAL_ERROR")
            .message("An unexpected error occurred")
            .timestamp(LocalDateTime.now())
            .build();
        
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
    }
}
```

#### Excepciones Personalizadas

```java
// Jerarquía de excepciones
public class BlockTicsException extends RuntimeException {
    private final String code;
    
    public BlockTicsException(String code, String message) {
        super(message);
        this.code = code;
    }
    
    public BlockTicsException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }
    
    public String getCode() {
        return code;
    }
}

public class ValidationException extends BlockTicsException {
    private final String field;
    
    public ValidationException(String field, String message) {
        super("VALIDATION_ERROR", message);
        this.field = field;
    }
    
    public String getField() {
        return field;
    }
}

public class BusinessException extends BlockTicsException {
    public BusinessException(String code, String message) {
        super(code, message);
    }
}

public class EntityNotFoundException extends BlockTicsException {
    public EntityNotFoundException(String entityType, UUID id) {
        super("NOT_FOUND", 
            String.format("%s with id %s not found", entityType, id));
    }
}

public class DatabaseException extends BlockTicsException {
    public DatabaseException(String message, Throwable cause) {
        super("DATABASE_ERROR", message, cause);
    }
}
```

#### Validación en API Layer

```java
@RestController
@RequestMapping("/api/v1/content")
public class ContentController {
    
    @Autowired
    private ContentService contentService;
    
    @PostMapping
    public ResponseEntity<ContentDTO> createContent(
            @Valid @RequestBody ContentDTO dto,
            BindingResult bindingResult) {
        
        // Validación de Spring (Bean Validation)
        if (bindingResult.hasErrors()) {
            throw new ValidationException(
                bindingResult.getFieldErrors().get(0).getField(),
                bindingResult.getFieldErrors().get(0).getDefaultMessage()
            );
        }
        
        // Validación de negocio adicional
        contentService.validateBusinessRules(dto);
        
        ContentDTO created = contentService.create(dto);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }
}
```

### 3. Business Logic Layer

#### Manejo de Errores en Services

```java
@Service
public class ContentService {
    
    @Autowired
    private ContentRepository repository;
    
    @Autowired
    private ContentValidator validator;
    
    @Transactional
    public Content create(ContentDTO dto) {
        try {
            // Validación de negocio
            validator.validateBusinessRules(dto);
            
            // Validación de datos
            validator.validateData(dto);
            
            // Crear entidad
            Content content = toEntity(dto);
            
            // Guardar con manejo de errores
            return saveContentSafely(content);
            
        } catch (ValidationException e) {
            // Re-lanzar excepciones de validación
            throw e;
        } catch (Exception e) {
            // Manejar errores inesperados
            throw new BusinessException("CONTENT_CREATION_FAILED", 
                "Failed to create content", e);
        }
    }
    
    private Content saveContentSafely(Content content) {
        try {
            return repository.save(content);
        } catch (DataIntegrityViolationException e) {
            // Violación de constraint
            throw new BusinessException("DUPLICATE_CONTENT", 
                "Content with same title already exists", e);
        } catch (Exception e) {
            // Otro error de base de datos
            throw new DatabaseException("Failed to save content", e);
        }
    }
}
```

#### Validación de Negocio

```java
@Service
public class ContentValidator {
    
    public void validateBusinessRules(ContentDTO dto) {
        // Validar reglas de negocio
        if (isDuplicateTitle(dto.getTitle())) {
            throw new BusinessException("DUPLICATE_TITLE", 
                "Title already exists");
        }
        
        if (containsProhibitedWords(dto.getBody())) {
            throw new BusinessException("PROHIBITED_CONTENT", 
                "Content contains prohibited words");
        }
        
        if (isContentTooLong(dto.getBody())) {
            throw new BusinessException("CONTENT_TOO_LONG", 
                "Content exceeds maximum length");
        }
    }
    
    public void validateData(ContentDTO dto) {
        if (dto.getTitle() == null || dto.getTitle().trim().isEmpty()) {
            throw new ValidationException("title", "Title is required");
        }
        
        if (dto.getTitle().length() < 3) {
            throw new ValidationException("title", 
                "Title must be at least 3 characters");
        }
        
        if (dto.getBody() == null || dto.getBody().trim().isEmpty()) {
            throw new ValidationException("body", "Body is required");
        }
    }
}
```

### 4. Data Access Layer

#### Manejo de Errores en Repository

```java
@Repository
public class ContentRepository {
    
    @Autowired
    private JdbcTemplate jdbcTemplate;
    
    public Optional<Content> findById(UUID id) {
        try {
            return jdbcTemplate.query(
                "SELECT * FROM contents WHERE id = ?",
                new Object[]{id},
                contentRowMapper()
            ).stream().findFirst();
        } catch (DataAccessException e) {
            // Log error pero no exponer detalles
            log.error("Error finding content by id: " + id, e);
            throw new DatabaseException("Failed to find content", e);
        }
    }
    
    @Transactional
    public Content save(Content content) {
        try {
            if (content.getId() == null) {
                return insert(content);
            } else {
                return update(content);
            }
        } catch (DataIntegrityViolationException e) {
            // Manejar constraints específicos
            if (e.getMessage().contains("unique_title")) {
                throw new BusinessException("DUPLICATE_TITLE", 
                    "Title already exists", e);
            }
            throw new DatabaseException("Failed to save content", e);
        } catch (DataAccessException e) {
            throw new DatabaseException("Database operation failed", e);
        }
    }
    
    private Content insert(Content content) {
        // Insertar con manejo de errores
        try {
            UUID id = UUID.randomUUID();
            jdbcTemplate.update(
                "INSERT INTO contents (id, title, body, ...) VALUES (?, ?, ?, ...)",
                id, content.getTitle(), content.getBody(), ...
            );
            content.setId(id);
            return content;
        } catch (Exception e) {
            throw new DatabaseException("Failed to insert content", e);
        }
    }
}
```

#### Transacciones y Rollback

```java
@Service
public class ContentService {
    
    @Transactional(rollbackFor = Exception.class)
    public Content createWithRelations(ContentDTO dto, List<UUID> tagIds) {
        try {
            // Crear contenido
            Content content = create(dto);
            
            // Crear relaciones (puede fallar)
            createRelations(content.getId(), tagIds);
            
            return content;
            
        } catch (Exception e) {
            // Rollback automático por @Transactional
            log.error("Failed to create content with relations", e);
            throw new BusinessException("CONTENT_CREATION_FAILED", 
                "Failed to create content", e);
        }
    }
}
```

### Estrategia de Validación Multi-Capa

```
Frontend Validation (UX)
  ↓
API Layer Validation (Security)
  ↓
Business Logic Validation (Business Rules)
  ↓
Data Access Validation (Data Integrity)
  ↓
Database Constraints (Last Defense)
```

## Consecuencias

### Positivas
- **Robustez**: Sistema robusto ante errores
- **Seguridad**: Errores no exponen detalles sensibles
- **UX**: Mensajes de error claros para usuarios
- **Debugging**: Logs detallados para debugging

### Negativas
- **Complejidad**: Más código para manejo de errores
- **Mantenimiento**: Más código a mantener

### Mitigaciones
- Jerarquía clara de excepciones
- Reutilización de handlers
- Documentación clara
- Tests comprehensivos

## Implementación

### Herramientas

**Backend:**
- **Spring Boot Exception Handling**: @RestControllerAdvice
- **Bean Validation**: JSR-303
- **Custom Exceptions**: Jerarquía propia

**Frontend:**
- **Error Boundaries**: Para componentes
- **Custom Error Classes**: Jerarquía propia
- **Error Handler Service**: Servicio centralizado

## Notas

- Cada capa debe manejar sus propios errores
- No exponer detalles internos en producción
- Logs detallados para debugging
- Mensajes de error claros para usuarios
- Tests de manejo de errores

