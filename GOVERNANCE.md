# Gobernanza de BlockTics

BlockTics tiene un responsable que decide y una comunidad que propone, revisa y amplía. Este documento explica cómo.

## Quién hace qué

| Rol | Quién | Qué puede hacer |
|---|---|---|
| **Responsable del proyecto** | Juan Martinez, fundador | Tiene la última palabra sobre el core, el SDK, las versiones, la licencia y la marca. Nombra y retira mantenedores |
| **Mantenedor** | Por invitación del responsable | Revisa e integra cambios en las áreas que se le asignen |
| **Colaborador** | Cualquiera | Informa errores, propone, revisa y envía pull requests |
| **Autor de plugins** | Cualquiera | Decide todo sobre su plugin: funciones, licencia y precio |

Hoy no hay más mantenedores que el responsable. Se invita a quien haya hecho aportes buenos y constantes, revise con criterio y trate
bien a los demás.

## Cómo se decide

1. Los cambios entran a `main` por pull request, con las pruebas en verde y la aprobación de un mantenedor.
2. Los cambios de contrato, arquitectura, seguridad o base de datos se discuten antes en un issue y los aprueba el responsable. Si la
   decisión es duradera, se registra como [ADR](docs/architecture/adr/README.md).
3. Se busca acuerdo. Si no lo hay, decide el responsable y explica el motivo en el issue.

Se valora que el cambio:

- resuelva un problema común a muchos proyectos y no pueda hacerse bien como plugin;
- no rompa a quien ya usa la plataforma, o incluya cómo migrar;
- sea seguro, tenga pruebas y pueda mantenerse a largo plazo;
- respete los [principios del proyecto](docs/PRINCIPIOS.md).

Rechazar una propuesta no juzga a quien la envió. Casi siempre puede vivir como plugin.

## Versiones

Se usa [versionado semántico](https://semver.org/lang/es/). Los cambios incompatibles en los contratos públicos solo llegan en una
versión mayor. Solo el responsable publica versiones e imágenes oficiales.

## Licencia y actividad comercial

- El core es LGPL v3 o posterior y el SDK, Apache 2.0. Las versiones ya publicadas conservan su licencia.
- Un cambio de licencia lo decide el responsable y se anuncia antes de la versión que lo aplique.
- El responsable puede vender servicios, alojamiento y apps. Las correcciones de seguridad del core se publican para todos.
- El nombre y el logotipo tienen sus propias reglas: [TRADEMARK.md](TRADEMARK.md).

## Cambios en este documento

Se proponen por pull request y los aprueba el responsable.
