# ADR-0016: Documentación Multiidioma

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics necesita documentación en múltiples idiomas para ser accesible a una audiencia global. El objetivo es tener documentación clara y completa en varios idiomas, empezando con Español, Inglés y Mandarín, y expandiendo a otros idiomas según se recomiende.

Requisitos:
- Documentación en 3 idiomas iniciales: Español, Inglés, Mandarín
- Expansión a otros idiomas importantes
- Documentación clara y accesible para cualquier persona
- Mantenimiento de consistencia entre idiomas
- Fácil de actualizar y mantener

## Decisión

Implementar **documentación multiidioma** con estructura organizada por idioma y un sistema de gestión de traducciones.

### Idiomas Iniciales

1. **Español (es)** - Idioma principal/source
2. **Inglés (en)** - Idioma internacional estándar
3. **Mandarín (zh-CN)** - Idioma para mercado asiático

### Idiomas Adicionales Recomendados

1. **Francés (fr)** - Europa occidental, África francófona
2. **Portugués (pt-BR)** - Brasil, Portugal
3. **Alemán (de)** - Europa central
4. **Japonés (ja)** - Mercado tecnológico importante en Asia
5. **Ruso (ru)** - Europa del este, Asia central
6. **Árabe (ar)** - Medio Oriente, África del norte
7. **Coreano (ko)** - Mercado tecnológico importante en Asia

### Estructura de Documentación

```
docs/
├── README.md                    # Documentación principal (link a idiomas)
├── es/                          # Español (idioma fuente)
│   ├── README.md
│   ├── architecture/
│   ├── guides/
│   └── api/
├── en/                          # Inglés
│   ├── README.md
│   ├── architecture/
│   ├── guides/
│   └── api/
├── zh-CN/                       # Mandarín (Simplificado)
│   ├── README.md
│   ├── architecture/
│   ├── guides/
│   └── api/
└── translations/                # Herramientas de traducción
    ├── glossary.md              # Glosario de términos
    ├── style-guide.md           # Guía de estilo
    └── status.md                # Estado de traducciones
```

### Estrategia de Traducción

1. **Idioma Fuente**: Español como idioma principal
2. **Sincronización**: Todas las traducciones deben estar sincronizadas
3. **Versionado**: Versiones de documentación por idioma
4. **Revisión**: Revisiones de calidad por idioma
5. **Automatización**: Herramientas para detectar documentos sin traducir

### Herramientas y Tecnología

1. **Markdown**: Formato estándar para documentación
2. **Git**: Control de versiones para traducciones
3. **i18n Tools**: Herramientas de internacionalización
4. **Translation Management**: Sistema de gestión de traducciones
5. **CI/CD**: Validación automática de traducciones

### Glosario de Términos

Mantener un glosario centralizado de términos técnicos para consistencia:

- **BlockTics**: Nombre del producto (sin traducción)
- **Instance**: Instancia
- **Organization**: Organización
- **Site**: Sitio
- **Page**: Página
- **Content**: Contenido
- **Template**: Plantilla
- **Structure**: Estructura
- etc.

### Estándares de Documentación

1. **Claridad**: Documentación clara y accesible
2. **Completitud**: Información completa y detallada
3. **Ejemplos**: Ejemplos prácticos en cada idioma
4. **Imágenes**: Imágenes y diagramas con texto traducible
5. **Consistencia**: Terminología consistente entre idiomas

## Consecuencias

### Positivas
- **Accesibilidad Global**: Documentación accesible a audiencia global
- **Expansión de Mercado**: Soporte para múltiples mercados
- **Profesionalismo**: Documentación multiidioma muestra profesionalismo
- **Adopción**: Mayor facilidad de adopción en diferentes regiones

### Negativas
- **Mantenimiento**: Más trabajo para mantener múltiples idiomas
- **Sincronización**: Difícil mantener sincronizadas todas las traducciones
- **Costo**: Traducción puede ser costosa
- **Calidad**: Asegurar calidad de traducción en todos los idiomas

### Mitigaciones
- Automatización de detección de documentos sin traducir
- Glosario centralizado para consistencia
- Revisiones de calidad por hablantes nativos
- Sistema de versionado para tracking de traducciones
- CI/CD para validación automática

## Implementación

### Fase 1: Idiomas Iniciales
1. Estructurar documentación en español (fuente)
2. Traducir a inglés
3. Traducir a mandarín
4. Crear glosario de términos

### Fase 2: Expansión
1. Agregar francés
2. Agregar portugués
3. Agregar otros idiomas según necesidad

### Fase 3: Automatización
1. Herramientas de detección de documentos sin traducir
2. CI/CD para validación
3. Sistema de gestión de traducciones

## Notas

- Español como idioma fuente principal
- Mantener sincronización entre idiomas
- Priorizar claridad y completitud
- Revisar calidad de traducciones regularmente
- Considerar colaboración con traductores nativos

