# Guía de Extensión del Portal - BlockTics

Esta guía explica cómo extender el portal de BlockTics sin necesidad de código complejo, principalmente a través de configuración y temas.

## Visión General

BlockTics está diseñado para ser extensible desde la interfaz de administración, permitiendo personalizar y extender el comportamiento del portal sin necesidad de desarrollo complejo.

## Extensión a través de Configuración

### 1. Configuración de Comportamiento

#### UI Configuration
- Personalizar layouts
- Configurar componentes
- Modificar navegación
- Ajustar responsive breakpoints

#### Behavior Configuration
- Configurar acciones de usuario
- Personalizar validaciones
- Modificar notificaciones
- Ajustar workflows

#### Integration Configuration
- Configurar APIs externas
- Configurar webhooks
- Ajustar SSO
- Personalizar integraciones

### 2. Configuración de Temas

#### Variables CSS
- Personalizar colores
- Ajustar tipografía
- Modificar espaciado
- Configurar layout

#### CSS Personalizado
- Agregar CSS adicional
- Personalizar componentes
- Modificar animaciones
- Ajustar responsive

## Extensión a través de APIs

### REST API

El frontend consume las APIs definidas para obtener datos:

```javascript
// Ejemplo: Obtener contenido
const response = await fetch('/api/v1/contents?pageId=uuid');
const contents = await response.json();

// Ejemplo: Crear contenido
const response = await fetch('/api/v1/contents', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(contentData)
});
```

### GraphQL API

```javascript
// Ejemplo: Query GraphQL
const query = `
    query GetContents($pageId: ID!) {
        contents(pageId: $pageId) {
            id
            title
            body
            status
        }
    }
`;

const response = await fetch('/graphql', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ query, variables: { pageId: 'uuid' } })
});
```

## Resiliencia del Frontend

### Manejo de Servicios Caídos

El frontend debe manejar situaciones donde los servicios estén caídos:

```javascript
// Ejemplo: Manejo de errores con fallback
class ResilientApiClient {
    async getContent(id) {
        try {
            const response = await fetch(`/api/v1/contents/${id}`);
            if (!response.ok) throw new Error('Service unavailable');
            return await response.json();
        } catch (error) {
            // Intentar desde caché local
            const cached = this.getFromLocalCache(id);
            if (cached) {
                return { ...cached, stale: true, warning: 'Showing cached content' };
            }
            throw error;
        }
    }
    
    getFromLocalCache(id) {
        const cached = localStorage.getItem(`content:${id}`);
        if (cached) {
            return JSON.parse(cached);
        }
        return null;
    }
    
    saveToLocalCache(id, data) {
        localStorage.setItem(`content:${id}`, JSON.stringify(data));
    }
}
```

### Caché Local

```javascript
// Caché local para resiliencia
class LocalCache {
    constructor() {
        this.cache = new Map();
        this.defaultTTL = 3600000; // 1 hora
    }
    
    set(key, value, ttl = this.defaultTTL) {
        const expiry = Date.now() + ttl;
        this.cache.set(key, { value, expiry });
        
        // También guardar en localStorage para persistencia
        localStorage.setItem(key, JSON.stringify({ value, expiry }));
    }
    
    get(key) {
        // Intentar desde memoria
        const cached = this.cache.get(key);
        if (cached && cached.expiry > Date.now()) {
            return cached.value;
        }
        
        // Intentar desde localStorage
        const stored = localStorage.getItem(key);
        if (stored) {
            const { value, expiry } = JSON.parse(stored);
            if (expiry > Date.now()) {
                this.cache.set(key, { value, expiry });
                return value;
            }
        }
        
        return null;
    }
}
```

## Export/Import de Configuraciones

### Exportar Configuración

```javascript
// Exportar configuración a JSON
async function exportConfiguration() {
    const response = await fetch('/api/v1/admin/export-import/export');
    const blob = await response.blob();
    const url = window.URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = 'blocktics-config-export.json';
    a.click();
}
```

### Importar Configuración

```javascript
// Importar configuración desde JSON
async function importConfiguration(file) {
    const formData = new FormData();
    formData.append('file', file);
    
    const response = await fetch('/api/v1/admin/export-import/import', {
        method: 'POST',
        body: formData
    });
    
    const result = await response.json();
    return result;
}
```

## Documentación de APIs

### OpenAPI/Swagger

La documentación de APIs REST está disponible en:
- `/swagger-ui.html` - Interfaz Swagger UI
- `/api-docs` - Documentación OpenAPI en JSON

### GraphQL Playground

La documentación de GraphQL está disponible en:
- `/graphql-playground` - Interfaz GraphQL Playground
- Schema introspection disponible

## Referencias

- [ADR-0019: Sistema de Configuración Extensible](../architecture/adr/0019-configuracion-extensible-admin.md)
- [ADR-0020: Sistema de Temas Configurables](../architecture/adr/0020-sistema-temas-configurables.md)
- [ADR-0021: Export/Import de Configuraciones](../architecture/adr/0021-export-import-configuraciones.md)
- [ADR-0025: Resiliencia con Caché](../architecture/adr/0025-resiliencia-cache-fallback.md)

