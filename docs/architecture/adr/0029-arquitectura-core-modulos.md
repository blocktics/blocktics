# ADR-0029: Arquitectura de Core Básico, Core Opcional y Módulos Extensibles

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics debe adaptarse a cualquier proyecto, desde pequeños hasta empresariales. Necesitamos definir una arquitectura de componentes que permita tener un core básico innegociable, un core opcional deshabilitable, y módulos extensibles para lógica de negocio específica.

Requisitos:
- Core básico: Siempre presente, innegociable
- Core opcional: Puede deshabilitarse en BD y funcionalmente
- Módulos extensibles: Para lógica de negocio específica
- Panel de administración: Para listar y gestionar componentes
- Soporte en base de datos: Para gestionar componentes y su estado

## Decisión

Implementar **arquitectura de componentes** con **core básico**, **core opcional** y **módulos extensibles**, con gestión desde base de datos y panel de administración.

### Arquitectura de Componentes

```
┌─────────────────────────────────────┐
│   Core Básico (Innegociable)        │
│   - Gestión de Contenido            │
│   - Gestión de Usuarios             │
│   - APIs Base                        │
│   - Autenticación                   │
│   - Configuración Base              │
└─────────────────────────────────────┘
           │
           ▼
┌─────────────────────────────────────┐
│   Core Opcional (Deshabilitable)     │
│   - Versionamiento                  │
│   - Auditoría                        │
│   - Búsqueda Avanzada               │
│   - Workflows                       │
│   - Notificaciones                  │
└─────────────────────────────────────┘
           │
           ▼
┌─────────────────────────────────────┐
│   Módulos Extensibles                │
│   - E-commerce                      │
│   - Blog                            │
│   - Wiki                           │
│   - Analytics                       │
│   - Integraciones Específicas       │
└─────────────────────────────────────┘
```

### Categorías de Componentes

#### 1. Core Básico (CORE_BASIC)
**Características:**
- Siempre presente, innegociable
- No puede deshabilitarse
- Funcionalidades esenciales del CMS
- Base para todos los proyectos

**Componentes:**
- Gestión de Contenido (CRUD básico)
- Gestión de Usuarios (integración con Keycloak)
- APIs Base (REST y GraphQL)
- Autenticación y Autorización
- Configuración Base
- Gestión de Instancias/Organizaciones/Sitios/Páginas

#### 2. Core Opcional (CORE_OPTIONAL)
**Características:**
- Puede deshabilitarse en BD y funcionalmente
- Funcionalidades avanzadas del CMS
- Útiles para proyectos empresariales
- Desactivables para proyectos pequeños

**Componentes:**
- Versionamiento de Contenido
- Auditoría y Seguimiento
- Búsqueda Avanzada (OpenSearch)
- Workflows de Aprobación
- Notificaciones
- Export/Import de Configuraciones
- Backups Automáticos
- Constructor Rápido de Sitios con IA (para migraciones y MVP)

#### 3. Módulos Extensibles (MODULE)
**Características:**
- Desarrollados para lógica de negocio específica
- Registrados dinámicamente
- Pueden habilitarse/deshabilitarse por proyecto
- Independientes entre sí

**Componentes:**
- E-commerce
- Blog
- Wiki
- Analytics
- Integraciones específicas (CRM, ERP, etc.)
- Custom modules

### Modelo de Datos

#### Tabla de Componentes

```sql
CREATE TABLE components (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE,
    organization_id UUID REFERENCES organizations(id) ON DELETE SET NULL,
    site_id UUID REFERENCES sites(id) ON DELETE SET NULL,
    code VARCHAR(100) NOT NULL, -- Código único del componente
    name VARCHAR(255) NOT NULL,
    description TEXT,
    type VARCHAR(50) NOT NULL, -- CORE_BASIC, CORE_OPTIONAL, MODULE
    category VARCHAR(100), -- CONTENT, USER, SEARCH, WORKFLOW, etc.
    version VARCHAR(50) NOT NULL, -- Versión del componente
    is_enabled BOOLEAN NOT NULL DEFAULT true, -- Habilitado/Deshabilitado
    is_required BOOLEAN NOT NULL DEFAULT false, -- Requerido (solo para CORE_BASIC)
    config JSONB, -- Configuración específica del componente
    dependencies JSONB, -- Componentes de los que depende
    -- Ejemplo: {"dependencies": ["content-management", "user-management"]}
    metadata JSONB, -- Metadata adicional
    -- Ejemplo: {"author": "BlockTics Team", "license": "MIT", "homepage": "..."}
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version_number INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT components_code_unique UNIQUE (instance_id, organization_id, site_id, code),
    CONSTRAINT components_type_check CHECK (type IN ('CORE_BASIC', 'CORE_OPTIONAL', 'MODULE')),
    CONSTRAINT components_required_check CHECK (
        (type = 'CORE_BASIC' AND is_required = true) OR
        (type != 'CORE_BASIC')
    )
);

CREATE INDEX idx_components_instance ON components(instance_id);
CREATE INDEX idx_components_organization ON components(organization_id);
CREATE INDEX idx_components_site ON components(site_id);
CREATE INDEX idx_components_type ON components(type);
CREATE INDEX idx_components_enabled ON components(is_enabled);
CREATE INDEX idx_components_code ON components(code);
```

#### Tabla de Estado de Componentes

```sql
CREATE TABLE component_states (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    component_id UUID NOT NULL REFERENCES components(id) ON DELETE CASCADE,
    instance_id UUID REFERENCES instances(id) ON DELETE CASCADE,
    organization_id UUID REFERENCES organizations(id) ON DELETE SET NULL,
    site_id UUID REFERENCES sites(id) ON DELETE SET NULL,
    is_enabled BOOLEAN NOT NULL DEFAULT true,
    config JSONB, -- Configuración específica por nivel
    metadata JSONB,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    CONSTRAINT component_states_unique UNIQUE (component_id, instance_id, organization_id, site_id)
);

CREATE INDEX idx_component_states_component ON component_states(component_id);
CREATE INDEX idx_component_states_instance ON component_states(instance_id);
CREATE INDEX idx_component_states_enabled ON component_states(is_enabled);
```

#### Componentes Predefinidos

```sql
-- Core Básico (siempre presente)
INSERT INTO components (code, name, type, is_enabled, is_required, category) VALUES
('content-management', 'Content Management', 'CORE_BASIC', true, true, 'CONTENT'),
('user-management', 'User Management', 'CORE_BASIC', true, true, 'USER'),
('api-base', 'API Base', 'CORE_BASIC', true, true, 'API'),
('authentication', 'Authentication', 'CORE_BASIC', true, true, 'SECURITY'),
('configuration', 'Configuration', 'CORE_BASIC', true, true, 'CONFIG'),
('hierarchy', 'Hierarchy Management', 'CORE_BASIC', true, true, 'HIERARCHY');

-- Core Opcional (deshabilitable)
INSERT INTO components (code, name, type, is_enabled, is_required, category) VALUES
('versioning', 'Content Versioning', 'CORE_OPTIONAL', true, false, 'CONTENT'),
('audit', 'Audit and Tracking', 'CORE_OPTIONAL', true, false, 'AUDIT'),
('advanced-search', 'Advanced Search', 'CORE_OPTIONAL', true, false, 'SEARCH'),
('workflows', 'Workflows', 'CORE_OPTIONAL', true, false, 'WORKFLOW'),
('notifications', 'Notifications', 'CORE_OPTIONAL', true, false, 'NOTIFICATION'),
('export-import', 'Export/Import', 'CORE_OPTIONAL', true, false, 'DATA'),
('backups', 'Backups', 'CORE_OPTIONAL', true, false, 'DATA');

-- Módulos Extensibles (ejemplos)
INSERT INTO components (code, name, type, is_enabled, is_required, category) VALUES
('ecommerce', 'E-commerce', 'MODULE', false, false, 'COMMERCE'),
('blog', 'Blog', 'MODULE', false, false, 'CONTENT'),
('wiki', 'Wiki', 'MODULE', false, false, 'CONTENT'),
('analytics', 'Analytics', 'MODULE', false, false, 'ANALYTICS');
```

### Panel de Administración

#### Gestión de Componentes

**Interfaz:**
```
Admin Panel → Components
├── Core Básico
│   ├── Content Management [Enabled] [Required]
│   ├── User Management [Enabled] [Required]
│   └── ...
├── Core Opcional
│   ├── Versioning [Enabled] [Toggle]
│   ├── Audit [Enabled] [Toggle]
│   ├── Advanced Search [Disabled] [Toggle]
│   └── ...
└── Módulos Extensibles
    ├── E-commerce [Disabled] [Install/Enable]
    ├── Blog [Disabled] [Install/Enable]
    └── ...
```

**Características:**
- Listar componentes por categoría
- Habilitar/Deshabilitar componentes opcionales
- Instalar/Desinstalar módulos
- Configurar componentes
- Ver dependencias
- Ver estado de componentes

### API de Gestión de Componentes

```java
@RestController
@RequestMapping("/api/v1/admin/components")
public class ComponentController {
    
    @GetMapping
    public ResponseEntity<List<ComponentDTO>> getComponents(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String category) {
        
        List<Component> components = componentService.getComponents(type, category);
        return ResponseEntity.ok(components.stream()
            .map(this::toDTO)
            .collect(Collectors.toList()));
    }
    
    @GetMapping("/{code}")
    public ResponseEntity<ComponentDTO> getComponent(@PathVariable String code) {
        Component component = componentService.getComponent(code);
        return ResponseEntity.ok(toDTO(component));
    }
    
    @PutMapping("/{code}/enable")
    public ResponseEntity<ComponentDTO> enableComponent(@PathVariable String code) {
        Component component = componentService.enableComponent(code);
        return ResponseEntity.ok(toDTO(component));
    }
    
    @PutMapping("/{code}/disable")
    public ResponseEntity<ComponentDTO> disableComponent(@PathVariable String code) {
        Component component = componentService.disableComponent(code);
        return ResponseEntity.ok(toDTO(component));
    }
    
    @PostMapping("/{code}/install")
    public ResponseEntity<ComponentDTO> installModule(@PathVariable String code) {
        Component component = componentService.installModule(code);
        return ResponseEntity.ok(toDTO(component));
    }
    
    @PostMapping("/{code}/uninstall")
    public ResponseEntity<Void> uninstallModule(@PathVariable String code) {
        componentService.uninstallModule(code);
        return ResponseEntity.ok().build();
    }
}
```

### Servicio de Componentes

```java
@Service
public class ComponentService {
    
    @Autowired
    private ComponentRepository componentRepository;
    
    @Autowired
    private ComponentRegistry componentRegistry;
    
    public List<Component> getComponents(String type, String category) {
        Specification<Component> spec = Specification.where(null);
        
        if (type != null) {
            spec = spec.and((root, query, cb) -> 
                cb.equal(root.get("type"), ComponentType.valueOf(type)));
        }
        
        if (category != null) {
            spec = spec.and((root, query, cb) -> 
                cb.equal(root.get("category"), category));
        }
        
        return componentRepository.findAll(spec);
    }
    
    public Component enableComponent(String code) {
        Component component = getComponent(code);
        
        if (component.getType() == ComponentType.CORE_BASIC) {
            throw new BusinessException("CANNOT_DISABLE_CORE_BASIC", 
                "Core basic components cannot be disabled");
        }
        
        // Validar dependencias
        validateDependencies(component);
        
        component.setEnabled(true);
        component = componentRepository.save(component);
        
        // Registrar componente en runtime
        componentRegistry.register(component);
        
        return component;
    }
    
    public Component disableComponent(String code) {
        Component component = getComponent(code);
        
        if (component.getType() == ComponentType.CORE_BASIC) {
            throw new BusinessException("CANNOT_DISABLE_CORE_BASIC", 
                "Core basic components cannot be disabled");
        }
        
        // Validar que no hay dependencias activas
        validateNoActiveDependencies(component);
        
        component.setEnabled(false);
        component = componentRepository.save(component);
        
        // Desregistrar componente en runtime
        componentRegistry.unregister(component);
        
        return component;
    }
    
    public Component installModule(String code) {
        // Verificar que el módulo existe
        ComponentDefinition definition = componentRegistry.getDefinition(code);
        if (definition == null) {
            throw new BusinessException("MODULE_NOT_FOUND", 
                "Module not found: " + code);
        }
        
        // Validar dependencias
        validateDependencies(definition);
        
        // Crear componente
        Component component = new Component();
        component.setCode(code);
        component.setName(definition.getName());
        component.setType(ComponentType.MODULE);
        component.setEnabled(true);
        component.setDependencies(definition.getDependencies());
        
        component = componentRepository.save(component);
        
        // Registrar y inicializar módulo
        componentRegistry.register(component);
        componentRegistry.initialize(component);
        
        return component;
    }
    
    public void uninstallModule(String code) {
        Component component = getComponent(code);
        
        if (component.getType() != ComponentType.MODULE) {
            throw new BusinessException("NOT_A_MODULE", 
                "Component is not a module");
        }
        
        // Validar que no hay dependencias activas
        validateNoActiveDependencies(component);
        
        // Desregistrar y limpiar módulo
        componentRegistry.unregister(component);
        componentRegistry.cleanup(component);
        
        // Eliminar componente
        componentRepository.delete(component);
    }
    
    private void validateDependencies(Component component) {
        List<String> dependencies = component.getDependencies();
        if (dependencies == null || dependencies.isEmpty()) {
            return;
        }
        
        for (String depCode : dependencies) {
            Component dep = componentRepository.findByCode(depCode)
                .orElseThrow(() -> new BusinessException("DEPENDENCY_NOT_FOUND", 
                    "Dependency not found: " + depCode));
            
            if (!dep.isEnabled()) {
                throw new BusinessException("DEPENDENCY_DISABLED", 
                    "Dependency is disabled: " + depCode);
            }
        }
    }
}
```

### Sistema de Registro de Componentes

```java
@Service
public class ComponentRegistry {
    
    private final Map<String, ComponentInstance> registeredComponents = new ConcurrentHashMap<>();
    
    public void register(Component component) {
        ComponentInstance instance = createComponentInstance(component);
        registeredComponents.put(component.getCode(), instance);
    }
    
    public void unregister(Component component) {
        ComponentInstance instance = registeredComponents.remove(component.getCode());
        if (instance != null) {
            instance.stop();
        }
    }
    
    public void initialize(Component component) {
        ComponentInstance instance = registeredComponents.get(component.getCode());
        if (instance != null) {
            instance.initialize();
        }
    }
    
    public void cleanup(Component component) {
        ComponentInstance instance = registeredComponents.get(component.getCode());
        if (instance != null) {
            instance.cleanup();
        }
    }
    
    public boolean isEnabled(String code) {
        ComponentInstance instance = registeredComponents.get(code);
        return instance != null && instance.isEnabled();
    }
    
    public List<ComponentInstance> getEnabledComponents() {
        return registeredComponents.values().stream()
            .filter(ComponentInstance::isEnabled)
            .collect(Collectors.toList());
    }
}
```

## Consecuencias

### Positivas
- **Flexibilidad**: Adaptable a proyectos pequeños y empresariales
- **Escalabilidad**: Agregar/quitar funcionalidades según necesidad
- **Mantenibilidad**: Componentes independientes
- **Personalización**: Personalizar por proyecto

### Negativas
- **Complejidad**: Sistema más complejo de gestionar
- **Dependencias**: Necesita gestión de dependencias
- **Testing**: Más casos de prueba para combinaciones

### Mitigaciones
- Validación de dependencias automática
- Panel de administración intuitivo
- Documentación clara de componentes
- Tests automatizados de componentes

## Implementación

### Herramientas

**Backend:**
- **Spring Boot**: Para gestión de componentes
- **Component Registry**: Para registro dinámico
- **Database**: Para persistencia de estado

**Frontend:**
- **Admin Panel**: Para gestión de componentes
- **Component List**: Para listar componentes

## Notas

- Core básico nunca puede deshabilitarse
- Validar dependencias antes de habilitar/deshabilitar
- Componentes deben ser independientes
- Documentar cada componente claramente

