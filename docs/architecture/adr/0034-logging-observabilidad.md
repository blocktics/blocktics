# ADR-0034: Logging y Observabilidad Comprehensiva

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita un sistema de logging y observabilidad configurable para monitorear el sistema, detectar problemas, analizar performance y facilitar debugging en producción. El sistema debe ser configurable para adaptarse a proyectos pequeños (stack básico) y proyectos empresariales (stack completo).

Requisitos:
- Logging estructurado (mínimo)
- Métricas de performance (configurable)
- Trazabilidad de requests (opcional, para proyectos empresariales)
- Alertas automáticas (configurable)
- Análisis de logs (configurable)
- Dashboards de monitoreo (configurable)

## Decisión

Implementar **sistema configurable de logging y observabilidad** que puede operar con stack básico (logs estructurados) o stack completo (logs + métricas + tracing) según la configuración del proyecto.

### Stack de Observabilidad

#### 1. Logging Estructurado

**Formato:**
- **JSON**: Logs en formato JSON estructurado
- **Niveles**: ERROR, WARN, INFO, DEBUG, TRACE
- **Contexto**: Request ID, User ID, Service Name, Timestamp
- **Correlación**: Correlation ID para rastrear requests a través de servicios

**Ejemplo:**
```java
@Slf4j
@Service
public class ContentService {
    
    public Content getContent(UUID id) {
        MDC.put("requestId", UUID.randomUUID().toString());
        MDC.put("service", "content-service");
        
        log.info("Getting content", Map.of("contentId", id));
        
        try {
            Content content = contentRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("CONTENT", id));
            
            log.info("Content retrieved successfully", 
                Map.of("contentId", id, "title", content.getTitle()));
            
            return content;
        } catch (Exception e) {
            log.error("Error retrieving content", 
                Map.of("contentId", id), e);
            throw e;
        } finally {
            MDC.clear();
        }
    }
}
```

#### 2. Métricas de Performance

**Métricas Clave:**
- **Request Rate**: Requests por segundo
- **Response Time**: Latencia de requests
- **Error Rate**: Tasa de errores
- **Throughput**: Throughput de requests
- **Database Query Time**: Tiempo de queries
- **Cache Hit Rate**: Tasa de aciertos de cache

**Ejemplo:**
```java
@Component
public class MetricsService {
    
    private final MeterRegistry meterRegistry;
    
    @Timed(value = "content.get", description = "Time to get content")
    public Content getContent(UUID id) {
        Counter.builder("content.requests")
            .tag("operation", "get")
            .register(meterRegistry)
            .increment();
        
        // ... lógica ...
        
        return content;
    }
}
```

#### 3. Trazabilidad Distribuida

**Distributed Tracing:**
- **Trace ID**: ID único para rastrear request a través de servicios
- **Span ID**: ID único para cada operación
- **Correlation ID**: ID para correlacionar logs relacionados

**Ejemplo:**
```java
@Service
public class ContentService {
    
    @Autowired
    private Tracer tracer;
    
    public Content getContent(UUID id) {
        Span span = tracer.nextSpan()
            .name("get-content")
            .tag("content.id", id.toString())
            .start();
        
        try (Tracer.SpanInScope ws = tracer.withSpan(span)) {
            // ... lógica ...
            return content;
        } catch (Exception e) {
            span.tag("error", true);
            span.tag("error.message", e.getMessage());
            throw e;
        } finally {
            span.end();
        }
    }
}
```

#### 4. Alertas Automáticas

**Sistema de Alertas:**
- **Thresholds**: Alertas basadas en umbrales
- **Anomalías**: Detección de anomalías
- **Canales**: Email, Slack, PagerDuty
- **Escalación**: Escalación automática si no se resuelve

**Ejemplo:**
```java
@Component
public class AlertService {
    
    public void checkMetrics() {
        double errorRate = getErrorRate();
        if (errorRate > 0.05) { // 5%
            sendAlert(new Alert(
                "HIGH_ERROR_RATE",
                "Error rate exceeds threshold",
                errorRate
            ));
        }
        
        double responseTime = getAverageResponseTime();
        if (responseTime > 1000) { // 1 segundo
            sendAlert(new Alert(
                "HIGH_RESPONSE_TIME",
                "Response time exceeds threshold",
                responseTime
            ));
        }
    }
}
```

### Herramientas

#### 1. Logging

**Opciones:**
- **ELK Stack**: Elasticsearch, Logstash, Kibana
- **Loki + Grafana**: Logging más ligero
- **OpenSearch**: Open source, compatible con Elasticsearch

**Decisión:** OpenSearch + dashboards de visualización (consistente con stack de búsqueda)

#### 2. Métricas

**Opciones:**
- **Prometheus + Grafana**: Estándar de la industria
- **InfluxDB + Grafana**: Time-series database
- **Datadog / New Relic**: SaaS (pero no queremos dependencias externas)

**Decisión:** Sistema de métricas + dashboards de visualización (open source, estándar)

#### 3. Trazabilidad

**Opciones:**
- **Jaeger**: Distributed tracing
- **Zipkin**: Distributed tracing
- **OpenTelemetry**: Estándar abierto

**Decisión:** Sistema de tracing distribuido + OpenTelemetry (open source, estándar)

#### 4. Dashboards

**Opciones:**
- **Grafana**: Dashboards comprehensivos
- **Kibana**: Dashboards de logs
- **Custom**: Dashboards personalizados

**Decisión:** Dashboards de visualización unificados (para logs, métricas y traces)

### Configuración

#### 1. Log Levels por Ambiente

**Desarrollo:**
- Root: DEBUG
- Application: DEBUG
- SQL: DEBUG

**Producción:**
- Root: INFO
- Application: INFO
- SQL: WARN

#### 2. Retención de Logs

**Estrategia:**
- **Logs de Desarrollo**: 7 días
- **Logs de Producción**: 30 días
- **Logs de Auditoría**: 1 año
- **Logs de Errores**: 90 días

#### 3. Rotación de Logs

**Estrategia:**
- **Por Tamaño**: Rotar cuando alcance 100MB
- **Por Tiempo**: Rotar diariamente
- **Compresión**: Comprimir logs antiguos
- **Archivado**: Archivar logs antiguos

## Consecuencias

### Positivas
- **Visibilidad Completa**: Visibilidad completa del sistema
- **Debugging Rápido**: Debugging más rápido con logs estructurados
- **Performance Monitoring**: Monitoreo de performance en tiempo real
- **Alertas Proactivas**: Detección temprana de problemas

### Negativas
- **Overhead**: Logging puede agregar overhead
- **Almacenamiento**: Requiere almacenamiento para logs
- **Complejidad**: Sistema más complejo

### Mitigaciones
- Logging asíncrono cuando sea posible
- Logs estructurados para análisis eficiente
- Compresión de logs antiguos
- Retención configurable

## Implementación

### Herramientas

**Stack:**
- **Logging**: OpenSearch + dashboards de visualización
- **Métricas**: Sistema de métricas + dashboards de visualización
- **Tracing**: Sistema de tracing distribuido + OpenTelemetry
- **Dashboards**: Dashboards de visualización unificados

## Notas

- Logs estructurados para análisis eficiente
- Métricas clave para monitoreo
- Trazabilidad distribuida para debugging
- Alertas automáticas para detección temprana
- Dashboards para visualización

