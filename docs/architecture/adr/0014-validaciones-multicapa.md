# ADR-0014: Validaciones Multi-Capa y Depuración de Datos

## Estado

Aceptado

## Fecha

2024

## Contexto

Necesitamos asegurar que los datos que llegan a la capa de persistencia estén lo más depurados posible para evitar fallos. Esto requiere validaciones tanto en frontend como en backend, con manejo de errores robusto en JavaScript. El objetivo es prevenir errores antes de que lleguen a la base de datos.

Requisitos:
- Validaciones en frontend (JavaScript)
- Validaciones en backend (Java)
- Código JavaScript que contemple fallos
- Datos depurados antes de persistencia
- Manejo de errores robusto

## Decisión

Implementar un **sistema de validaciones multi-capa** con validaciones en frontend, backend, y una capa final de depuración antes de persistencia.

### Estrategia de Validaciones

```
┌─────────────────────────────────────┐
│   Frontend (JavaScript)              │
│   - Validación de formularios        │
│   - Validación de UI                 │
│   - Sanitización básica              │
└──────────────┬──────────────────────┘
               │ HTTP Request
               ▼
┌─────────────────────────────────────┐
│   API Layer (Spring Boot)            │
│   - Validación de entrada            │
│   - Sanitización                     │
│   - Rate limiting                    │
└──────────────┬──────────────────────┘
               │
               ▼
┌─────────────────────────────────────┐
│   Business Logic Layer               │
│   - Reglas de negocio                │
│   - Validación de negocio            │
└──────────────┬──────────────────────┘
               │
               ▼
┌─────────────────────────────────────┐
│   Data Access Layer                  │
│   - Depuración final                │
│   - Validación de constraints        │
└──────────────┬──────────────────────┘
               │
               ▼
┌─────────────────────────────────────┐
│   Persistence Layer                  │
│   - Database constraints             │
│   - Datos validados y depurados      │
└─────────────────────────────────────┘
```

### 1. Validaciones en Frontend (JavaScript)

**Validación de Formularios:**
```javascript
// validator.js
class FormValidator {
    constructor(form) {
        this.form = form;
        this.errors = [];
        this.rules = new Map();
    }
    
    addRule(field, rule, message) {
        if (!this.rules.has(field)) {
            this.rules.set(field, []);
        }
        this.rules.get(field).push({ rule, message });
    }
    
    validate() {
        this.errors = [];
        const formData = new FormData(this.form);
        
        for (const [field, rules] of this.rules) {
            const value = formData.get(field);
            
            for (const { rule, message } of rules) {
                if (!rule(value)) {
                    this.errors.push({ field, message });
                    this.showError(field, message);
                }
            }
        }
        
        return this.errors.length === 0;
    }
    
    showError(field, message) {
        const errorElement = document.getElementById(`${field}-error`);
        if (errorElement) {
            errorElement.textContent = message;
            errorElement.classList.add('error');
        }
    }
}

// Uso
const validator = new FormValidator(form);
validator.addRule('title', (v) => v && v.length >= 3, 'Title must be at least 3 characters');
validator.addRule('email', (v) => /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(v), 'Invalid email');
```

**Sanitización en Frontend:**
```javascript
// sanitizer.js
class Sanitizer {
    static sanitizeString(value) {
        if (typeof value !== 'string') return '';
        return value.trim().replace(/[<>]/g, '');
    }
    
    static sanitizeHTML(value) {
        const div = document.createElement('div');
        div.textContent = value;
        return div.innerHTML;
    }
    
    static sanitizeNumber(value) {
        const num = parseFloat(value);
        return isNaN(num) ? null : num;
    }
}
```

**Manejo de Errores en JavaScript:**
```javascript
// error-handler.js
class ErrorHandler {
    constructor() {
        this.errorHandlers = new Map();
    }
    
    registerErrorHandler(errorType, handler) {
        this.errorHandlers.set(errorType, handler);
    }
    
    handle(error) {
        console.error('Error:', error);
        
        // Try to handle specific error type
        const handler = this.errorHandlers.get(error.constructor.name);
        if (handler) {
            return handler(error);
        }
        
        // Default error handling
        this.showUserFriendlyError(error);
    }
    
    showUserFriendlyError(error) {
        // Show user-friendly error message
        const errorElement = document.createElement('div');
        errorElement.className = 'error-message';
        errorElement.textContent = this.getErrorMessage(error);
        document.body.appendChild(errorElement);
        
        setTimeout(() => {
            errorElement.remove();
        }, 5000);
    }
    
    getErrorMessage(error) {
        if (error instanceof NetworkError) {
            return 'Network error. Please check your connection.';
        }
        if (error instanceof ValidationError) {
            return error.message;
        }
        return 'An unexpected error occurred. Please try again.';
    }
}

// Uso
try {
    await apiCall();
} catch (error) {
    errorHandler.handle(error);
}
```

### 2. Validaciones en Backend (Java/Spring Boot)

**Bean Validation (JSR-303):**
```java
// DTO con validaciones
public class ContentDTO {
    @NotNull(message = "Title is required")
    @Size(min = 3, max = 255, message = "Title must be between 3 and 255 characters")
    private String title;
    
    @NotNull(message = "Body is required")
    @Size(min = 10, message = "Body must be at least 10 characters")
    private String body;
    
    @Email(message = "Email must be valid")
    private String authorEmail;
    
    @Past(message = "Date must be in the past")
    private LocalDate publishDate;
}
```

**Controller con Validación:**
```java
@RestController
@RequestMapping("/api/v1/content")
public class ContentController {
    
    @PostMapping
    public ResponseEntity<ContentDTO> createContent(
            @Valid @RequestBody ContentDTO contentDTO,
            BindingResult bindingResult) {
        
        if (bindingResult.hasErrors()) {
            return ResponseEntity.badRequest()
                .body(createErrorResponse(bindingResult));
        }
        
        // Sanitizar datos
        ContentDTO sanitized = sanitize(contentDTO);
        
        // Procesar
        ContentDTO created = contentService.create(sanitized);
        return ResponseEntity.ok(created);
    }
}
```

**Validación Custom:**
```java
// Custom validator
@Target({ElementType.FIELD})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = UniqueTitleValidator.class)
public @interface UniqueTitle {
    String message() default "Title already exists";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};
}

public class UniqueTitleValidator implements ConstraintValidator<UniqueTitle, String> {
    @Autowired
    private ContentRepository contentRepository;
    
    @Override
    public boolean isValid(String title, ConstraintValidatorContext context) {
        return !contentRepository.existsByTitle(title);
    }
}
```

**Sanitización en Backend:**
```java
// sanitizer-service.java
@Service
public class SanitizerService {
    
    public ContentDTO sanitize(ContentDTO dto) {
        ContentDTO sanitized = new ContentDTO();
        sanitized.setTitle(sanitizeString(dto.getTitle()));
        sanitized.setBody(sanitizeHTML(dto.getBody()));
        sanitized.setAuthorEmail(sanitizeEmail(dto.getAuthorEmail()));
        return sanitized;
    }
    
    private String sanitizeString(String input) {
        if (input == null) return null;
        return input.trim()
            .replaceAll("[<>]", "")
            .replaceAll("\\s+", " ");
    }
    
    private String sanitizeHTML(String input) {
        if (input == null) return null;
        // Usar librería como OWASP Java HTML Sanitizer
        return Jsoup.clean(input, Whitelist.basic());
    }
    
    private String sanitizeEmail(String email) {
        if (email == null) return null;
        return email.trim().toLowerCase();
    }
}
```

### 3. Validaciones en Business Logic Layer

**Business Rules:**
```java
@Service
public class ContentService {
    
    public Content create(ContentDTO dto) {
        // Validaciones de negocio
        validateBusinessRules(dto);
        
        // Depuración adicional
        Content content = new Content();
        content.setTitle(depurateTitle(dto.getTitle()));
        content.setBody(depurateBody(dto.getBody()));
        
        return contentRepository.save(content);
    }
    
    private void validateBusinessRules(ContentDTO dto) {
        // Reglas de negocio específicas
        if (isDuplicateTitle(dto.getTitle())) {
            throw new BusinessException("Title already exists");
        }
        
        if (containsProhibitedWords(dto.getBody())) {
            throw new BusinessException("Content contains prohibited words");
        }
    }
    
    private String depurateTitle(String title) {
        // Depuración específica de título
        return title.trim()
            .substring(0, Math.min(255, title.length()))
            .replaceAll("[^a-zA-Z0-9\\s-]", "");
    }
    
    private String depurateBody(String body) {
        // Depuración específica de body
        return body.trim()
            .replaceAll("\\s+", " ")
            .replaceAll("\r\n", "\n");
    }
}
```

### 4. Depuración Final en Data Access Layer

**Repository con Validación:**
```java
@Repository
public class ContentRepository {
    
    @Autowired
    private JdbcTemplate jdbcTemplate;
    
    public Content save(Content content) {
        // Depuración final antes de persistir
        Content sanitized = finalSanitization(content);
        
        // Validar constraints
        validateConstraints(sanitized);
        
        // Persistir
        return jdbcTemplate.update(
            "INSERT INTO content (title, body, ...) VALUES (?, ?, ...)",
            sanitized.getTitle(),
            sanitized.getBody(),
            ...
        );
    }
    
    private Content finalSanitization(Content content) {
        // Última pasada de depuración
        content.setTitle(content.getTitle().trim());
        content.setBody(content.getBody().trim());
        
        // Normalizar formatos
        content.setCreatedAt(LocalDateTime.now());
        content.setUpdatedAt(LocalDateTime.now());
        
        return content;
    }
    
    private void validateConstraints(Content content) {
        // Validar constraints de base de datos
        if (content.getTitle().length() > 255) {
            throw new DataException("Title exceeds maximum length");
        }
        
        if (content.getBody().length() > 10000) {
            throw new DataException("Body exceeds maximum length");
        }
    }
}
```

### 5. Constraints de Base de Datos

**Database Constraints:**
```sql
CREATE TABLE content (
    id UUID PRIMARY KEY,
    title VARCHAR(255) NOT NULL CHECK (LENGTH(title) >= 3),
    body TEXT NOT NULL CHECK (LENGTH(body) >= 10),
    author_email VARCHAR(255) CHECK (author_email ~* '^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$'),
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    CONSTRAINT unique_title UNIQUE (title)
);
```

### Manejo de Errores en JavaScript

**Error Classes:**
```javascript
// errors.js
class AppError extends Error {
    constructor(message, code) {
        super(message);
        this.name = this.constructor.name;
        this.code = code;
        Error.captureStackTrace(this, this.constructor);
    }
}

class ValidationError extends AppError {
    constructor(message, field) {
        super(message, 'VALIDATION_ERROR');
        this.field = field;
    }
}

class NetworkError extends AppError {
    constructor(message) {
        super(message, 'NETWORK_ERROR');
    }
}

class APIError extends AppError {
    constructor(message, statusCode) {
        super(message, 'API_ERROR');
        this.statusCode = statusCode;
    }
}
```

**Try-Catch en Operaciones Críticas:**
```javascript
// api-client.js
class APIClient {
    async createContent(contentData) {
        try {
            // Validar antes de enviar
            this.validateContent(contentData);
            
            // Sanitizar
            const sanitized = this.sanitizeContent(contentData);
            
            // Enviar
            const response = await fetch('/api/v1/content', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify(sanitized)
            });
            
            if (!response.ok) {
                throw new APIError('Failed to create content', response.status);
            }
            
            return await response.json();
        } catch (error) {
            if (error instanceof ValidationError) {
                // Manejar error de validación
                this.handleValidationError(error);
            } else if (error instanceof NetworkError) {
                // Manejar error de red
                this.handleNetworkError(error);
            } else {
                // Manejar error genérico
                this.handleGenericError(error);
            }
            throw error;
        }
    }
}
```

## Consecuencias

### Positivas
- **Seguridad**: Datos validados y sanitizados en múltiples capas
- **Robustez**: Menos errores en base de datos
- **UX**: Feedback inmediato al usuario en frontend
- **Confianza**: Datos depurados antes de persistencia
- **Mantenibilidad**: Validaciones claras y organizadas

### Negativas
- **Código duplicado**: Algunas validaciones en frontend y backend
- **Complejidad**: Más código de validación
- **Performance**: Múltiples pasadas de validación

### Mitigaciones
- Compartir reglas de validación cuando sea posible
- Validaciones en frontend para UX, backend para seguridad
- Optimizar validaciones para performance
- Documentar reglas de validación claramente

## Implementación

### Librerías

**Backend:**
- **Bean Validation (JSR-303)**: Para validaciones básicas
- **OWASP Java HTML Sanitizer**: Para sanitización HTML
- **Hibernate Validator**: Implementación de Bean Validation

**Frontend:**
- **Validator.js**: Para validaciones de formularios
- **DOMPurify**: Para sanitización HTML
- **Error handling**: Custom error classes

## Notas

- Validaciones en frontend son para UX, en backend son para seguridad
- Nunca confiar solo en validaciones de frontend
- Validaciones de base de datos son última línea de defensa
- Documentar todas las reglas de validación
- Mantener sincronizadas validaciones de frontend y backend

