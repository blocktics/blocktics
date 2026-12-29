# ADR-0026: Principios de Código Limpio y Legible

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita código que sea legible, escalable y lo más corto posible sin afectar la legibilidad. El código debe ser fácil de entender, mantener y extender.

Requisitos:
- Código legible y claro
- Escalable y mantenible
- Lo más corto posible sin afectar legibilidad
- Fácil de entender para nuevos desarrolladores
- Estándares de código consistentes

## Decisión

Implementar **principios de código limpio** con énfasis en legibilidad, escalabilidad y concisión sin sacrificar claridad.

### Principios de Código Limpio

#### 1. Legibilidad

**Nombres Descriptivos:**
```java
// ✅ Bueno
public Content getPublishedContentByPage(UUID pageId) {
    return contentRepository.findByPageIdAndStatus(pageId, "PUBLISHED");
}

// ❌ Malo
public Content get(UUID id) {
    return repo.find(id);
}
```

**Funciones Pequeñas:**
```java
// ✅ Bueno - Función pequeña y enfocada
public void publishContent(UUID contentId) {
    Content content = getContent(contentId);
    validateContent(content);
    content.setPublished(true);
    content.setPublishedAt(LocalDateTime.now());
    saveContent(content);
}

// ❌ Malo - Función grande con múltiples responsabilidades
public void processContent(UUID id) {
    // ... 50 líneas de código mezclando validación, lógica de negocio, persistencia
}
```

**Comentarios Útiles:**
```java
// ✅ Bueno - Comentario explica el "por qué"
// Usar stale cache si servicio está caído para mantener disponibilidad
if (serviceUnavailable) {
    return getStaleContent(id);
}

// ❌ Malo - Comentario obvio
// Obtener contenido
Content content = getContent(id);
```

#### 2. Escalabilidad

**Modularidad:**
```java
// ✅ Bueno - Código modular
@Service
public class ContentService {
    private final ContentRepository repository;
    private final ContentValidator validator;
    private final ContentCache cache;
    
    public Content create(ContentDTO dto) {
        validator.validate(dto);
        Content content = mapper.toEntity(dto);
        return cache.put(repository.save(content));
    }
}

// ❌ Malo - Todo en una clase
@Service
public class ContentService {
    // ... 1000 líneas de código mezclando todo
}
```

**Interfaces Claras:**
```java
// ✅ Bueno - Interface clara
public interface ContentRepository {
    Optional<Content> findById(UUID id);
    List<Content> findByPageId(UUID pageId);
    Content save(Content content);
}

// ❌ Malo - Interface confusa
public interface ContentRepository {
    Object find(Object id); // ¿Qué retorna?
    List<?> find(Object... params); // ¿Qué parámetros?
}
```

#### 3. Concisión sin Comprometer Legibilidad

**Código Conciso:**
```java
// ✅ Bueno - Conciso pero legible
public Optional<Content> getContent(UUID id) {
    return contentRepository.findById(id)
        .filter(Content::isPublished)
        .map(this::enrichWithMetadata);
}

// ❌ Malo - Demasiado verboso
public Optional<Content> getContent(UUID id) {
    Optional<Content> contentOptional = contentRepository.findById(id);
    if (contentOptional.isPresent()) {
        Content content = contentOptional.get();
        if (content.isPublished()) {
            Content enrichedContent = enrichWithMetadata(content);
            return Optional.of(enrichedContent);
        }
    }
    return Optional.empty();
}

// ❌ Malo - Demasiado corto, pierde legibilidad
public Optional<Content> get(UUID id) {
    return repo.findById(id).filter(c -> c.p).map(this::e);
}
```

**Expresiones Modernas:**
```java
// ✅ Bueno - Usar expresiones modernas cuando mejoran legibilidad
public List<ContentDTO> getContents(UUID pageId) {
    return contentRepository.findByPageId(pageId).stream()
        .filter(Content::isPublished)
        .map(this::toDTO)
        .collect(Collectors.toList());
}

// ✅ Bueno - Pattern matching (Java 17+)
public String processContent(Content content) {
    return switch (content.getType()) {
        case BLOG -> processBlog(content);
        case WIKI -> processWiki(content);
        case PERSONAL -> processPersonal(content);
        default -> processDefault(content);
    };
}
```

### Estándares de Código

#### 1. Convenciones de Nombres

**Clases:**
- Sustantivos en PascalCase: `ContentService`, `UserRepository`
- Interfaces: `ContentRepository`, `Configurable`

**Métodos:**
- Verbos en camelCase: `getContent()`, `createContent()`, `validateContent()`
- Booleanos: `isPublished()`, `hasPermission()`, `canEdit()`

**Variables:**
- Sustantivos en camelCase: `contentId`, `pageTitle`, `userName`
- Constantes: `MAX_CONTENT_SIZE`, `DEFAULT_TIMEOUT`

**Constantes:**
- UPPER_SNAKE_CASE: `MAX_RETRY_ATTEMPTS`, `DEFAULT_CACHE_TTL`

#### 2. Estructura de Archivos

```
com.blocktics
├── core
│   ├── service
│   │   ├── ContentService.java
│   │   └── UserService.java
│   ├── repository
│   │   ├── ContentRepository.java
│   │   └── UserRepository.java
│   └── model
│       ├── Content.java
│       └── User.java
├── api
│   ├── rest
│   │   └── ContentRestController.java
│   └── graphql
│       └── ContentGraphQLResolver.java
└── shared
    ├── exception
    │   └── BlockTicsException.java
    └── util
        └── ValidationUtils.java
```

#### 3. Límites de Complejidad

**Complejidad Ciclomática:**
- Métodos: < 10
- Clases: < 50 métodos públicos

**Líneas de Código:**
- Métodos: < 50 líneas
- Clases: < 500 líneas
- Archivos: < 1000 líneas

### Principios SOLID

#### 1. Single Responsibility (SRP)
```java
// ✅ Bueno - Una responsabilidad
@Service
public class ContentValidator {
    public void validate(ContentDTO dto) {
        // Solo validación
    }
}

@Service
public class ContentService {
    public Content create(ContentDTO dto) {
        validator.validate(dto);
        // Solo lógica de negocio
    }
}
```

#### 2. Open/Closed (OCP)
```java
// ✅ Bueno - Abierto para extensión, cerrado para modificación
public interface ContentProcessor {
    Content process(Content content);
}

@Service
public class BlogContentProcessor implements ContentProcessor {
    public Content process(Content content) {
        // Procesamiento específico de blog
    }
}
```

#### 3. Liskov Substitution (LSP)
```java
// ✅ Bueno - Implementaciones intercambiables
public interface CacheService {
    <T> Optional<T> get(String key);
    <T> void put(String key, T value);
}

@Service
public class RedisCacheService implements CacheService {
    // Implementación con Redis
}

@Service
public class LocalCacheService implements CacheService {
    // Implementación local
}
```

#### 4. Interface Segregation (ISP)
```java
// ✅ Bueno - Interfaces pequeñas y específicas
public interface Readable {
    Optional<Content> findById(UUID id);
}

public interface Writable {
    Content save(Content content);
}

public interface ContentRepository extends Readable, Writable {
    // Solo métodos específicos de Content
}
```

#### 5. Dependency Inversion (DIP)
```java
// ✅ Bueno - Depender de abstracciones
@Service
public class ContentService {
    private final ContentRepository repository; // Interface, no implementación
    
    public ContentService(ContentRepository repository) {
        this.repository = repository;
    }
}
```

## Consecuencias

### Positivas
- **Legibilidad**: Código fácil de entender
- **Mantenibilidad**: Fácil de mantener y extender
- **Escalabilidad**: Código escalable
- **Onboarding**: Fácil para nuevos desarrolladores

### Negativas
- **Tiempo**: Puede tomar más tiempo escribir código limpio
- **Disciplina**: Requiere disciplina mantener estándares

### Mitigaciones
- Code reviews para mantener estándares
- Linting y formatting automáticos
- Documentación clara de estándares
- Training del equipo

## Implementación

### Herramientas

**Linting:**
- **Checkstyle**: Para Java
- **ESLint**: Para JavaScript
- **Prettier**: Para formatting

**Code Quality:**
- **SonarQube**: Para análisis de calidad
- **PMD**: Para detección de problemas
- **SpotBugs**: Para detección de bugs

## Notas

- Code reviews son críticos para mantener estándares
- Linting debe ser parte del CI/CD
- Documentar convenciones del equipo
- Refactorizar código existente cuando sea necesario

