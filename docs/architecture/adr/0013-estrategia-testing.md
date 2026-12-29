# ADR-0013: Estrategia de Testing Comprehensivo

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita estar fuertemente testeado para asegurar calidad, robustez y confiabilidad. Necesitamos una estrategia de testing comprehensiva que cubra todas las capas de la aplicación: frontend, backend, APIs, integración, y end-to-end.

Requisitos:
- Testing fuerte en todo el código
- Cobertura comprehensiva
- Tests automatizados
- Tests en diferentes niveles (unit, integration, e2e)
- CI/CD integration

## Decisión

Implementar una **estrategia de testing multi-nivel** con tests automatizados en todas las capas, usando herramientas apropiadas para cada contexto.

### Pirámide de Testing

```
         ┌─────────┐
         │   E2E   │  (Pocos, críticos)
         ├─────────┤
        ┌┴─────────┴┐
        │Integration│  (Algunos, importantes)
        ├───────────┤
       ┌┴───────────┴┐
       │   Unit      │  (Muchos, fundamentales)
       └─────────────┘
```

### 1. Unit Tests (Base)

**Backend (Java):**
- **JUnit 5**: Framework de testing
- **Mockito**: Para mocking
- **AssertJ**: Para assertions más legibles
- **Cobertura objetivo**: 80%+

**Frontend (JavaScript):**
- **Jest** o **Vitest**: Framework de testing
- **Testing Library**: Para testing de componentes
- **jsdom**: Para DOM simulation
- **Cobertura objetivo**: 80%+

**Estructura:**
```java
// Backend example
@Test
void testCreateContent() {
    // Given
    ContentDTO contentDTO = new ContentDTO("Title", "Body");
    
    // When
    Content content = contentService.create(contentDTO);
    
    // Then
    assertThat(content).isNotNull();
    assertThat(content.getTitle()).isEqualTo("Title");
}
```

```javascript
// Frontend example
describe('Button Component', () => {
    test('renders with text', () => {
        const button = new Button('Click me', () => {});
        const element = button.render();
        expect(element.textContent).toBe('Click me');
    });
    
    test('calls onClick when clicked', () => {
        const onClick = jest.fn();
        const button = new Button('Click', onClick);
        const element = button.render();
        element.click();
        expect(onClick).toHaveBeenCalledTimes(1);
    });
});
```

### 2. Integration Tests

**Backend:**
- **Spring Boot Test**: Para testing de integración
- **Testcontainers**: Para bases de datos reales en tests
- **@SpringBootTest**: Para cargar contexto completo
- **@WebMvcTest**: Para testing de controllers

**Ejemplo:**
```java
@SpringBootTest
@AutoConfigureMockMvc
class ContentControllerIntegrationTest {
    
    @Autowired
    private MockMvc mockMvc;
    
    @Test
    void testCreateContent() throws Exception {
        mockMvc.perform(post("/api/v1/content")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Test\",\"body\":\"Body\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("Test"));
    }
}
```

**Frontend:**
- Tests de integración entre componentes
- Tests de API calls
- Tests de event bus

**Ejemplo:**
```javascript
describe('Microfrontend Integration', () => {
    test('communicates via event bus', () => {
        const eventBus = new EventBus();
        const module1 = new Microfrontend1();
        const module2 = new Microfrontend2();
        
        module1.mount(container1, eventBus);
        module2.mount(container2, eventBus);
        
        module1.emit('user:updated', { id: 1 });
        
        // Verify module2 received event
        expect(module2.state.userId).toBe(1);
    });
});
```

### 3. API Tests

**REST API:**
- **RestAssured**: Para testing de APIs REST
- **Contract Testing**: Para validar contratos de API

**GraphQL API:**
- **GraphQL Test**: Testing específico de GraphQL
- **Schema Testing**: Validar schema

**Ejemplo:**
```java
@Test
void testRestApi() {
    given()
        .contentType(ContentType.JSON)
        .body("{ \"title\": \"Test\" }")
    .when()
        .post("/api/v1/content")
    .then()
        .statusCode(201)
        .body("title", equalTo("Test"));
}
```

### 4. End-to-End Tests

**Herramientas:**
- **Playwright** o **Cypress**: Para E2E testing
- **Selenium**: Alternativa

**Estrategia:**
- Tests de flujos críticos
- Tests de usuario principales
- Tests de integración entre microfrontends

**Ejemplo:**
```javascript
// Playwright example
test('user can create content', async ({ page }) => {
    await page.goto('/content-manager');
    await page.fill('[name="title"]', 'Test Title');
    await page.fill('[name="body"]', 'Test Body');
    await page.click('button[type="submit"]');
    
    await expect(page.locator('.success-message')).toBeVisible();
});
```

### 5. Contract Tests

**Pact** o **Contract Testing:**
- Validar contratos entre frontend y backend
- Validar contratos entre microservicios
- Prevenir breaking changes

### 6. Performance Tests

**Herramientas:**
- **JMeter**: Para load testing
- **Gatling**: Para performance testing
- **k6**: Alternativa moderna

**Métricas:**
- Response time
- Throughput
- Error rate
- Resource usage

### 7. Security Tests

**OWASP Testing:**
- **OWASP ZAP**: Para security scanning
- Tests de vulnerabilidades comunes
- Tests de autenticación y autorización

### Testing Strategy por Capa

#### Frontend (VanillaJS)

**Unit Tests:**
- Componentes individuales
- Utilidades
- Helpers
- Event handlers

**Integration Tests:**
- Comunicación entre componentes
- Event bus
- API calls
- Routing

**E2E Tests:**
- Flujos de usuario completos
- Interacción entre microfrontends

#### Backend (Java/Spring Boot)

**Unit Tests:**
- Services
- Repositories (con mocks)
- Validators
- Business logic

**Integration Tests:**
- Controllers
- Database operations
- External service calls
- Security

**E2E Tests:**
- Flujos completos de API
- Autenticación completa
- Workflows complejos

### Cobertura de Código

**Herramientas:**
- **JaCoCo**: Para Java
- **Istanbul/nyc**: Para JavaScript

**Objetivos:**
- Unit tests: 80%+
- Integration tests: 70%+
- Critical paths: 100%

### CI/CD Integration

**Pipeline:**
1. **Lint**: Validar código
2. **Unit Tests**: Tests rápidos
3. **Integration Tests**: Tests más lentos
4. **E2E Tests**: Tests completos
5. **Coverage Report**: Generar reporte
6. **Security Scan**: Escanear vulnerabilidades

**Herramientas:**
- **GitLab CI/CD**: Para CI/CD
- **GitHub Actions**: Alternativa
- **Jenkins**: Alternativa

### Test Data Management

**Estrategia:**
- **Fixtures**: Datos de prueba reutilizables
- **Factories**: Para generar datos de prueba
- **Testcontainers**: Para bases de datos limpias
- **Isolation**: Cada test con datos independientes

### Mocking y Stubbing

**Backend:**
- **Mockito**: Para mocking
- **WireMock**: Para stubbing de servicios externos
- **Testcontainers**: Para servicios reales cuando sea necesario

**Frontend:**
- **MSW (Mock Service Worker)**: Para mocking de APIs
- **Jest mocks**: Para funciones y módulos

### Test Organization

**Estructura:**
```
project/
├── src/
│   ├── main/
│   └── test/
│       ├── unit/
│       ├── integration/
│       └── e2e/
├── frontend/
│   └── tests/
│       ├── unit/
│       ├── integration/
│       └── e2e/
```

## Consecuencias

### Positivas
- **Calidad**: Código más robusto y confiable
- **Confianza**: Cambios seguros con tests
- **Documentación**: Tests sirven como documentación
- **Refactoring**: Fácil refactorizar con tests
- **Detección temprana**: Bugs detectados antes de producción

### Negativas
- **Tiempo de desarrollo**: Más tiempo escribiendo tests
- **Mantenimiento**: Tests deben mantenerse actualizados
- **Complejidad**: Más complejidad en el pipeline

### Mitigaciones
- Tests como parte del desarrollo (TDD cuando sea posible)
- Automatizar todo lo posible
- Priorizar tests críticos
- Code review incluye revisión de tests

## Implementación

### Configuración

**Backend (pom.xml o build.gradle):**
```xml
<dependencies>
    <dependency>
        <groupId>org.junit.jupiter</groupId>
        <artifactId>junit-jupiter</artifactId>
        <scope>test</scope>
    </dependency>
    <dependency>
        <groupId>org.mockito</groupId>
        <artifactId>mockito-core</artifactId>
        <scope>test</scope>
    </dependency>
</dependencies>
```

**Frontend (package.json):**
```json
{
  "devDependencies": {
    "vitest": "^1.0.0",
    "@testing-library/dom": "^9.0.0",
    "jsdom": "^22.0.0"
  }
}
```

## Notas

- Testing debe ser parte integral del desarrollo
- TDD cuando sea posible para código crítico
- Mantener tests rápidos y confiables
- Revisar y actualizar tests regularmente
- Documentar estrategias de testing por componente

