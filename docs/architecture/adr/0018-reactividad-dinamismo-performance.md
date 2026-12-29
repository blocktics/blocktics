# ADR-0018: Reactividad y Dinamismo sin Comprometer Performance

## Estado

Aceptado

## Fecha

2024

## Contexto

Necesitamos lograr una interfaz altamente reactiva y dinámica sin comprometer rendimiento, estabilidad y seguridad. El objetivo es balancear reactividad con performance óptima.

**Restricción Fundamental:** Solo tecnologías nativas del navegador. No frameworks externos, solo JavaScript puro (ES6+), Web Components nativos, y APIs estándar del navegador.

Requisitos:
- Interfaz altamente reactiva
- Gran dinamismo
- Sin comprometer rendimiento
- Mantener estabilidad
- Mantener seguridad
- Balance entre reactividad y performance
- **Solo tecnologías nativas**: VanillaJS, ES6+, Web Components, APIs estándar del navegador

## Decisión

Implementar **estrategias de reactividad y dinamismo** optimizadas usando **únicamente tecnologías nativas del navegador** para mantener performance, estabilidad y seguridad.

### Tecnologías Nativas Utilizadas

- **JavaScript ES6+**: Clases, Arrow Functions, Promises, Async/Await, Template Literals, Destructuring, Spread Operator, etc.
- **Web Components**: Custom Elements, Shadow DOM, HTML Templates, Slots
- **APIs del Navegador**: 
  - `requestAnimationFrame` para animaciones y actualizaciones de UI
  - `MutationObserver` para observar cambios en el DOM
  - `IntersectionObserver` para lazy loading y detección de visibilidad
  - `Web Workers` para procesamiento pesado sin bloquear el UI thread
  - `Performance API` para métricas de rendimiento
  - `Fetch API` para peticiones HTTP
  - `LocalStorage` / `SessionStorage` para almacenamiento local
  - `CustomEvent` para comunicación entre componentes

### Estrategias de Reactividad Optimizada

#### 1. Selective DOM Updates (Actualizaciones Selectivas del DOM)
**Implementación:**
```javascript
// Actualizaciones eficientes del DOM solo donde sea necesario
// Sin Virtual DOM, usando técnicas directas nativas optimizadas
// Solo tecnologías estándar del navegador: querySelector, textContent, innerHTML (con sanitización)
class DOMUpdater {
    constructor(element) {
        this.element = element;
        this.observers = new Map();
    }
    
    // Observar cambios en datos y actualizar solo elementos afectados
    observe(key, selector, updater) {
        if (!this.observers.has(key)) {
            this.observers.set(key, []);
        }
        this.observers.get(key).push({ selector, updater });
    }
    
    update(key, newValue) {
        const observers = this.observers.get(key) || [];
        observers.forEach(({ selector, updater }) => {
            const elements = this.element.querySelectorAll(selector);
            elements.forEach(el => updater(el, newValue));
        });
    }
    
    // Batch updates para múltiples cambios
    batch(updates) {
        // Usar requestAnimationFrame para agrupar actualizaciones
        requestAnimationFrame(() => {
            updates.forEach(({ key, value }) => this.update(key, value));
        });
    }
}
```

#### 2. Request Batching
**Implementación:**
```javascript
// Agrupar requests para reducir overhead
class RequestBatcher {
    constructor(batchDelay = 100) {
        this.pendingRequests = [];
        this.batchDelay = batchDelay;
        this.timer = null;
    }
    
    add(request) {
        this.pendingRequests.push(request);
        this.scheduleBatch();
    }
    
    scheduleBatch() {
        if (this.timer) return;
        
        this.timer = setTimeout(() => {
            this.executeBatch();
            this.timer = null;
        }, this.batchDelay);
    }
    
    async executeBatch() {
        if (this.pendingRequests.length === 0) return;
        
        const requests = this.pendingRequests.splice(0);
        const results = await Promise.all(
            requests.map(req => this.executeRequest(req))
        );
        
        return results;
    }
}
```

#### 3. State Management Optimizado
**Implementación:**
```javascript
// Gestión de estado eficiente
class StateManager {
    constructor() {
        this.state = {};
        this.subscribers = new Map();
        this.changeQueue = [];
        this.batchMode = false;
    }
    
    setState(key, value) {
        const oldValue = this.state[key];
        this.state[key] = value;
        
        if (!this.batchMode) {
            this.notifySubscribers(key, value, oldValue);
        } else {
            this.changeQueue.push({ key, value, oldValue });
        }
    }
    
    batch(callback) {
        this.batchMode = true;
        callback();
        this.batchMode = false;
        
        // Notificar todos los cambios de una vez
        this.changeQueue.forEach(({ key, value, oldValue }) => {
            this.notifySubscribers(key, value, oldValue);
        });
        this.changeQueue = [];
    }
    
    subscribe(key, callback) {
        if (!this.subscribers.has(key)) {
            this.subscribers.set(key, []);
        }
        this.subscribers.get(key).push(callback);
    }
    
    notifySubscribers(key, value, oldValue) {
        const callbacks = this.subscribers.get(key) || [];
        callbacks.forEach(cb => cb(value, oldValue));
    }
}
```

#### 4. Progressive Rendering
**Implementación:**
```javascript
// Renderizado progresivo para listas largas
class ProgressiveRenderer {
    constructor(container, items, renderItem, batchSize = 50) {
        this.container = container;
        this.items = items;
        this.renderItem = renderItem;
        this.batchSize = batchSize;
        this.rendered = 0;
    }
    
    async render() {
        const fragment = document.createDocumentFragment();
        
        while (this.rendered < this.items.length) {
            const batch = this.items.slice(
                this.rendered, 
                this.rendered + this.batchSize
            );
            
            batch.forEach(item => {
                const element = this.renderItem(item);
                fragment.appendChild(element);
            });
            
            this.container.appendChild(fragment);
            this.rendered += batch.length;
            
            // Yield para mantener UI responsive
            await this.yield();
        }
    }
    
    yield() {
        return new Promise(resolve => requestAnimationFrame(resolve));
    }
}
```

#### 5. Web Workers para Procesamiento Pesado
**Implementación:**
```javascript
// Usar Web Workers nativos para procesamiento pesado
// Solo API estándar del navegador: Worker API
class WorkerManager {
    constructor(workerPath) {
        this.worker = new Worker(workerPath);
        this.callbacks = new Map();
        this.callbackId = 0;
        
        this.worker.onmessage = (event) => {
            const { id, result, error } = event.data;
            const callback = this.callbacks.get(id);
            
            if (callback) {
                if (error) {
                    callback.reject(error);
                } else {
                    callback.resolve(result);
                }
                this.callbacks.delete(id);
            }
        };
    }
    
    process(data) {
        return new Promise((resolve, reject) => {
            const id = this.callbackId++;
            this.callbacks.set(id, { resolve, reject });
            this.worker.postMessage({ id, data });
        });
    }
}
```

#### 6. Web Components Nativos
**Implementación:**
```javascript
// Usar Web Components estándar (Custom Elements, Shadow DOM)
// Sin frameworks, solo APIs nativas del navegador
class CustomComponent extends HTMLElement {
    constructor() {
        super();
        this.attachShadow({ mode: 'open' });
        this.state = {};
    }
    
    connectedCallback() {
        this.render();
        this.setupEventListeners();
    }
    
    render() {
        this.shadowRoot.innerHTML = `
            <style>
                /* Estilos encapsulados en Shadow DOM */
            </style>
            <div class="component">
                <!-- Contenido del componente -->
            </div>
        `;
    }
    
    setupEventListeners() {
        // Event listeners nativos
    }
    
    // Observar cambios en atributos
    static get observedAttributes() {
        return ['data-property'];
    }
    
    attributeChangedCallback(name, oldValue, newValue) {
        if (oldValue !== newValue) {
            this.state[name] = newValue;
            this.render();
        }
    }
}

// Registrar el componente personalizado
customElements.define('custom-component', CustomComponent);
```

### Optimizaciones de Rendimiento

#### 1. Critical CSS
- Inline CSS crítico
- Lazy load CSS no crítico

#### 2. Code Splitting
- Dividir código en chunks
- Cargar chunks según necesidad

#### 3. Asset Optimization
- Optimizar imágenes (WebP, lazy loading)
- Minificar CSS/JS
- Compresión de assets

#### 4. Caching Estratégico
```javascript
// Caché inteligente de datos
class SmartCache {
    constructor(maxSize = 100) {
        this.cache = new Map();
        this.maxSize = maxSize;
    }
    
    get(key) {
        const item = this.cache.get(key);
        if (item) {
            // Move to end (LRU)
            this.cache.delete(key);
            this.cache.set(key, item);
            return item.value;
        }
        return null;
    }
    
    set(key, value, ttl = 300000) { // 5 minutes default
        if (this.cache.size >= this.maxSize) {
            // Remove oldest
            const firstKey = this.cache.keys().next().value;
            this.cache.delete(firstKey);
        }
        
        this.cache.set(key, {
            value,
            expiry: Date.now() + ttl
        });
        
        // Cleanup expired items
        this.cleanup();
    }
    
    cleanup() {
        const now = Date.now();
        for (const [key, item] of this.cache.entries()) {
            if (item.expiry < now) {
                this.cache.delete(key);
            }
        }
    }
}
```

### Métricas de Performance

#### Core Web Vitals
- **LCP (Largest Contentful Paint)**: < 2.5s
- **FID (First Input Delay)**: < 100ms
- **CLS (Cumulative Layout Shift)**: < 0.1

#### Métricas Adicionales
- **Time to Interactive (TTI)**: < 3.5s
- **First Contentful Paint (FCP)**: < 1.8s
- **Speed Index**: < 3.4s

### Balance Reactividad vs Performance

#### Estrategias

1. **Priorización de Contenido**
   - Cargar contenido crítico primero
   - Lazy load contenido secundario

2. **Actualizaciones Diferidas**
   - Agrupar actualizaciones cuando sea posible
   - Usar requestAnimationFrame para actualizaciones de UI

3. **Computación Asíncrona**
   - Usar Web Workers para procesamiento pesado
   - No bloquear UI thread

4. **Caching Inteligente**
   - Caché de datos frecuentemente accedidos
   - Invalidación estratégica

5. **Debouncing/Throttling**
   - Limitar operaciones frecuentes
   - Optimizar búsquedas y filtros

## Consecuencias

### Positivas
- **Performance Óptima**: Interfaz rápida y fluida
- **Reactividad**: Feedback inmediato
- **Estabilidad**: Manejo robusto de errores
- **Seguridad**: Seguridad mantenida

### Negativas
- **Complejidad**: Más código para optimizaciones
- **Mantenimiento**: Más código a mantener
- **Testing**: Más casos de prueba

### Mitigaciones
- Librerías compartidas para optimizaciones comunes
- Tests de performance automatizados
- Documentación clara de optimizaciones
- Code review para mantener calidad

## Implementación

### Herramientas

**Performance Monitoring:**
- **Performance API**: Para métricas nativas
- **Lighthouse**: Para auditorías de performance
- **WebPageTest**: Para análisis detallado

**Optimization:**
- **Webpack/Rollup**: Para bundling y code splitting
- **ImageOptim**: Para optimización de imágenes
- **CSS Minification**: Para minificar CSS

## Notas

- **Solo tecnologías nativas**: No usar frameworks externos, solo JavaScript puro (ES6+), Web Components, y APIs estándar del navegador
- **Sin Virtual DOM**: No implementar Virtual DOM completo, usar actualizaciones selectivas directas del DOM
- **Sin transpiladores complejos**: Solo usar herramientas de build mínimas (bundling, minificación) sin transformaciones complejas
- Medir performance constantemente
- Optimizar basándose en métricas reales
- Balancear reactividad con performance
- Mantener seguridad en todas las optimizaciones
- Documentar optimizaciones claramente
- **Compatibilidad**: Asegurar compatibilidad con navegadores modernos (últimas 2 versiones de Chrome, Firefox, Safari, Edge)

