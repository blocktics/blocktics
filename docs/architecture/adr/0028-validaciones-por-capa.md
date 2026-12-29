# ADR-0028: Validaciones en Cada Capa para Evitar Errores

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita validaciones en cada capa para evitar errores no controlados. Cada capa debe validar sus propios datos antes de pasar a la siguiente capa.

Requisitos:
- Validaciones en cada capa
- Evitar errores no controlados
- Validación temprana para mejor UX
- Validación en backend para seguridad
- Validación en base de datos como última línea

## Decisión

Implementar **sistema de validación multi-capa** donde cada capa valida sus propios datos antes de pasar a la siguiente.

### Estrategia de Validación Multi-Capa

```
┌─────────────────────────────────────┐
│   Frontend Layer                     │
│   - Client-side Validation           │
│   - Immediate Feedback               │
│   - UX Optimization                  │
└──────────────┬──────────────────────┘
               │
               ▼
┌─────────────────────────────────────┐
│   API Layer                          │
│   - Input Validation                 │
│   - Request Validation               │
│   - Security Validation               │
└──────────────┬──────────────────────┘
               │
               ▼
┌─────────────────────────────────────┐
│   Business Logic Layer               │
│   - Business Rules Validation        │
│   - Data Integrity Validation        │
│   - Workflow Validation               │
└──────────────┬──────────────────────┘
               │
               ▼
┌─────────────────────────────────────┐
│   Data Access Layer                  │
│   - Data Type Validation             │
│   - Constraint Validation            │
│   - Pre-save Validation              │
└──────────────┬──────────────────────┘
               │
               ▼
┌─────────────────────────────────────┐
│   Database Layer                     │
│   - Database Constraints             │
│   - Unique Constraints               │
│   - Check Constraints                │
└─────────────────────────────────────┘
```

### 1. Frontend Layer (JavaScript)

#### Validación de Formularios

```javascript
// Validador de formularios
class FormValidator {
    constructor(form) {
        this.form = form;
        this.rules = new Map();
        this.errors = [];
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
                if (!this.checkRule(rule, value)) {
                    this.errors.push({ field, message });
                    this.showError(field, message);
                }
            }
        }
        
        return this.errors.length === 0;
    }
    
    checkRule(rule, value) {
        if (typeof rule === 'function') {
            return rule(value);
        }
        
        // Reglas predefinidas
        switch (rule) {
            case 'required':
                return value != null && value.trim() !== '';
            case 'email':
                return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value);
            case 'minLength':
                return value.length >= rule.min;
            case 'maxLength':
                return value.length <= rule.max;
            default:
                return true;
        }
    }
    
    showError(field, message) {
        const errorElement = document.getElementById(`${field}-error`);
        if (errorElement) {
            errorElement.textContent = message;
            errorElement.classList.add('error');
        }
    }
    
    clearErrors() {
        this.errors.forEach(({ field }) => {
            const errorElement = document.getElementById(`${field}-error`);
            if (errorElement) {
                errorElement.textContent = '';
                errorElement.classList.remove('error');
            }
        });
        this.errors = [];
    }
}

// Uso
const validator = new FormValidator(form);
validator.addRule('title', 'required', 'Title is required');
validator.addRule('title', (v) => v.length >= 3, 'Title must be at least 3 characters');
validator.addRule('email', 'email', 'Invalid email format');

if (validator.validate()) {
    // Enviar formulario
}
```

#### Validación en Tiempo Real

```javascript
// Validación en tiempo real mientras el usuario escribe
class RealtimeValidator {
    constructor(field, validator) {
        this.field = field;
        this.validator = validator;
        this.setupListeners();
    }
    
    setupListeners() {
        this.field.addEventListener('input', () => {
            this.validate();
        });
        
        this.field.addEventListener('blur', () => {
            this.validate();
        });
    }
    
    validate() {
        const value = this.field.value;
        const result = this.validator.validate(value);
        
        if (result.isValid) {
            this.showSuccess();
        } else {
            this.showError(result.message);
        }
        
        return result.isValid;
    }
    
    showError(message) {
        this.field.classList.add('error');
        this.field.classList.remove('success');
        this.showMessage(message, 'error');
    }
    
    showSuccess() {
        this.field.classList.remove('error');
        this.field.classList.add('success');
        this.clearMessage();
    }
}
```

### 2. API Layer (Java/Spring Boot)

#### Validación con Bean Validation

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
    
    // Getters y setters
}
```

#### Validación en Controller

```java
@RestController
@RequestMapping("/api/v1/content")
public class ContentController {
    
    @PostMapping
    public ResponseEntity<ContentDTO> createContent(
            @Valid @RequestBody ContentDTO dto,
            BindingResult bindingResult) {
        
        // Validación de Spring (Bean Validation)
        if (bindingResult.hasErrors()) {
            List<ValidationError> errors = bindingResult.getFieldErrors().stream()
                .map(error -> new ValidationError(
                    error.getField(),
                    error.getDefaultMessage()
                ))
                .collect(Collectors.toList());
            
            throw new ValidationException("Validation failed", errors);
        }
        
        // Validación adicional de seguridad
        validateSecurity(dto);
        
        ContentDTO created = contentService.create(dto);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }
    
    private void validateSecurity(ContentDTO dto) {
        // Validación de seguridad
        if (containsXSS(dto.getTitle()) || containsXSS(dto.getBody())) {
            throw new SecurityException("Content contains potentially dangerous content");
        }
        
        if (isContentTooLarge(dto.getBody())) {
            throw new ValidationException("body", "Content exceeds maximum size");
        }
    }
}
```

#### Validación Custom

```java
// Validador custom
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
        if (title == null) {
            return true; // Dejar @NotNull manejar nulls
        }
        return !contentRepository.existsByTitle(title);
    }
}
```

### 3. Business Logic Layer

#### Validación de Reglas de Negocio

```java
@Service
public class ContentValidator {
    
    public void validateBusinessRules(ContentDTO dto) {
        // Validar reglas de negocio
        validateDuplicateTitle(dto.getTitle());
        validateProhibitedContent(dto.getBody());
        validateContentLength(dto.getBody());
        validatePublishDate(dto.getPublishDate());
    }
    
    private void validateDuplicateTitle(String title) {
        if (contentRepository.existsByTitle(title)) {
            throw new BusinessException("DUPLICATE_TITLE", 
                "Title already exists");
        }
    }
    
    private void validateProhibitedContent(String body) {
        List<String> prohibitedWords = getProhibitedWords();
        for (String word : prohibitedWords) {
            if (body.toLowerCase().contains(word.toLowerCase())) {
                throw new BusinessException("PROHIBITED_CONTENT", 
                    "Content contains prohibited words");
            }
        }
    }
    
    private void validateContentLength(String body) {
        if (body.length() > MAX_CONTENT_LENGTH) {
            throw new BusinessException("CONTENT_TOO_LONG", 
                "Content exceeds maximum length of " + MAX_CONTENT_LENGTH);
        }
    }
    
    private void validatePublishDate(LocalDate publishDate) {
        if (publishDate != null && publishDate.isAfter(LocalDate.now())) {
            throw new BusinessException("INVALID_PUBLISH_DATE", 
                "Publish date cannot be in the future");
        }
    }
}
```

### 4. Data Access Layer

#### Pre-save Validation

```java
@Repository
public class ContentRepository {
    
    @Autowired
    private JdbcTemplate jdbcTemplate;
    
    @Transactional
    public Content save(Content content) {
        // Validación pre-save
        validateBeforeSave(content);
        
        try {
            if (content.getId() == null) {
                return insert(content);
            } else {
                return update(content);
            }
        } catch (DataIntegrityViolationException e) {
            // Manejar constraints de base de datos
            handleConstraintViolation(e);
        }
    }
    
    private void validateBeforeSave(Content content) {
        // Validar tipos de datos
        if (content.getTitle() == null || content.getTitle().trim().isEmpty()) {
            throw new ValidationException("title", "Title cannot be null or empty");
        }
        
        if (content.getTitle().length() > 255) {
            throw new ValidationException("title", 
                "Title exceeds maximum length of 255");
        }
        
        if (content.getBody() == null || content.getBody().trim().isEmpty()) {
            throw new ValidationException("body", "Body cannot be null or empty");
        }
        
        // Validar formato de datos
        if (content.getCreatedAt() == null) {
            content.setCreatedAt(LocalDateTime.now());
        }
        
        if (content.getUpdatedAt() == null) {
            content.setUpdatedAt(LocalDateTime.now());
        }
    }
    
    private void handleConstraintViolation(DataIntegrityViolationException e) {
        String message = e.getMessage();
        
        if (message.contains("unique_title")) {
            throw new BusinessException("DUPLICATE_TITLE", 
                "Title already exists", e);
        }
        
        if (message.contains("foreign_key")) {
            throw new BusinessException("INVALID_REFERENCE", 
                "Invalid reference to related entity", e);
        }
        
        throw new DatabaseException("Database constraint violation", e);
    }
}
```

### 5. Database Layer

#### Constraints de Base de Datos

```sql
-- Constraints como última línea de defensa
CREATE TABLE contents (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    title VARCHAR(255) NOT NULL CHECK (LENGTH(title) >= 3),
    body TEXT NOT NULL CHECK (LENGTH(body) >= 10),
    author_email VARCHAR(255) CHECK (author_email ~* '^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$'),
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    CONSTRAINT unique_title UNIQUE (title),
    CONSTRAINT check_title_length CHECK (LENGTH(title) >= 3 AND LENGTH(title) <= 255),
    CONSTRAINT check_body_length CHECK (LENGTH(body) >= 10 AND LENGTH(body) <= 10000)
);
```

### Estrategia de Validación

#### Prioridad de Validación

1. **Frontend**: Validación temprana para mejor UX
2. **API Layer**: Validación de seguridad y formato
3. **Business Logic**: Validación de reglas de negocio
4. **Data Access**: Validación de integridad de datos
5. **Database**: Constraints como última línea

#### Principios

- **Fail Fast**: Validar temprano para detectar errores rápido
- **Defense in Depth**: Múltiples capas de validación
- **Clear Messages**: Mensajes de error claros y accionables
- **No Trust**: No confiar en validaciones de capas anteriores

## Consecuencias

### Positivas
- **Robustez**: Sistema robusto ante datos inválidos
- **UX**: Validación temprana mejora UX
- **Seguridad**: Validación en backend previene ataques
- **Integridad**: Datos válidos garantizados

### Negativas
- **Redundancia**: Algunas validaciones pueden ser redundantes
- **Mantenimiento**: Más código de validación

### Mitigaciones
- Compartir reglas de validación cuando sea posible
- Documentar qué valida cada capa
- Tests comprehensivos de validación

## Implementación

### Herramientas

**Backend:**
- **Bean Validation (JSR-303)**: Para validaciones básicas
- **Custom Validators**: Para validaciones específicas
- **Database Constraints**: Para última línea

**Frontend:**
- **Custom Validators**: Para validaciones de formularios
- **Realtime Validation**: Para feedback inmediato

## Notas

- Cada capa debe validar independientemente
- No confiar solo en validaciones de frontend
- Database constraints son última línea de defensa
- Mensajes de error deben ser claros y accionables

