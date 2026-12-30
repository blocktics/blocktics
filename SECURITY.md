# Seguridad

## Informar una vulnerabilidad

**No abras un issue ni un pull request público.** Usa el
[aviso privado de GitHub](https://github.com/blocktics/blocktics/security/advisories/new): solo lo ve quien mantiene el proyecto.

Incluye, si puedes:

- versión del core o de la imagen;
- pasos para reproducirlo y qué permite hacer;
- configuración necesaria para que ocurra;
- cómo quieres que se te mencione, o si prefieres el anonimato.

No envíes datos reales de personas ni claves de un servidor.

## Qué ocurre después

| Paso | Objetivo |
|---|---|
| Confirmar que lo recibimos | 5 días hábiles |
| Decirte si se confirma y su gravedad | 15 días hábiles |
| Publicar la corrección | Según la gravedad; te informamos del avance |

Son objetivos, no garantías. Te pedimos no divulgar el problema hasta que haya una versión corregida o acordemos una fecha. Al
publicarla, se anuncia en los avisos de seguridad y se reconoce tu ayuda si lo deseas. No hay recompensas económicas.

## Versiones con soporte

| Versión | Correcciones de seguridad |
|---|---|
| Última 2.x | Sí |
| Anteriores | No: actualiza a la última |

## Alcance

Entran el core, sus módulos, las apps incluidas, la imagen oficial y el [SDK](https://github.com/blocktics/blocktics-sdk).

No entran los plugins de terceros, que se informan a su autor, ni los fallos que solo ocurren por ignorar la
[guía de producción](docs/DEPLOYMENT_PRODUCTION.md).

Investiga solo en instalaciones tuyas o con permiso del dueño. No accedas a datos ajenos ni interrumpas servicios.
