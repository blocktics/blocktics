# ADR-0041: Constructor Rápido de Sitios con IA - Migraciones y MVP

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita un componente que permita crear páginas web rápidamente (en minutos) para:
1. **Migraciones desde otros CMS**: Importar contenido y estructura desde otros sistemas CMS existentes
2. **Productos Mínimos Viables (MVP)**: Crear sitios listos para mostrar al público rápidamente

Requisitos:
- Crear sitio completo en 5-10 minutos
- Usar IA para generar contenido y estructura
- Importar desde otros CMS
- Usar contenido clave como base
- Técnicamente viable y escalable
- Integración con APIs de IA (servicios de IA en la nube o locales)

## Decisión

Implementar un **Constructor Rápido de Sitios con IA** como componente del Core Opcional que permite:

1. **Generación con IA**: Usar APIs de IA para generar estructura, contenido y diseño
2. **Importación desde CMS**: Importar contenido y estructura desde otros CMS
3. **Plantillas Base**: Plantillas predefinidas para diferentes tipos de sitios
4. **Configuración Automática**: Configuración automática de componentes necesarios
5. **Optimización Automática**: Optimización automática de SEO, performance y accesibilidad

### Arquitectura del Constructor Rápido

```
┌─────────────────────────────────────────────────────────┐
│        Constructor Rápido de Sitios (Site Builder)      │
│                                                           │
│  ┌──────────────┐  ┌──────────────┐  ┌──────────────┐  │
│  │   Input      │  │   IA Engine  │  │   Generator  │  │
│  │   Sources    │  │   (AI APIs)  │  │   (Builder)  │  │
│  └──────────────┘  └──────────────┘  └──────────────┘  │
│         │                 │                 │            │
│         │  ┌─────────────┴─────────────────┘            │
│         │  │                                            │
│         ▼  ▼                                            │
│  ┌─────────────────────────────────────────────────────┐│
│  │  Content Generator (Generación de Contenido)        ││
│  │  - Texto                                             ││
│  │  - Imágenes (placeholders o generadas)               ││
│  │  - Estructura de páginas                             ││
│  └─────────────────────────────────────────────────────┘│
│                                                           │
│         │                                                 │
│         ▼                                                 │
│  ┌─────────────────────────────────────────────────────┐│
│  │  Layout Generator (Generación de Layout)            ││
│  │  - Componentes de UI                                ││
│  │  - Estructura de navegación                          ││
│  │  - Diseño responsive                                ││
│  └─────────────────────────────────────────────────────┘│
│                                                           │
│         │                                                 │
│         ▼                                                 │
│  ┌─────────────────────────────────────────────────────┐│
│  │  Configuration Generator (Generación de Config)     ││
│  │  - Temas automáticos                                ││
│  │  - SEO básico                                       ││
│  │  - Componentes necesarios                           ││
│  └─────────────────────────────────────────────────────┘│
│                                                           │
│         │                                                 │
│         ▼                                                 │
│  ┌─────────────────────────────────────────────────────┐│
│  │  Optimizer (Optimización Automática)                 ││
│  │  - Performance (Core Web Vitals)                     ││
│  │  - SEO (meta tags, sitemap)                         ││
│  │  - Accesibilidad (WCAG)                             ││
│  └─────────────────────────────────────────────────────┘│
│                                                           │
│         │                                                 │
│         ▼                                                 │
│  ┌─────────────────────────────────────────────────────┐│
│  │  Site Export (Exportación del Sitio)                ││
│  │  - Páginas creadas                                  ││
│  │  - Contenido generado                                ││
│  │  - Configuración aplicada                            ││
│  └─────────────────────────────────────────────────────┘│
└─────────────────────────────────────────────────────────┘
```

### Fuentes de Input

#### 1. Importación desde CMS

**CMS Soportados:**
- Sistemas CMS populares (XML export, REST API)
- Sistemas CMS enterprise (JSON export, REST API)
- Formatos genéricos (CSV, JSON, XML)

**Proceso de Importación:**
```java
@Service
public class CMSImporterService {
    
    public SiteImportResult importFromCMS(ImportRequest request) {
        // 1. Conectar al CMS origen
        CMSConnector connector = getConnector(request.getCmsType());
        
        // 2. Extraer contenido
        ContentExtraction extraction = connector.extractContent(request);
        
        // 3. Mapear a estructura de BlockTics
        ContentMapping mapping = mapToBlockTicsStructure(extraction);
        
        // 4. Generar estructura de sitio
        SiteStructure siteStructure = generateSiteStructure(mapping);
        
        // 5. Importar contenido
        Site site = importContent(siteStructure, mapping);
        
        // 6. Aplicar optimizaciones
        optimizeSite(site);
        
        return new SiteImportResult(site);
    }
    
    private SiteStructure generateSiteStructure(ContentMapping mapping) {
        // Analizar contenido importado
        ContentAnalysis analysis = analyzeContent(mapping);
        
        // Generar estructura sugerida
        SiteStructure structure = new SiteStructure();
        structure.setHomePage(createHomePage(analysis));
        structure.setPages(createPages(analysis));
        structure.setNavigation(createNavigation(analysis));
        structure.setTheme(suggestTheme(analysis));
        
        return structure;
    }
}
```

#### 2. Input con IA

**Fuentes de Input:**
- Descripción del sitio (texto libre)
- Contenido clave (bullet points, documentos)
- URLs de referencia (para análisis)
- Imágenes o assets

**Proceso con IA:**
```java
@Service
public class AISiteBuilderService {
    
    @Autowired
    private AIProviderService aiProviderService;
    
    public Site buildSiteFromDescription(SiteDescription description) {
        // 1. Analizar descripción con IA
        SiteAnalysis analysis = aiProviderService.analyzeSiteDescription(description);
        
        // 2. Generar estructura con IA
        SiteStructure structure = aiProviderService.generateSiteStructure(analysis);
        
        // 3. Generar contenido con IA
        Content content = aiProviderService.generateContent(structure, analysis);
        
        // 4. Generar diseño con IA
        Theme theme = aiProviderService.generateTheme(analysis);
        
        // 5. Crear sitio
        Site site = createSite(structure, content, theme);
        
        // 6. Optimizar
        optimizeSite(site);
        
        return site;
    }
}
```

#### 3. Plantillas Base

**Tipos de Plantillas:**
- Blog personal
- Portfolio profesional
- Sitio corporativo
- Tienda online (con módulo e-commerce)
- Landing page
- Wiki/Documentación

**Proceso con Plantillas:**
```java
@Service
public class TemplateSiteBuilderService {
    
    public Site buildSiteFromTemplate(TemplateRequest request) {
        // 1. Cargar plantilla
        Template template = loadTemplate(request.getTemplateId());
        
        // 2. Personalizar con contenido clave
        TemplateCustomization customization = customizeTemplate(template, request.getKeyContent());
        
        // 3. Generar sitio
        Site site = createSiteFromTemplate(customization);
        
        // 4. Aplicar optimizaciones
        optimizeSite(site);
        
        return site;
    }
}
```

### Integración con IA

#### Proveedores de IA Soportados

**APIs Externas:**
- Servicios de IA en la nube (modelos de lenguaje avanzados)
- Servicios de IA locales (modelos ejecutables localmente)

**Abstracción de Proveedores:**
```java
public interface AIProvider {
    SiteAnalysis analyzeSiteDescription(String description);
    SiteStructure generateSiteStructure(SiteAnalysis analysis);
    Content generateContent(ContentRequest request);
    Theme generateTheme(SiteAnalysis analysis);
    List<String> generateImages(ImageRequest request);
}

@Service
public class AIProviderService {
    
    private final Map<String, AIProvider> providers;
    
    public AIProvider getProvider(String providerType) {
        return providers.get(providerType);
    }
    
    public SiteAnalysis analyzeSiteDescription(String description) {
        AIProvider provider = getProvider(getConfiguredProvider());
        return provider.analyzeSiteDescription(description);
    }
}
```

**Implementación Servicio de IA en la Nube:**
```java
@Component
public class CloudAIProvider implements AIProvider {
    
    @Autowired
    private AIClient aiClient;
    
    @Override
    public SiteStructure generateSiteStructure(SiteAnalysis analysis) {
        String prompt = buildPrompt(analysis);
        
        ChatCompletionRequest request = ChatCompletionRequest.builder()
            .model(getConfiguredModel())
            .messages(List.of(
                Message.builder()
                    .role("system")
                    .content("You are a web site structure generator...")
                    .build(),
                Message.builder()
                    .role("user")
                    .content(prompt)
                    .build()
            ))
            .build();
        
        ChatCompletionResponse response = aiClient.createChatCompletion(request);
        
        return parseSiteStructure(response);
    }
    
    private String buildPrompt(SiteAnalysis analysis) {
        return String.format("""
            Generate a website structure for:
            - Type: %s
            - Purpose: %s
            - Target audience: %s
            - Key pages: %s
            
            Return a JSON structure with:
            - pages (array of page objects)
            - navigation (navigation structure)
            - components (list of UI components)
            """,
            analysis.getSiteType(),
            analysis.getPurpose(),
            analysis.getTargetAudience(),
            analysis.getKeyPages()
        );
    }
}
```

**Implementación Servicio de IA Local:**
```java
@Component
public class LocalAIProvider implements AIProvider {
    
    @Autowired
    private LocalAIClient localAIClient;
    
    @Override
    public SiteStructure generateSiteStructure(SiteAnalysis analysis) {
        String prompt = buildPrompt(analysis);
        
        GenerateRequest request = GenerateRequest.builder()
            .model(getConfiguredLocalModel())
            .prompt(prompt)
            .build();
        
        GenerateResponse response = localAIClient.generate(request);
        
        return parseSiteStructure(response);
    }
}
```

### Generación de Contenido

**Estructura de Contenido Generado:**
```java
public class GeneratedContent {
    private String title;
    private String body;
    private String metaDescription;
    private List<String> keywords;
    private String slug;
    private ContentType type;
    private Map<String, Object> metadata;
}

@Service
public class ContentGeneratorService {
    
    @Autowired
    private AIProviderService aiProviderService;
    
    public List<GeneratedContent> generateContent(SiteStructure structure) {
        List<GeneratedContent> contents = new ArrayList<>();
        
        for (PageStructure page : structure.getPages()) {
            GeneratedContent content = aiProviderService.generateContent(
                ContentRequest.builder()
                    .pageType(page.getType())
                    .title(page.getTitle())
                    .description(page.getDescription())
                    .keywords(page.getKeywords())
                    .build()
            );
            
            contents.add(content);
        }
        
        return contents;
    }
}
```

### Generación de Layout y Diseño

**Componentes de UI Generados:**
```java
public class UILayout {
    private String header;
    private String footer;
    private String navigation;
    private String sidebar;
    private List<UIComponent> components;
}

public class UIComponent {
    private String type; // "hero", "content", "gallery", "contact-form", etc.
    private Map<String, Object> props;
    private String html;
    private String css;
}

@Service
public class LayoutGeneratorService {
    
    @Autowired
    private AIProviderService aiProviderService;
    
    public UILayout generateLayout(SiteStructure structure) {
        // Generar componentes con IA
        List<UIComponent> components = aiProviderService.generateComponents(structure);
        
        // Generar HTML/CSS
        UILayout layout = new UILayout();
        layout.setHeader(generateHeader(structure));
        layout.setFooter(generateFooter(structure));
        layout.setNavigation(generateNavigation(structure));
        layout.setComponents(components);
        
        return layout;
    }
}
```

### Generación de Temas

**Tema Generado:**
```java
public class GeneratedTheme {
    private String name;
    private Map<String, String> cssVariables; // CSS custom properties
    private String primaryColor;
    private String secondaryColor;
    private String fontFamily;
    private String layout;
    private String css;
}

@Service
public class ThemeGeneratorService {
    
    @Autowired
    private AIProviderService aiProviderService;
    
    public GeneratedTheme generateTheme(SiteAnalysis analysis) {
        Theme theme = aiProviderService.generateTheme(analysis);
        
        // Aplicar a tema de BlockTics
        BlockTicsTheme blockTicsTheme = new BlockTicsTheme();
        blockTicsTheme.setName(theme.getName());
        blockTicsTheme.setCssVariables(theme.getCssVariables());
        blockTicsTheme.setCss(theme.getCss());
        
        return blockTicsTheme;
    }
}
```

### Optimización Automática

**Optimizaciones Aplicadas:**
```java
@Service
public class SiteOptimizerService {
    
    public void optimizeSite(Site site) {
        // 1. SEO
        optimizeSEO(site);
        
        // 2. Performance
        optimizePerformance(site);
        
        // 3. Accesibilidad
        optimizeAccessibility(site);
        
        // 4. Mobile
        optimizeMobile(site);
    }
    
    private void optimizeSEO(Site site) {
        // Generar meta tags
        for (Page page : site.getPages()) {
            if (page.getMetaDescription() == null) {
                page.setMetaDescription(generateMetaDescription(page));
            }
            if (page.getMetaKeywords() == null) {
                page.setMetaKeywords(extractKeywords(page));
            }
            if (page.getOpenGraphImage() == null) {
                page.setOpenGraphImage(generateOGImage(page));
            }
        }
        
        // Generar sitemap
        generateSitemap(site);
        
        // Generar robots.txt
        generateRobotsTxt(site);
    }
    
    private void optimizePerformance(Site site) {
        // Optimizar imágenes
        optimizeImages(site);
        
        // Minificar CSS/JS
        minifyAssets(site);
        
        // Lazy loading
        enableLazyLoading(site);
        
        // CDN
        configureCDN(site);
    }
    
    private void optimizeAccessibility(Site site) {
        // Validar WCAG
        validateWCAG(site);
        
        // Agregar ARIA labels
        addARIALabels(site);
        
        // Validar contraste de colores
        validateColorContrast(site);
        
        // Validar navegación por teclado
        validateKeyboardNavigation(site);
    }
}
```

### API del Constructor Rápido

**REST API:**
```java
@RestController
@RequestMapping("/api/v1/site-builder")
public class SiteBuilderController {
    
    @Autowired
    private SiteBuilderService siteBuilderService;
    
    @PostMapping("/from-description")
    public ResponseEntity<SiteBuildResult> buildFromDescription(
            @RequestBody SiteDescriptionRequest request) {
        
        Site site = siteBuilderService.buildFromDescription(request);
        return ResponseEntity.ok(new SiteBuildResult(site));
    }
    
    @PostMapping("/from-cms")
    public ResponseEntity<SiteBuildResult> buildFromCMS(
            @RequestBody CMSImportRequest request) {
        
        Site site = siteBuilderService.importFromCMS(request);
        return ResponseEntity.ok(new SiteBuildResult(site));
    }
    
    @PostMapping("/from-template")
    public ResponseEntity<SiteBuildResult> buildFromTemplate(
            @RequestBody TemplateRequest request) {
        
        Site site = siteBuilderService.buildFromTemplate(request);
        return ResponseEntity.ok(new SiteBuildResult(site));
    }
    
    @GetMapping("/templates")
    public ResponseEntity<List<Template>> getTemplates() {
        List<Template> templates = siteBuilderService.getAvailableTemplates();
        return ResponseEntity.ok(templates);
    }
    
    @GetMapping("/ai-providers")
    public ResponseEntity<List<AIProvider>> getAIProviders() {
        List<AIProvider> providers = siteBuilderService.getAvailableAIProviders();
        return ResponseEntity.ok(providers);
    }
}
```

### Frontend - Interfaz del Constructor

**Wizard de Construcción:**
```javascript
class SiteBuilderWizard {
    constructor() {
        this.steps = [
            'source-selection', // Elegir fuente (IA, CMS, Template)
            'input', // Ingresar datos
            'configuration', // Configurar opciones
            'generation', // Generar sitio
            'review', // Revisar resultado
            'publish' // Publicar
        ];
        this.currentStep = 0;
    }
    
    async renderStep(step) {
        switch (step) {
            case 'source-selection':
                return this.renderSourceSelection();
            case 'input':
                return this.renderInput();
            case 'configuration':
                return this.renderConfiguration();
            case 'generation':
                return this.renderGeneration();
            case 'review':
                return this.renderReview();
            case 'publish':
                return this.renderPublish();
        }
    }
    
    renderSourceSelection() {
        return `
            <div class="source-selection">
                <h2>¿Cómo quieres crear tu sitio?</h2>
                
                <div class="source-options">
                    <div class="option-card" data-source="ai">
                        <h3>🤖 Con IA</h3>
                        <p>Describe tu sitio y la IA lo creará</p>
                        <ul>
                            <li>✅ Descripción simple</li>
                            <li>✅ Generación automática</li>
                            <li>✅ Listo en minutos</li>
                        </ul>
                    </div>
                    
                    <div class="option-card" data-source="cms">
                        <h3>📥 Importar desde CMS</h3>
                        <p>Importa contenido desde otros sistemas CMS</p>
                        <ul>
                            <li>✅ Migración rápida</li>
                            <li>✅ Contenido existente</li>
                            <li>✅ Estructura preservada</li>
                        </ul>
                    </div>
                    
                    <div class="option-card" data-source="template">
                        <h3>📋 Usar Plantilla</h3>
                        <p>Elige una plantilla y personalízala</p>
                        <ul>
                            <li>✅ Plantillas predefinidas</li>
                            <li>✅ Personalización fácil</li>
                            <li>✅ Listo para usar</li>
                        </ul>
                    </div>
                </div>
            </div>
        `;
    }
    
    async buildFromDescription(description) {
        // Mostrar progreso
        this.showProgress('Generando sitio con IA...');
        
        try {
            // Llamar a API
            const response = await fetch('/api/v1/site-builder/from-description', {
                method: 'POST',
                headers: {
                    'Content-Type': 'application/json',
                    'Authorization': `Bearer ${this.token}`
                },
                body: JSON.stringify({
                    description: description,
                    aiProvider: this.selectedAIProvider,
                    options: this.options
                })
            });
            
            const result = await response.json();
            
            // Mostrar resultado
            this.showResult(result.site);
            
        } catch (error) {
            this.showError(error);
        }
    }
    
    async importFromCMS(cmsType, connectionInfo) {
        // Mostrar progreso
        this.showProgress('Importando desde CMS...');
        
        try {
            // Llamar a API
            const response = await fetch('/api/v1/site-builder/from-cms', {
                method: 'POST',
                headers: {
                    'Content-Type': 'application/json',
                    'Authorization': `Bearer ${this.token}`
                },
                body: JSON.stringify({
                    cmsType: cmsType,
                    connectionInfo: connectionInfo,
                    options: this.options
                })
            });
            
            const result = await response.json();
            
            // Mostrar resultado
            this.showResult(result.site);
            
        } catch (error) {
            this.showError(error);
        }
    }
}
```

### Modelo de Datos

**Tabla de Construcciones:**
```sql
CREATE TABLE site_builds (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID NOT NULL REFERENCES instances(id) ON DELETE CASCADE,
    organization_id UUID REFERENCES organizations(id) ON DELETE SET NULL,
    site_id UUID REFERENCES sites(id) ON DELETE SET NULL,
    build_type VARCHAR(50) NOT NULL, -- 'AI', 'CMS_IMPORT', 'TEMPLATE'
    source_type VARCHAR(50), -- 'CLOUD_AI', 'LOCAL_AI', 'CMS_IMPORT', etc.
    source_config JSONB, -- Configuración de la fuente
    input_data JSONB, -- Datos de entrada (descripción, contenido, etc.)
    generated_structure JSONB, -- Estructura generada
    generated_content JSONB, -- Contenido generado
    generated_theme JSONB, -- Tema generado
    optimization_results JSONB, -- Resultados de optimización
    status VARCHAR(50) NOT NULL DEFAULT 'PENDING', -- 'PENDING', 'GENERATING', 'COMPLETED', 'FAILED'
    progress INTEGER NOT NULL DEFAULT 0, -- 0-100
    error_message TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version_number INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT site_builds_type_check CHECK (build_type IN ('AI', 'CMS_IMPORT', 'TEMPLATE'))
);

CREATE INDEX idx_site_builds_instance ON site_builds(instance_id);
CREATE INDEX idx_site_builds_site ON site_builds(site_id);
CREATE INDEX idx_site_builds_status ON site_builds(status);
CREATE INDEX idx_site_builds_type ON site_builds(build_type);
```

### Configuración

**Configuración de IA:**
```yaml
site-builder:
  ai:
    default-provider: cloud_ai # cloud_ai, local_ai
    providers:
      cloud_ai:
        enabled: true
        api-key: ${AI_API_KEY}
        model: ${AI_MODEL}
        max-tokens: 4000
        temperature: 0.7
      local_ai:
        enabled: true
        url: ${LOCAL_AI_URL}
        model: ${LOCAL_AI_MODEL}
```

## Consecuencias

### Positivas
- **Rapidez**: Crear sitios en minutos
- **Facilidad**: No requiere conocimiento técnico avanzado
- **Migración Simplificada**: Migrar desde otros CMS fácilmente
- **MVP Rápido**: Crear productos mínimos viables rápidamente
- **Escalable**: Soporta múltiples proveedores de IA

### Negativas
- **Complejidad**: Sistema complejo de implementar
- **Dependencia de IA**: Requiere APIs de IA o infraestructura local
- **Costo**: APIs de IA pueden ser costosas
- **Calidad Variable**: Calidad depende del proveedor de IA

### Mitigaciones
- Soporte para servicios de IA locales
- Caché de resultados de IA
- Plantillas predefinidas como alternativa
- Validación y revisión de contenido generado

## Implementación

### Fase 1: Importación desde CMS
- Conectores para sistemas CMS populares
- Mapeo de contenido a estructura de BlockTics
- Generación de estructura básica

### Fase 2: Plantillas Base
- Plantillas predefinidas
- Personalización con contenido clave
- Optimización automática

### Fase 3: Integración con IA
- Soporte para servicios de IA en la nube
- Soporte para servicios de IA locales
- Generación de contenido y estructura

### Fase 4: Optimización Automática
- SEO automático
- Performance automático
- Accesibilidad automática

## Notas

- Componente del Core Opcional (deshabilitable)
- Soporte para múltiples proveedores de IA
- Plantillas como alternativa sin IA
- Validación y revisión de contenido generado
- Caché de resultados para optimizar costos

