# ADR-0017: Principios de Usabilidad y UX/UI Reactiva

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita una experiencia de usuario altamente reactiva e intuitiva, con gran dinamismo sin comprometer rendimiento, estabilidad y seguridad. El objetivo es crear una interfaz que sea rápida, fluida y fácil de usar.

Requisitos:
- Usabilidad altamente reactiva e intuitiva
- Gran dinamismo en la interfaz
- Sin afectar rendimiento
- Mantener estabilidad
- Mantener seguridad
- Feedback inmediato al usuario

## Decisión

Implementar **principios de usabilidad y UX/UI reactiva** con estrategias específicas para lograr dinamismo sin comprometer rendimiento, estabilidad y seguridad.

### Principios de Usabilidad

#### 1. Reactividad
- **Feedback inmediato**: Toda acción debe tener feedback instantáneo
- **Loading states**: Indicadores de carga claros y no bloqueantes
- **Optimistic updates**: Actualizaciones optimistas para sensación de velocidad
- **Progressive enhancement**: Carga progresiva de contenido
- **Lazy loading**: Carga diferida de recursos no críticos

#### 2. Intuitividad
- **Navegación clara**: Estructura de navegación intuitiva y predecible
- **Iconografía consistente**: Iconos claros y consistentes
- **Feedback visual**: Indicadores visuales claros de estado
- **Mensajes de error claros**: Errores explicados de forma clara y accionable
- **Onboarding**: Guías y tooltips cuando sea necesario

#### 3. Dinamismo
- **Animaciones sutiles**: Transiciones suaves y naturales
- **Micro-interacciones**: Feedback visual en interacciones
- **Estado real-time**: Actualizaciones en tiempo real donde sea apropiado
- **Interfaz fluida**: Sin lag ni jank
- **Responsive design**: Adaptación a diferentes tamaños de pantalla

#### 4. Rendimiento
- **Code splitting**: División de código para carga eficiente
- **Asset optimization**: Optimización de imágenes y recursos
- **Caching estratégico**: Caché inteligente de datos y assets
- **Debouncing/Throttling**: Limitación de operaciones frecuentes
- **Virtual scrolling**: Para listas largas
- **Request batching**: Agrupación de requests cuando sea posible

#### 5. Estabilidad
- **Error boundaries**: Manejo de errores sin romper la aplicación
- **Graceful degradation**: Funcionalidad degradada cuando sea necesario
- **Retry logic**: Reintentos automáticos en caso de fallo
- **Offline support**: Funcionalidad básica sin conexión
- **State management robusto**: Gestión de estado confiable

#### 6. Seguridad
- **Input validation**: Validación en frontend y backend
- **XSS prevention**: Prevención de XSS
- **CSRF protection**: Protección CSRF
- **Secure storage**: Almacenamiento seguro de datos sensibles
- **Content Security Policy**: CSP para seguridad adicional

### Estrategias de Implementación

#### Frontend (VanillaJS)

**1. Componentes Reactivos:**
```javascript
// Componente base reactivo
class ReactiveComponent {
    constructor(element) {
        this.element = element;
        this.state = {};
        this.listeners = new Map();
    }
    
    setState(newState) {
        this.state = { ...this.state, ...newState };
        this.render();
        this.notifyListeners();
    }
    
    on(event, callback) {
        if (!this.listeners.has(event)) {
            this.listeners.set(event, []);
        }
        this.listeners.get(event).push(callback);
    }
    
    notifyListeners() {
        this.listeners.forEach((callbacks, event) => {
            callbacks.forEach(cb => cb(this.state));
        });
    }
    
    render() {
        // Override en subclases
    }
}
```

**2. Feedback Inmediato:**
```javascript
// Feedback inmediato en acciones
class ActionFeedback {
    static showLoading(element, message = 'Loading...') {
        const loader = document.createElement('div');
        loader.className = 'loading-spinner';
        loader.textContent = message;
        element.appendChild(loader);
        return loader;
    }
    
    static showSuccess(element, message = 'Success!') {
        const success = document.createElement('div');
        success.className = 'success-message';
        success.textContent = message;
        element.appendChild(success);
        setTimeout(() => success.remove(), 3000);
    }
    
    static showError(element, message = 'Error occurred') {
        const error = document.createElement('div');
        error.className = 'error-message';
        error.textContent = message;
        element.appendChild(error);
        setTimeout(() => error.remove(), 5000);
    }
}
```

**3. Optimistic Updates:**
```javascript
// Actualizaciones optimistas
class OptimisticUpdate {
    static async update(uiUpdate, apiCall, rollback) {
        // Actualizar UI inmediatamente
        uiUpdate();
        
        try {
            // Llamada a API en background
            await apiCall();
        } catch (error) {
            // Rollback en caso de error
            rollback();
            throw error;
        }
    }
}
```

**4. Debouncing/Throttling:**
```javascript
// Debounce para limitar operaciones frecuentes
function debounce(func, wait) {
    let timeout;
    return function executedFunction(...args) {
        const later = () => {
            clearTimeout(timeout);
            func(...args);
        };
        clearTimeout(timeout);
        timeout = setTimeout(later, wait);
    };
}

// Throttle para limitar frecuencia
function throttle(func, limit) {
    let inThrottle;
    return function(...args) {
        if (!inThrottle) {
            func.apply(this, args);
            inThrottle = true;
            setTimeout(() => inThrottle = false, limit);
        }
    };
}
```

**5. Lazy Loading:**
```javascript
// Lazy loading de imágenes
const lazyImages = document.querySelectorAll('img[data-src]');
const imageObserver = new IntersectionObserver((entries, observer) => {
    entries.forEach(entry => {
        if (entry.isIntersecting) {
            const img = entry.target;
            img.src = img.dataset.src;
            img.removeAttribute('data-src');
            observer.unobserve(img);
        }
    });
});

lazyImages.forEach(img => imageObserver.observe(img));
```

#### Backend (Spring Boot)

**1. Caching Estratégico:**
```java
@Cacheable(value = "content", key = "#id")
public Content getContent(UUID id) {
    // Caché de contenido frecuentemente accedido
    return contentRepository.findById(id);
}

@CacheEvict(value = "content", key = "#content.id")
public Content updateContent(Content content) {
    // Invalidar caché al actualizar
    return contentRepository.save(content);
}
```

**2. Response Compression:**
```java
@Configuration
public class CompressionConfig {
    @Bean
    public FilterRegistrationBean<CompressionFilter> compressionFilter() {
        FilterRegistrationBean<CompressionFilter> registration = 
            new FilterRegistrationBean<>();
        registration.setFilter(new CompressionFilter());
        registration.addUrlPatterns("/*");
        return registration;
    }
}
```

**3. Async Processing:**
```java
@Async
public CompletableFuture<Content> processContentAsync(Content content) {
    // Procesamiento asíncrono para operaciones pesadas
    return CompletableFuture.completedFuture(processContent(content));
}
```

### Patrones de Interacción

#### 1. Skeleton Screens
- Mostrar estructura de contenido mientras carga
- Mejor que spinners para contenido estructurado

#### 2. Progressive Loading
- Cargar contenido crítico primero
- Cargar contenido secundario después

#### 3. Infinite Scroll
- Para listas largas
- Cargar más contenido al hacer scroll

#### 4. Pull to Refresh
- Actualizar contenido con gesto natural

#### 5. Optimistic UI
- Actualizar UI antes de confirmación del servidor
- Rollback si falla

### Animaciones y Transiciones

#### Principios
- **Subtle**: Animaciones sutiles, no distractivas
- **Fast**: Animaciones rápidas (< 300ms para micro, < 500ms para transiciones)
- **Natural**: Movimientos naturales y fluidos
- **Purposeful**: Cada animación tiene un propósito

#### Implementación
```css
/* Transiciones suaves */
.transition {
    transition: all 0.3s cubic-bezier(0.4, 0, 0.2, 1);
}

/* Animaciones de entrada */
@keyframes fadeIn {
    from { opacity: 0; transform: translateY(10px); }
    to { opacity: 1; transform: translateY(0); }
}

.fade-in {
    animation: fadeIn 0.3s ease-out;
}

/* Optimización de animaciones */
.animated {
    will-change: transform, opacity;
}

/* Usar transform y opacity para animaciones suaves */
.smooth-animation {
    transform: translateX(0);
    opacity: 1;
}
```

### Accesibilidad

#### Principios
- **Keyboard navigation**: Navegación completa por teclado
- **Screen reader support**: Soporte para lectores de pantalla
- **ARIA labels**: Etiquetas ARIA apropiadas
- **Focus management**: Gestión de foco clara
- **Color contrast**: Contraste adecuado de colores

## Consecuencias

### Positivas
- **Mejor UX**: Experiencia de usuario más fluida e intuitiva
- **Mayor satisfacción**: Usuarios más satisfechos
- **Adopción**: Mayor facilidad de adopción
- **Profesionalismo**: Interfaz profesional y moderna

### Negativas
- **Complejidad**: Más código para manejar estados y feedback
- **Mantenimiento**: Más código a mantener
- **Testing**: Más casos de prueba para interacciones

### Mitigaciones
- Librerías compartidas para patrones comunes
- Tests automatizados para interacciones
- Documentación clara de patrones
- Code review para mantener calidad

## Implementación

### Herramientas

**Frontend:**
- **VanillaJS**: Para control total
- **CSS Animations**: Para animaciones fluidas
- **Intersection Observer**: Para lazy loading
- **Web Workers**: Para procesamiento pesado (opcional)

**Backend:**
- **Spring Cache**: Para caching estratégico
- **Async Processing**: Para operaciones asíncronas
- **Response Compression**: Para reducir tamaño de respuestas

## Notas

- Priorizar feedback inmediato sobre actualización real
- Usar animaciones sutiles, no distractivas
- Optimizar para performance constantemente
- Mantener seguridad en todas las optimizaciones
- Documentar patrones de interacción claramente

