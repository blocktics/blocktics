# ADR-0004: Solución de Indexación - OpenSearch

## Estado

Aceptado

## Fecha

2024

## Contexto

Necesitamos una solución de indexación para todas las respuestas del sistema. El requisito es que todas las respuestas estén indexadas para permitir búsquedas rápidas y eficientes. 

Requisitos clave:
- Todas las respuestas deben estar indexadas
- Solución open source (sin licencias externas)
- Mayor libertad en el uso
- Performance y escalabilidad

## Decisión

Usar **OpenSearch** como solución de indexación y búsqueda.

### OpenSearch

**¿Qué es OpenSearch?**
- Fork open source de Elasticsearch (Apache 2.0 License)
- Mantenido por AWS pero completamente open source
- Compatible con la API de Elasticsearch
- Incluye OpenSearch Dashboards (equivalente a Kibana)

**Razones de la elección:**

1. **Open Source**: Licencia Apache 2.0, sin restricciones de licencia
2. **Compatible con Elasticsearch**: API compatible, fácil migración si es necesario
3. **Performance**: Motor de búsqueda altamente optimizado
4. **Escalabilidad**: Horizontalmente escalable
5. **Features completas**: Búsqueda full-text, agregaciones, análisis, etc.
6. **Comunidad activa**: Buen soporte y documentación
7. **Sin costos de licencia**: Totalmente libre

### Alternativas consideradas

- **Elasticsearch (OSS)**: Versión open source limitada, muchas features premium
- **Apache Solr**: Buena opción, pero OpenSearch es más moderno y tiene mejor ecosistema
- **PostgreSQL Full-Text Search**: No tan potente para búsquedas complejas y escalabilidad

## Consecuencias

### Positivas
- **Sin restricciones de licencia**: Total libertad de uso
- **Performance excelente**: Motor de búsqueda de clase enterprise
- **Escalabilidad**: Fácil escalar horizontalmente
- **Features completas**: Búsqueda, agregaciones, análisis, visualización
- **Comunidad y soporte**: Buen ecosistema y documentación

### Negativas
- **Recursos**: Requiere recursos adicionales (memoria, CPU)
- **Complejidad operacional**: Otro servicio más que mantener
- **Curva de aprendizaje**: Requiere conocimiento de Elasticsearch/OpenSearch

### Mitigaciones
- Dockerizar OpenSearch para facilitar deployment
- Documentar operaciones comunes
- Monitoreo y alertas para el cluster
- Capacitación del equipo en OpenSearch

## Implementación

- OpenSearch en contenedor Docker separado
- Integración con el backend Java usando cliente oficial de OpenSearch
- Indexación automática de todas las respuestas del sistema
- OpenSearch Dashboards para visualización y administración

## Notas

- OpenSearch es compatible con la API de Elasticsearch, lo que facilita migración futura si es necesario
- Se puede usar tanto para búsqueda de contenido como para logs y métricas del sistema
- Considerar estrategia de indexación: tiempo real vs batch

