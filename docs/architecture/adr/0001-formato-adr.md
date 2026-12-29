# ADR-0001: Formato de Architecture Decision Records

## Estado

Aceptado

## Fecha

2024

## Contexto

Necesitamos una forma estructurada de documentar las decisiones arquitectónicas importantes del proyecto BlockTics para mantener un registro claro de por qué se tomaron ciertas decisiones y facilitar la comunicación con el equipo.

## Decisión

Usaremos el formato estándar de Architecture Decision Records (ADR) propuesto por Michael Nygard, con las siguientes secciones:

1. **Título**: Número secuencial y nombre descriptivo
2. **Estado**: Propuesto, Aceptado, Rechazado, Deprecado
3. **Fecha**: Fecha de la decisión
4. **Contexto**: Situación que requiere una decisión
5. **Decisión**: La decisión tomada
6. **Consecuencias**: Impactos positivos y negativos

## Consecuencias

### Positivas
- Mantiene un registro histórico de decisiones arquitectónicas
- Facilita la comunicación y comprensión del equipo
- Ayuda a explicar el "por qué" detrás de las decisiones
- Permite revisar decisiones pasadas si es necesario

### Negativas
- Requiere disciplina para mantenerlos actualizados
- Puede generar sobrecarga si se documenta cada pequeña decisión

## Notas

- Los ADRs se numeran secuencialmente (0001, 0002, etc.)
- Se almacenan en formato Markdown
- El estado puede cambiar (p.ej., de "Aceptado" a "Deprecado")

