# Los Principios de BlockTics

## Misión

**BlockTics** es un **headless CMS modular y extensible** diseñado para ser un core reutilizable que puede ser extendido con componentes pequeños y especializados. Nuestro objetivo es proporcionar una solución sólida, escalable y adaptable que se ajuste a cualquier proyecto, desde pequeños hasta empresariales, sin comprometer calidad, rendimiento o seguridad.

## Visión

Ser la plataforma CMS de referencia que combina la **robustez empresarial** con la **simplicidad de uso**, permitiendo a desarrolladores y organizaciones crear, gestionar y escalar sus soluciones digitales de forma eficiente, segura y mantenible.

---

## Fundamentos y Principios

### 1. Modularidad y Extensibilidad

**Principio:** Cada componente es independiente y autocontenido, con interfaces claras entre módulos.

**Por qué importa:**
- Permite agregar funcionalidades sin modificar el core
- Facilita el mantenimiento y la evolución del sistema
- Reduce el acoplamiento y aumenta la cohesión

**Cómo lo aplicamos:**
- Modular monolith con apps instalables (interfaz `PlatformApp`)
- Sistema de contratos de plataforma (`PlatformApp`, `PlatformAPI`)
- APIs públicas estables
- Core Básico (innegociable) + Core Opcional (deshabilitable) + Apps Extensibles

---

### 2. Seguridad por Diseño

**Principio:** La seguridad no es una opción, es un requisito fundamental en cada capa del sistema.

**Por qué importa:**
- Protege los datos de usuarios y organizaciones
- Cumple con estándares OWASP
- Minimiza el impacto de ataques y robos de base de datos

**Cómo lo aplicamos:**
- Autenticación nativa con MFA y autorización robusta
- Validación de entrada en todas las capas
- Encriptación selectiva de datos sensibles (claves únicas por registro)
- Rate limiting y protección DDoS
- Principio de menor privilegio

---

### 3. Escalabilidad Horizontal

**Principio:** El sistema está diseñado para crecer horizontalmente, no solo verticalmente.

**Por qué importa:**
- Permite adaptarse a proyectos pequeños y grandes
- Facilita el crecimiento sin reescribir código
- Optimiza el uso de recursos

**Cómo lo aplicamos:**
- Único desplegable que escala horizontalmente (Modular Monolith)
- Caching multi-nivel (L1: memoria, L2: Redis, L3: CDN)
- Base de datos optimizada para lectura/escritura
- Componentes diseñados para manejar crecimiento
- Módulos con límites claros — extraíbles como microservicios si el tráfico lo exige

---

### 4. Resiliencia y Robustez

**Principio:** El sistema debe responder adecuadamente incluso cuando los servicios están caídos.

**Por qué importa:**
- Garantiza disponibilidad y continuidad del negocio
- Mejora la experiencia del usuario
- Reduce el impacto de fallos

**Cómo lo aplicamos:**
- Manejo de errores robusto en cada capa
- Circuit breakers para servicios externos
- Retry logic con backoff exponencial
- Caché como capa de fallback para persistencia
- Health checks y monitoreo comprehensivo
- Logging estructurado con correlation IDs

---

### 5. Rendimiento Óptimo

**Principio:** La solución debe ser liviana, rápida y eficiente, sin sacrificar funcionalidad.

**Por qué importa:**
- Mejora la experiencia del usuario
- Reduce costos de infraestructura
- Permite manejar más carga con menos recursos

**Cómo lo aplicamos:**
- Páginas generadas en el servidor (Thymeleaf), con HTMX y Alpine.js solo donde hace falta interacción
- Tailwind compilado: solo se envía el CSS que se usa
- Código optimizado y legible
- Optimización de queries de base de datos
- Indexación estratégica (GIN indexes para JSONB)
- Compresión de respuestas
- Lazy loading donde sea apropiado

---

### 6. Código Limpio y Mantenible

**Principio:** El código debe ser legible, escalable y lo más conciso posible sin afectar claridad.

**Por qué importa:**
- Facilita el mantenimiento y evolución
- Reduce el tiempo de desarrollo de nuevas features
- Mejora la colaboración en equipo

**Cómo lo aplicamos:**
- Principios SOLID
- Nombres descriptivos y claros
- Funciones pequeñas y enfocadas
- Documentación inline cuando sea necesario
- Tests automatizados (unitarios, integración, E2E)
- Code reviews y estándares de código

---

### 7. Separación Estricta de Capas

**Principio:** Cada capa tiene una responsabilidad clara y no puede ser saltada.

**Por qué importa:**
- Mejora la seguridad (el core no está expuesto)
- Facilita el testing y mantenimiento
- Permite escalar cada capa independientemente

**Cómo lo aplicamos:**
- Frontend → blocktics-core (API Layer) → módulos de negocio → infra-persistence → DB
- Las apps acceden al platform solo vía `PlatformAPI` (no acceso directo cross-módulo)
- Módulos se comunican vía Spring Events (no HTTP interno)
- Validación en cada capa antes de pasar a la siguiente

---

### 8. Adaptabilidad y Configuración

**Principio:** El sistema se adapta a las necesidades del proyecto, no al revés.

**Por qué importa:**
- Permite usar solo lo necesario (evita sobrecarga de recursos)
- Facilita la configuración sin desarrollo complejo
- Escala desde proyectos pequeños hasta empresariales

**Cómo lo aplicamos:**
- Core Básico (siempre presente) + Core Opcional (deshabilitable)
- Configuración desde panel de administración
- Export/Import de configuraciones en JSON
- Almacenamiento configurable (Filesystem, MinIO, Externo)
- Plantillas y layouts configurables sin código

---

### 9. Usabilidad y Experiencia de Usuario

**Principio:** La interfaz debe ser reactiva, intuitiva y accesible, sin comprometer rendimiento.

**Por qué importa:**
- Mejora la productividad de usuarios
- Reduce curva de aprendizaje
- Cumple con estándares de accesibilidad y SEO

**Cómo lo aplicamos:**
- UX/UI reactiva con feedback inmediato
- Optimistic updates y progressive loading
- Estándares de accesibilidad (WCAG)
- Consideraciones de SEO
- Interfaz intuitiva y clara

---

### 10. Testing y Calidad

**Principio:** La calidad no es negociable. Cada componente debe estar fuertemente testeado.

**Por qué importa:**
- Garantiza la confiabilidad del sistema
- Reduce bugs en producción
- Facilita el mantenimiento y evolución

**Cómo lo aplicamos:**
- Tests unitarios (80%+ cobertura objetivo)
- Tests de integración (70%+ cobertura objetivo)
- Tests E2E para flujos críticos
- Testing desde el inicio, no al final
- Integración en CI/CD

---

### 11. Documentación Clara y Completa

**Principio:** La documentación debe ser tan clara que cualquier persona pueda usarla.

**Por qué importa:**
- Facilita la adopción y uso del sistema
- Reduce tiempo de onboarding
- Mejora la colaboración

**Cómo lo aplicamos:**
- Documentación multiidioma (Español, Inglés, Mandarín)
- Guías paso a paso claras
- Architecture Decision Records (ADRs)
- Documentación inline cuando sea necesario
- Ejemplos prácticos y casos de uso

---

### 12. Sin Licencias Externas

**Principio:** El sistema no debe requerir licencias externas costosas.

**Por qué importa:**
- Reduce costos de operación
- Aumenta libertad de uso
- Facilita la adopción

**Cómo lo aplicamos:**
- Stack de tecnologías open source
- OpenSearch (alternativa libre a Elasticsearch)
- Auth Service nativo con MFA (seguridad enterprise-grade)
- PostgreSQL (alternativa libre a bases de datos comerciales)
- Sin dependencias de software propietario

---

## Fortalezas de BlockTics

### 🚀 **Arquitectura Robusta**
- Modular monolith con contratos limpios y extensibilidad vía `PlatformApp`
- Separación estricta de capas
- Escalabilidad horizontal

### 🔒 **Seguridad de Nivel Empresarial**
- Autenticación y autorización robustas
- Encriptación selectiva de datos sensibles
- Cumplimiento con estándares OWASP
- Protección contra vulnerabilidades comunes

### ⚡ **Rendimiento Óptimo**
- VanillaJS puro (sin frameworks pesados)
- Caching multi-nivel
- Optimización de queries e indexación
- Respuestas rápidas y eficientes

### 🛠️ **Facilidad de Uso y Extensión**
- Configuración desde panel de administración
- Sistema de componentes extensibles
- Documentación clara y completa
- Plantillas y layouts configurables

### 📈 **Escalabilidad**
- Adaptable a proyectos pequeños y empresariales
- Componentes deshabilitables (solo usar lo necesario)
- Arquitectura horizontalmente escalable
- Optimización de recursos

### 🔧 **Mantenibilidad**
- Código limpio y legible
- Tests automatizados
- Documentación completa
- Estándares de código claros

### 🌍 **Multi-Tenancy**
- Instancias → Organizaciones → Sitios → Páginas
- Aislamiento de datos por tenant
- Configuración por nivel (instancia, organización, site, página)

### 🎯 **Flexibilidad**
- APIs duales (REST y GraphQL)
- Soporte multi-base de datos
- Almacenamiento configurable
- Instalación dual (contenedores o paquete único)

---

## Valores de BlockTics

### **Honestidad y Transparencia**
- Documentación clara y completa
- Decisiones arquitectónicas documentadas (ADRs)
- Sin sorpresas, sin dependencias ocultas

### **Calidad sobre Cantidad**
- Código limpio y testeado
- Funcionalidades bien diseñadas
- No comprometer calidad por velocidad

### **Simplicidad y Claridad**
- Código legible y mantenible
- Interfaces claras y documentadas
- Configuración sencilla desde panel de administración

### **Adaptabilidad**
- Sistema que se adapta a las necesidades del proyecto
- Componentes deshabilitables
- Escalable desde pequeños hasta grandes proyectos

### **Resiliencia**
- Sistema que responde incluso cuando los servicios están caídos
- Manejo robusto de errores
- Disponibilidad garantizada

---

## Para Desarrolladores

### ¿Qué significa esto en la práctica?

1. **Código Limpio**: Escribe código legible, testeado y mantenible
2. **Separación de Capas**: Respeta la arquitectura de capas, no la saltes
3. **Testing**: Testea desde el inicio, no al final
4. **Documentación**: Documenta decisiones importantes (ADRs)
5. **Validación**: Valida en cada capa antes de pasar a la siguiente
6. **Manejo de Errores**: Maneja errores robustamente en cada componente

### ¿Cómo contribuir?

1. Sigue los estándares de código establecidos
2. Documenta tus decisiones arquitectónicas
3. Escribe tests para tu código
4. Revisa el código de otros (code reviews)
5. Mantén la documentación actualizada

---

## Para Clientes

### ¿Qué significa esto para mi proyecto?

1. **Solución Robusta**: Sistema diseñado para ser confiable y escalable
2. **Seguridad Garantizada**: Protección de datos y cumplimiento de estándares
3. **Costos Optimizados**: Solo pagas por lo que usas (componentes deshabilitables)
4. **Facilidad de Uso**: Configuración sencilla desde panel de administración
5. **Escalabilidad**: Sistema que crece con tu proyecto
6. **Sin Dependencias Costosas**: Stack open source, sin licencias externas

### ¿Por qué elegir BlockTics?

- **Adaptabilidad**: Se ajusta a proyectos pequeños y grandes
- **Rendimiento**: Sistema rápido y eficiente
- **Seguridad**: Protección de nivel empresarial
- **Extensibilidad**: Fácil agregar funcionalidades específicas
- **Mantenibilidad**: Código limpio y documentado
- **Sin Sorpresas**: Sin dependencias ocultas o costos inesperados

---

## Resumen Ejecutivo

**BlockTics** es una **plataforma base extensible** para construir cualquier tipo de aplicación web. Provee la infraestructura común (autenticación, multi-tenancy, permisos, ciclo de vida de apps) y permite que cualquier funcionalidad de negocio se agregue como una **app instalable**.

La plataforma no asume qué tipo de proyecto se construirá encima. CMS, e-commerce, gestión de proyectos, portal corporativo — todo eso son apps que se instalan en el platform. Algunas apps se incluyen por defecto (`app-cms` para CMS headless); otras son opcionales o desarrolladas a medida.

**Principios fundamentales:**
- Plataforma sin lógica de negocio — la lógica vive en las apps
- Apps bundled como punto de partida, no como núcleo fijo
- Modularidad y Extensibilidad
- Seguridad por Diseño
- Escalabilidad Horizontal
- Resiliencia y Robustez
- Rendimiento Óptimo
- Código Limpio y Mantenible
- Separación Estricta de Capas
- Multi-tenancy desde el diseño
- Sin Licencias Externas

---

### 14. El Platform No Tiene Lógica de Negocio

**Principio:** El core de BlockTics es infraestructura, no producto. No existe ninguna
entidad de negocio, regla de contenido, ni flujo de trabajo en el platform core.

**Por qué importa:**
- Un platform con lógica de negocio acoplada no puede ser base para proyectos distintos
- Las apps son las unidades de extensión real — cada una trae su propio dominio
- El platform evoluciona independientemente de las apps que aloja

**Cómo lo aplicamos:**
- El platform solo define: `Instance`, `Organization`, `User`, permisos y ciclo de vida de apps
- Todo lo demás (CMS, blog, catálogo) vive en apps instalables bajo `apps/`
- `app-cms` se incluye por defecto (`bundled = true`) pero es una app como cualquier otra
- Un nuevo proyecto puede ignorar `app-cms` e instalar solo las apps que necesita

---

### 13. Monolith First, Extract Later

**Principio:** La distribución de servicios es una solución a problemas de escala y
organización de equipos, no un punto de partida.

**Por qué importa:**
- La complejidad de sistemas distribuidos tiene un costo real (latencia, transacciones distribuidas, debugging)
- Un modular monolith bien diseñado puede evolucionar a microservicios cuando sea necesario
- La extensibilidad real viene de contratos limpios, no de procesos separados

**Cómo lo aplicamos:**
- Un único proceso Spring Boot (`blocktics-core`) con módulos internos bien definidos
- Apps instalables vía interfaz `PlatformApp` — extensibilidad sin distribuir
- Un módulo se extrae como microservicio solo cuando se dan los tres criterios:
  1. Necesidad comprobada de escalado independiente (datos de producción)
  2. Límite de dominio claro y estable
  3. Presión operativa real documentada
- Hasta entonces: Modular Monolith extensible

Ver: [ADR-0049](./architecture/adr/0049-modular-monolith-core-orchestrator.md)

---

*Última actualización: 2026-05*

