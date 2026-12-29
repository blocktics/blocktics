# Estándares de Código - BlockTics

## 📋 Resumen

Este documento define los estándares de código que deben seguirse en todo el proyecto BlockTics, tanto para Web Components (JavaScript) como para servicios y controllers Java.

**Última actualización:** 2024-12-XX

---

## 🎯 Principios Generales

1. **Consistencia**: Todo el código debe seguir los mismos patrones y convenciones
2. **Claridad**: El código debe ser autoexplicativo y fácil de entender
3. **Mantenibilidad**: El código debe ser fácil de modificar y extender
4. **Seguridad**: Todas las entradas deben ser validadas y sanitizadas
5. **Performance**: El código debe ser eficiente y optimizado
6. **Documentación**: Todo el código debe estar documentado adecuadamente

---

## 🏗️ Política de Uso de Lombok

### ✅ Uso Selectivo y Seguro

BlockTics implementa una **política restrictiva de Lombok** para maximizar mantenibilidad y seguridad:

#### **Entidades JPA - ❌ PROHIBIDO**
```java
// ❌ NO USAR: Problemas con Hibernate lazy loading
@Data
@EqualsAndHashCode(callSuper = true)
@Entity
public class User extends BaseEntity {
    // equals/hashCode automático puede causar StackOverflowException
}

// ✅ USAR: Código explícito y controlado
@Entity
public class User extends BaseEntity {
    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        User user = (User) obj;
        return Objects.equals(getId(), user.getId()); // Solo ID
    }
}
```

#### **DTOs - ❌ PROHIBIDO**
```java
// ❌ NO USAR: Pérdida de control de serialización
@Data
@Builder
public class UserDto {
    // ¿Qué campos se serializan realmente?
}

// ✅ USAR: Control total sobre JSON
public class UserDto {
    public static Builder builder() { /* implementación manual */ }
    // Getters/setters explícitos
    // Control de @JsonProperty, @JsonIgnore, etc.
}
```

#### **Servicios - ✅ PERMITIDO (Selectivo)**
```java
// ✅ USAR: Solo anotaciones seguras
@Service
@RequiredArgsConstructor  // ✅ Inyección de dependencias
@Slf4j                  // ✅ Logging automático
public class AuthService {
    private final UserRepository repository; // ✅ Inyectado automáticamente
    // ✅ Código de negocio explícito
}
```

### 📋 Reglas de Oro

1. **🏗️ Entidades JPA**: Siempre código explícito
2. **📦 DTOs**: Siempre código explícito
3. **🔧 Servicios**: Solo `@Slf4j` + `@RequiredArgsConstructor`
4. **🚫 Controllers**: Sin Lombok (usar código explícito)
5. **🧪 Tests**: Evaluar caso por caso

### 🎯 Justificación

- **Seguridad**: Control total sobre equals/hashCode en entidades
- **Mantenibilidad**: Código visible y debuggable
- **Performance**: Sin reflexión automática problemática
- **Consistencia**: Patrón uniforme en todo el proyecto

---

## 🌐 Web Components (JavaScript ES6+)

### Estructura de un Web Component

```javascript
/**
 * Nombre del Componente
 * 
 * Descripción breve del componente y su propósito.
 * 
 * @example
 * ```html
 * <custom-component data-property="value"></custom-component>
 * ```
 */
class CustomComponent extends HTMLElement {
    /**
     * Constructor del componente
     * 
     * Inicializa propiedades y configura el Shadow DOM.
     */
    constructor() {
        super();
        
        // Inicializar propiedades
        this.state = {};
        this.props = {};
        
        // Crear Shadow DOM (si es necesario)
        this.attachShadow({ mode: 'open' });
        
        // Bind de métodos si es necesario
        this.handleClick = this.handleClick.bind(this);
    }
    
    /**
     * Atributos observados
     * 
     * Lista de atributos que cuando cambian, disparan attributeChangedCallback
     * 
     * @returns {string[]} Array de nombres de atributos
     */
    static get observedAttributes() {
        return ['data-property', 'data-enabled'];
    }
    
    /**
     * Callback cuando el componente se conecta al DOM
     * 
     * Se ejecuta cuando el elemento es insertado en el documento.
     * Aquí se debe hacer la inicialización y renderizado inicial.
     */
    connectedCallback() {
        this.render();
        this.setupEventListeners();
        this.initialize();
    }
    
    /**
     * Callback cuando el componente se desconecta del DOM
     * 
     * Se ejecuta cuando el elemento es removido del documento.
     * Aquí se debe limpiar recursos, event listeners, etc.
     */
    disconnectedCallback() {
        this.cleanup();
    }
    
    /**
     * Callback cuando un atributo observado cambia
     * 
     * @param {string} name - Nombre del atributo que cambió
     * @param {string} oldValue - Valor anterior
     * @param {string} newValue - Nuevo valor
     */
    attributeChangedCallback(name, oldValue, newValue) {
        if (oldValue === newValue) {
            return;
        }
        
        // Actualizar estado interno
        this.props[name] = newValue;
        
        // Re-renderizar si es necesario
        this.render();
    }
    
    /**
     * Renderiza el componente
     * 
     * Genera el HTML del componente y lo inserta en el Shadow DOM.
     */
    render() {
        if (!this.shadowRoot) {
            return;
        }
        
        this.shadowRoot.innerHTML = `
            <style>
                /* Estilos encapsulados */
                :host {
                    display: block;
                }
            </style>
            <div class="component">
                <!-- Contenido del componente -->
            </div>
        `;
    }
    
    /**
     * Configura los event listeners del componente
     */
    setupEventListeners() {
        const element = this.shadowRoot?.querySelector('.component');
        if (element) {
            element.addEventListener('click', this.handleClick);
        }
    }
    
    /**
     * Maneja el evento click
     * 
     * @param {Event} event - Evento click
     */
    handleClick(event) {
        event.preventDefault();
        // Lógica del handler
        this.dispatchEvent(new CustomEvent('custom-click', {
            detail: { /* datos */ },
            bubbles: true,
            composed: true
        }));
    }
    
    /**
     * Inicializa el componente
     * 
     * Carga datos iniciales, configura estado, etc.
     */
    async initialize() {
        try {
            // Lógica de inicialización
        } catch (error) {
            console.error('Error inicializando componente:', error);
            this.showError(error);
        }
    }
    
    /**
     * Limpia recursos del componente
     * 
     * Remueve event listeners, cancela timers, etc.
     */
    cleanup() {
        const element = this.shadowRoot?.querySelector('.component');
        if (element) {
            element.removeEventListener('click', this.handleClick);
        }
    }
    
    /**
     * Muestra un error en el componente
     * 
     * @param {Error} error - Error a mostrar
     */
    showError(error) {
        // Lógica para mostrar error
    }
}

// Registrar el componente
customElements.define('custom-component', CustomComponent);
```

### Convenciones de Nomenclatura

- **Clases**: PascalCase: `CustomComponent`, `DataTable`, `UserProfile`
- **Métodos**: camelCase: `handleClick()`, `render()`, `setupEventListeners()`
- **Variables**: camelCase: `userData`, `isLoading`, `eventBus`
- **Constantes**: UPPER_SNAKE_CASE: `MAX_RETRIES`, `DEFAULT_TIMEOUT`
- **Eventos personalizados**: kebab-case: `user-updated`, `data-loaded`, `error-occurred`

### Documentación JSDoc

Todos los métodos públicos deben tener documentación JSDoc:

```javascript
/**
 * Descripción del método
 * 
 * Descripción detallada de lo que hace el método.
 * 
 * @param {Type} paramName - Descripción del parámetro
 * @param {Type} [optionalParam] - Parámetro opcional
 * @returns {Type} Descripción del valor de retorno
 * @throws {ErrorType} Descripción de cuándo se lanza la excepción
 * 
 * @example
 * ```javascript
 * const result = component.method('value');
 * ```
 */
```

### Manejo de Errores

```javascript
try {
    // Código que puede fallar
    const data = await fetchData();
    this.processData(data);
} catch (error) {
    console.error('Error en método:', error);
    this.showError(error);
    // Re-lanzar solo si es necesario
    throw error;
}
```

### Eventos Personalizados

```javascript
// Emitir evento
this.dispatchEvent(new CustomEvent('custom-event', {
    detail: {
        data: this.data,
        timestamp: Date.now()
    },
    bubbles: true,      // El evento burbujea hacia arriba
    composed: true      // El evento cruza el límite del Shadow DOM
}));

// Escuchar evento
this.addEventListener('custom-event', (event) => {
    const { data, timestamp } = event.detail;
    // Procesar evento
});
```

### Validación de Propiedades

```javascript
/**
 * Valida y normaliza una propiedad
 * 
 * @param {string} propName - Nombre de la propiedad
 * @param {*} value - Valor a validar
 * @returns {*} Valor validado y normalizado
 */
validateProperty(propName, value) {
    switch (propName) {
        case 'data-enabled':
            return value === 'true' || value === '';
        case 'data-count':
            const num = parseInt(value, 10);
            return isNaN(num) ? 0 : Math.max(0, num);
        default:
            return value;
    }
}
```

---

## ☕ Servicios Java

### Estructura de un Servicio

```java
package com.blocktics.core.service;

import com.blocktics.common.cache.CacheService;
import com.blocktics.common.exception.DataIntegrityException;
import com.blocktics.common.util.DataIntegrityExceptionHelper;
import com.blocktics.core.dto.EntityDto;
import com.blocktics.core.mapper.EntityMapper;
import com.blocktics.dataaccess.entity.Entity;
import com.blocktics.dataaccess.repository.EntityRepository;
import jakarta.persistence.EntityNotFoundException;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Servicio para gestión de [Entidad]
 * 
 * Descripción del propósito del servicio y las operaciones que proporciona.
 * 
 * Responsabilidades:
 * - CRUD básico de [Entidad]
 * - Validaciones de negocio
 * - Gestión de caché
 * - Manejo de transacciones
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EntityService {
    
    // Repositorios
    private final EntityRepository entityRepository;
    private final RelatedRepository relatedRepository;
    
    // Mappers
    private final EntityMapper entityMapper;
    
    // Servicios compartidos
    private final CacheService cacheService;
    
    // Constantes de caché
    private static final String CACHE_PREFIX = "entity:";
    private static final Duration CACHE_TTL = Duration.ofMinutes(5);
    
    /**
     * Crea una nueva [entidad]
     * 
     * @param dto DTO con los datos de la entidad a crear
     * @return DTO de la entidad creada
     * @throws IllegalArgumentException si los datos son inválidos
     * @throws EntityNotFoundException si una entidad relacionada no existe
     */
    @Transactional(rollbackFor = Exception.class)
    public EntityDto create(EntityDto dto) {
        log.debug("Creando [entidad]: {}", dto.getName());
        
        // Validaciones de negocio
        validateCreate(dto);
        
        try {
            // Mapear DTO a entidad
            Entity entity = entityMapper.toEntity(dto);
            
            // Establecer relaciones si es necesario
            if (dto.getRelatedId() != null) {
                Related related = relatedRepository.findById(dto.getRelatedId())
                    .orElseThrow(() -> new EntityNotFoundException(
                        "Entidad relacionada no encontrada: " + dto.getRelatedId()));
                entity.setRelated(related);
            }
            
            // Guardar entidad
            Entity saved = entityRepository.save(entity);
            
            // Invalidar caché
            cacheService.evict(CACHE_PREFIX + "all");
            
            log.info("[Entidad] creada: {}", saved.getId());
            EntityDto resultDto = entityMapper.toDto(saved);
            
            // Guardar en caché
            cacheService.put(CACHE_PREFIX + saved.getId().toString(), resultDto, CACHE_TTL);
            
            return resultDto;
        } catch (DataIntegrityViolationException e) {
            // Convertir a excepción más específica
            throw DataIntegrityExceptionHelper.convertToSpecificException(
                e, "[Entidad]", "campo único");
        }
    }
    
    /**
     * Obtiene una [entidad] por ID
     * 
     * @param id ID de la entidad
     * @return DTO de la entidad
     * @throws EntityNotFoundException si la entidad no existe
     */
    @Transactional(readOnly = true)
    public EntityDto findById(UUID id) {
        log.debug("Buscando [entidad]: {}", id);
        
        String cacheKey = CACHE_PREFIX + id.toString();
        
        return cacheService.getOrCompute(cacheKey, () -> {
            Entity entity = entityRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException(
                    "[Entidad] no encontrada: " + id));
            return entityMapper.toDto(entity);
        }, CACHE_TTL);
    }
    
    /**
     * Lista todas las [entidades]
     * 
     * Usa caché multi-nivel para resiliencia.
     * 
     * @return Lista de DTOs de entidades
     */
    @Transactional(readOnly = true)
    public List<EntityDto> findAll() {
        log.debug("Listando todas las [entidades]");
        
        String cacheKey = CACHE_PREFIX + "all";
        
        return cacheService.getOrCompute(cacheKey, () -> {
            try {
                List<Entity> entities = entityRepository.findAll();
                return entityMapper.toDtoList(entities);
            } catch (Exception e) {
                log.error("Error obteniendo [entidades] desde BD", e);
                // Intentar obtener desde caché stale si está disponible
                @SuppressWarnings("unchecked")
                List<EntityDto> cached = (List<EntityDto>) cacheService.get(cacheKey);
                if (cached != null) {
                    log.warn("Usando [entidades] desde caché stale (BD caída)");
                    return cached;
                }
                throw new RuntimeException(
                    "No se pudo obtener [entidades] y no hay caché disponible", e);
            }
        }, Duration.ofMinutes(1)); // Cache más corto para listados
    }
    
    /**
     * Actualiza una [entidad] existente
     * 
     * @param id ID de la entidad a actualizar
     * @param dto DTO con los datos actualizados
     * @return DTO de la entidad actualizada
     * @throws EntityNotFoundException si la entidad no existe
     * @throws IllegalArgumentException si los datos son inválidos
     */
    @Transactional(rollbackFor = Exception.class)
    public EntityDto update(UUID id, EntityDto dto) {
        log.debug("Actualizando [entidad]: {}", id);
        
        Entity entity = entityRepository.findById(id)
            .orElseThrow(() -> new EntityNotFoundException(
                "[Entidad] no encontrada: " + id));
        
        // Validaciones de negocio
        validateUpdate(id, dto);
        
        try {
            // Actualizar entidad desde DTO
            entityMapper.updateEntityFromDto(dto, entity);
            
            // Guardar cambios
            Entity updated = entityRepository.save(entity);
            
            // Invalidar caché
            cacheService.evict(CACHE_PREFIX + id.toString());
            cacheService.evict(CACHE_PREFIX + "all");
            
            log.info("[Entidad] actualizada: {}", id);
            EntityDto result = entityMapper.toDto(updated);
            
            // Actualizar caché
            cacheService.put(CACHE_PREFIX + id.toString(), result, CACHE_TTL);
            
            return result;
        } catch (DataIntegrityViolationException e) {
            // Convertir a excepción más específica
            throw DataIntegrityExceptionHelper.convertToSpecificException(
                e, "[Entidad]", "campo único");
        }
    }
    
    /**
     * Elimina una [entidad]
     * 
     * @param id ID de la entidad a eliminar
     * @throws EntityNotFoundException si la entidad no existe
     * @throws IllegalStateException si la entidad tiene dependencias
     */
    @Transactional(rollbackFor = Exception.class)
    public void delete(UUID id) {
        log.debug("Eliminando [entidad]: {}", id);
        
        Entity entity = entityRepository.findById(id)
            .orElseThrow(() -> new EntityNotFoundException(
                "[Entidad] no encontrada: " + id));
        
        // Validar que no tenga dependencias
        validateDelete(id);
        
        try {
            entityRepository.deleteById(id);
            
            // Invalidar caché
            cacheService.evict(CACHE_PREFIX + id.toString());
            cacheService.evict(CACHE_PREFIX + "all");
            
            log.info("[Entidad] eliminada: {}", id);
        } catch (DataIntegrityViolationException e) {
            // Convertir a excepción más específica
            throw DataIntegrityExceptionHelper.convertToSpecificException(
                e, "[Entidad]", null);
        }
    }
    
    /**
     * Valida los datos para crear una entidad
     * 
     * @param dto DTO a validar
     * @throws IllegalArgumentException si los datos son inválidos
     */
    private void validateCreate(EntityDto dto) {
        // Validar unicidad de campos únicos
        if (entityRepository.existsByUniqueField(dto.getUniqueField())) {
            throw new IllegalArgumentException(
                "Ya existe una [entidad] con el campo único: " + dto.getUniqueField());
        }
        
        // Otras validaciones...
    }
    
    /**
     * Valida los datos para actualizar una entidad
     * 
     * @param id ID de la entidad
     * @param dto DTO con datos actualizados
     * @throws IllegalArgumentException si los datos son inválidos
     */
    private void validateUpdate(UUID id, EntityDto dto) {
        // Validar unicidad de campos únicos (si cambió)
        if (!entity.getUniqueField().equals(dto.getUniqueField()) &&
            entityRepository.existsByUniqueFieldAndIdNot(dto.getUniqueField(), id)) {
            throw new IllegalArgumentException(
                "Ya existe otra [entidad] con el campo único: " + dto.getUniqueField());
        }
        
        // Otras validaciones...
    }
    
    /**
     * Valida que se puede eliminar una entidad
     * 
     * @param id ID de la entidad
     * @throws IllegalStateException si la entidad tiene dependencias
     */
    private void validateDelete(UUID id) {
        // Validar que no tenga dependencias
        if (relatedRepository.existsByEntityId(id)) {
            throw new IllegalStateException(
                "No se puede eliminar la [entidad] porque tiene dependencias");
        }
    }
}
```

### Convenciones de Servicios

1. **Anotaciones obligatorias**:
   - `@Slf4j` para logging
   - `@Service` para identificar como servicio Spring
   - `@RequiredArgsConstructor` para inyección de dependencias

2. **Transacciones**:
   - `@Transactional(readOnly = true)` para métodos de lectura
   - `@Transactional(rollbackFor = Exception.class)` para métodos de escritura

3. **Logging**:
   - `log.debug()` para operaciones normales
   - `log.info()` para operaciones importantes (crear, actualizar, eliminar)
   - `log.warn()` para situaciones inusuales pero manejables
   - `log.error()` para errores

4. **Caché**:
   - Usar `CacheService` para operaciones que se beneficien de caché
   - Invalidar caché en operaciones de escritura
   - Usar TTL apropiado según el tipo de dato

5. **Manejo de excepciones**:
   - Convertir `DataIntegrityViolationException` a excepciones más específicas
   - Usar `EntityNotFoundException` para entidades no encontradas
   - Usar `IllegalArgumentException` para validaciones de negocio
   - Usar `IllegalStateException` para estados inválidos

---

## 🎮 Controllers Java

### Estructura de un Controller

```java
package com.blocktics.core.controller;

import com.blocktics.core.dto.EntityDto;
import com.blocktics.core.security.AuthorizationService;
import com.blocktics.core.service.EntityService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * REST Controller para gestión de [entidades]
 * 
 * Endpoints para crear, actualizar, obtener, listar y eliminar [entidades].
 * 
 * Todos los endpoints requieren autenticación y autorización apropiada.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/entities")
@RequiredArgsConstructor
public class EntityController {
    
    private final EntityService entityService;
    private final AuthorizationService authorizationService;
    
    /**
     * Crea una nueva [entidad]
     * 
     * @param dto DTO con los datos de la entidad a crear
     * @return ResponseEntity con el DTO de la entidad creada
     */
    @PostMapping
    @PreAuthorize("hasAnyRole('ROLE_ADMIN', 'ROLE_ENTITY_MANAGER')")
    public ResponseEntity<EntityDto> createEntity(
            @Valid @RequestBody EntityDto dto) {
        log.debug("Creando [entidad]: {}", dto.getName());
        
        EntityDto created = entityService.create(dto);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }
    
    /**
     * Obtiene una [entidad] por ID
     * 
     * @param id ID de la entidad
     * @return ResponseEntity con el DTO de la entidad
     */
    @GetMapping("/{id}")
    @PreAuthorize("@authorizationService.canAccessEntity(#id, false)")
    public ResponseEntity<EntityDto> getEntity(@PathVariable UUID id) {
        log.debug("Obteniendo [entidad]: {}", id);
        
        EntityDto entity = entityService.findById(id);
        return ResponseEntity.ok(entity);
    }
    
    /**
     * Lista todas las [entidades]
     * 
     * @return ResponseEntity con la lista de DTOs
     */
    @GetMapping
    public ResponseEntity<List<EntityDto>> listEntities() {
        log.debug("Listando todas las [entidades]");
        
        List<EntityDto> entities = entityService.findAll();
        return ResponseEntity.ok(entities);
    }
    
    /**
     * Actualiza una [entidad] existente
     * 
     * @param id ID de la entidad a actualizar
     * @param dto DTO con los datos actualizados
     * @return ResponseEntity con el DTO de la entidad actualizada
     */
    @PutMapping("/{id}")
    @PreAuthorize("@authorizationService.canAccessEntity(#id, true)")
    public ResponseEntity<EntityDto> updateEntity(
            @PathVariable UUID id,
            @Valid @RequestBody EntityDto dto) {
        log.debug("Actualizando [entidad]: {}", id);
        
        EntityDto updated = entityService.update(id, dto);
        return ResponseEntity.ok(updated);
    }
    
    /**
     * Elimina una [entidad]
     * 
     * @param id ID de la entidad a eliminar
     * @return ResponseEntity sin contenido
     */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('ROLE_ADMIN', 'ROLE_SUPER_ADMIN')")
    public ResponseEntity<Void> deleteEntity(@PathVariable UUID id) {
        log.debug("Eliminando [entidad]: {}", id);
        
        entityService.delete(id);
        return ResponseEntity.noContent().build();
    }
}
```

### Convenciones de Controllers

1. **Anotaciones obligatorias**:
   - `@Slf4j` para logging
   - `@RestController` para identificar como controller REST
   - `@RequestMapping` con versión de API (`/api/v1/...`)
   - `@RequiredArgsConstructor` para inyección de dependencias

2. **Seguridad**:
   - Todos los endpoints deben tener `@PreAuthorize`
   - Usar `@authorizationService.canAccess...` para acceso granular
   - Usar `hasAnyRole(...)` para roles específicos

3. **Validación**:
   - Usar `@Valid` en `@RequestBody` para validar DTOs
   - La sanitización se hace automáticamente con `InputSanitizationAspect`

4. **Respuestas HTTP**:
   - `ResponseEntity.status(HttpStatus.CREATED)` para crear
   - `ResponseEntity.ok()` para obtener/actualizar
   - `ResponseEntity.noContent()` para eliminar
   - `ResponseEntity.badRequest()` para errores de validación (manejado por GlobalExceptionHandler)

5. **Logging**:
   - `log.debug()` al inicio de cada método con parámetros relevantes

6. **Nombres de métodos**:
   - `create[Entity]` para crear
   - `get[Entity]` para obtener por ID
   - `list[Entities]` para listar
   - `update[Entity]` para actualizar
   - `delete[Entity]` para eliminar

---

## 📝 Documentación

### JavaDoc

Todos los métodos públicos deben tener JavaDoc:

```java
/**
 * Descripción breve del método
 * 
 * Descripción detallada de lo que hace el método, incluyendo:
 * - Qué hace
 * - Cuándo se usa
 * - Comportamiento especial
 * 
 * @param paramName Descripción del parámetro
 * @return Descripción del valor de retorno
 * @throws ExceptionType Descripción de cuándo se lanza la excepción
 * 
 * @since 1.0.0
 */
```

### JSDoc

Todos los métodos públicos de JavaScript deben tener JSDoc:

```javascript
/**
 * Descripción breve del método
 * 
 * Descripción detallada de lo que hace el método.
 * 
 * @param {Type} paramName - Descripción del parámetro
 * @param {Type} [optionalParam] - Parámetro opcional
 * @returns {Type} Descripción del valor de retorno
 * @throws {ErrorType} Descripción de cuándo se lanza la excepción
 * 
 * @example
 * ```javascript
 * const result = method('value');
 * ```
 */
```

---

## ✅ Checklist de Revisión

Antes de hacer commit, verificar:

### Web Components
- [ ] El componente extiende `HTMLElement`
- [ ] Tiene `observedAttributes` definido si usa atributos
- [ ] Implementa `connectedCallback` y `disconnectedCallback`
- [ ] Implementa `attributeChangedCallback` si observa atributos
- [ ] Tiene método `render()` para generar HTML
- [ ] Tiene método `cleanup()` para limpiar recursos
- [ ] Todos los métodos públicos tienen JSDoc
- [ ] Maneja errores apropiadamente
- [ ] Emite eventos personalizados cuando es necesario
- [ ] Está registrado con `customElements.define()`

### Servicios Java
- [ ] Tiene anotaciones `@Slf4j`, `@Service`, `@RequiredArgsConstructor`
- [ ] Métodos de lectura tienen `@Transactional(readOnly = true)`
- [ ] Métodos de escritura tienen `@Transactional(rollbackFor = Exception.class)`
- [ ] Usa `CacheService` cuando es apropiado
- [ ] Invalida caché en operaciones de escritura
- [ ] Maneja `DataIntegrityViolationException` apropiadamente
- [ ] Todos los métodos públicos tienen JavaDoc
- [ ] Valida datos antes de operaciones de escritura
- [ ] Loguea operaciones importantes (crear, actualizar, eliminar)

### Controllers Java
- [ ] Tiene anotaciones `@Slf4j`, `@RestController`, `@RequiredArgsConstructor`
- [ ] Todos los endpoints tienen `@PreAuthorize`
- [ ] Usa `@Valid` en `@RequestBody`
- [ ] Retorna `ResponseEntity` apropiado según la operación
- [ ] Todos los métodos públicos tienen JavaDoc
- [ ] Loguea al inicio de cada método con `log.debug()`

---

## 🔄 Actualizaciones

Este documento debe actualizarse cuando:
- Se agreguen nuevos patrones o convenciones
- Se identifiquen inconsistencias en el código
- Se cambien estándares de la industria
- Se reciban feedback del equipo

---

## 📚 Referencias

- [ADR-0018: Reactividad y Dinamismo](../architecture/adr/0018-reactividad-dinamismo-performance.md)
- [Principios de BlockTics](../PRINCIPIOS.md)

