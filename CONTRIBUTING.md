# Contribuir a BlockTics

Gracias por tu interés. Puedes ayudar informando errores, proponiendo mejoras, corrigiendo documentación o enviando código.

**¿Encontraste una vulnerabilidad?** No abras un issue: sigue [SECURITY.md](SECURITY.md).

## ¿Va en el core o en un plugin?

La mayoría de las funciones nuevas funcionan mejor como plugin: las publicas cuando quieras, con la licencia que elijas y sin esperar
aprobación. Empieza en [blocktics-sdk](https://github.com/blocktics/blocktics-sdk).

| Va en el core | Va en un plugin |
|---|---|
| Corrección de errores y de seguridad | Función para un sector o un cliente |
| Punto de extensión que varios plugins necesitan | Integración con un servicio externo |
| Mejora de algo que el core ya hace | Función que no todos los sitios usarán |

## Antes de escribir código

- **Cambio pequeño o corrección:** envía el pull request directamente.
- **Función nueva, cambio de contrato, dependencia nueva o migración de base de datos:** abre antes un issue con el problema y tu
  propuesta, y espera respuesta. Así evitas trabajar en algo que no se aceptará. Cómo se decide: [GOVERNANCE.md](GOVERNANCE.md).

## Enviar un pull request

1. Haz un fork y crea una rama desde `main`.
2. Prepara el entorno con el [README](README.md#compilar).
3. Sigue las convenciones y los anti-patrones de [AGENTS.md](AGENTS.md). Valen para personas y para agentes de IA.
4. Añade pruebas del comportamiento que cambias y actualiza la documentación afectada.
5. Ejecuta `./gradlew check`. Necesita Docker.
6. Abre el pull request contra `main`, con un solo tema, y explica qué cambia y por qué.

Los mensajes de commit usan [Conventional Commits](https://www.conventionalcommits.org/es/v1.0.0/): `fix(cms): …`, `feat(auth): …`.

No incluyas claves, datos personales ni nombres o datos de clientes, tampoco en pruebas o capturas.

## Origen del código

Envía solo código tuyo o que tengas permiso para aportar. Indica el material de terceros, con su origen y licencia.

Si usaste inteligencia artificial, indícalo. Respondes por ese código igual que por el tuyo: debes entenderlo y haberlo probado.

## Convivencia

Trata a los demás con respeto y discute ideas, no personas. No se admiten acoso, insultos, discriminación ni publicar datos de otros.
Quien mantiene el proyecto puede editar u ocultar mensajes y bloquear cuentas. Para denunciar un mensaje, usa **Report content** en el
menú del comentario en GitHub.
