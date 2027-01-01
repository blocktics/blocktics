# Reglas de Negocio — BlockTics Platform

## Cómo leer este documento

Cada regla tiene un ID estable: `RULE-<MODULO>-<NNN>`.
- **Source:** clase Java donde vive la implementación actual
- **Config:** clave de `application.yml` si es configurable (valor entre paréntesis = default)
- **Estado:** `activa` = implementada y enforced | `stub` = declarada pero no enforced en código
- **Configurable:** si el valor puede sobreescribirse en `application.yml`

Los IDs son referenciales: `AGENTS.md`, el código y las pruebas los citan.

---

## MODULE: Authentication — `module-auth`

### Autenticación

**RULE-AUTH-001 — Credenciales aceptadas**
- Source: `AuthService.authenticate()`
- Rule: El login acepta `username` O `email` indistintamente
- Estado: activa

**RULE-AUTH-002 — Lockout por intentos fallidos**
- Source: `LoginAttemptService`
- Config: `security.login.max-attempts` (5), `security.login.lockout-minutes` (15)
- Rule: Después de N intentos fallidos consecutivos → cuenta bloqueada por M minutos
- Rule: El lockout se libera automáticamente al expirar el tiempo
- Rule: Un login exitoso resetea el contador a 0
- Estado: activa | Configurable: Sí

**RULE-AUTH-003 — Detección de fuerza bruta**
- Source: `LoginAttemptService`
- Config: `security.login.brute-force-threshold` (10), `security.login.brute-force-window-minutes` (30)
- Rule: Si `totalFailedAttempts >= threshold` en un período `<= window` → alerta de seguridad
- Estado: activa | Configurable: Sí

**RULE-AUTH-004 — MFA requerido por rol**
- Source: `MfaService.isMfaRequired()`, `MfaConfig`
- Config: `mfa.enabled` (true), `mfa.force-admin-mfa` (true), `mfa.forced-roles` ([ADMIN, SUPER_ADMIN])
- Rule: Roles en `forced-roles` deben tener MFA configurado para autenticarse; sin grace period
- Rule: Otros roles tienen `mfa.grace-period-days` (7) antes de que el MFA sea obligatorio
- Config: `mfa.allow-grace-period-login` (true) — permite login sin MFA durante el grace period
- Config: `blocktics.security.mfa.enforce-api` (`true`; `BLOCKTICS_MFA_ENFORCE_API`) — alcance del MFA en el login por API:
  - `true`: igual que el panel. Pide el código a quien tenga MFA activado y rechaza a los roles forzados que no lo configuraron
  - `false`: solo pide el código a los roles forzados que ya lo configuraron; los demás entran con su contraseña
- Rule: Login por API en dos pasos: `/login` responde `MFA_REQUIRED` con `mfaToken` (5 min, un solo uso) y `/mfa/authenticate` lo exige junto con el código (`MfaChallengeService`)
- Estado: activa | Configurable: Sí

**RULE-AUTH-004b — Cambios de MFA por la API**
- Source: `AuthController`
- Rule: Desactivar MFA o regenerar los códigos de respaldo exige `{"mfaCode": "…"}` con un código TOTP o de respaldo, igual que en el panel
- Estado: activa

**RULE-AUTH-005 — TOTP: códigos de un solo tiempo**
- Source: `MfaService`
- Config: `mfa.time-step` (30 segundos), `mfa.window-size` (±1 time-step de tolerancia)
- Rule: Algoritmo TOTP conforme a RFC 6238 (Google Authenticator compatible)
- Estado: activa

**RULE-AUTH-005b — Nombre de la cuenta en la app autenticadora**
- Source: `MfaAccountLabel`
- Rule: Emisor «BlockTics - Proyecto» y cuenta con el correo del usuario, para distinguir varias instalaciones
- Rule: El proyecto es el nombre de la instancia; si conserva el de la instalación, el de su primer sitio
- Rule: Las cuentas ya activadas conservan su nombre anterior; cambia al volver a configurar MFA
- Estado: activa

**RULE-AUTH-006 — Backup codes de MFA**
- Source: `MfaService`
- Config: `mfa.backup-codes-count` (6)
- Rule: Cada setup de MFA genera N códigos de backup de un solo uso
- Rule: Usar un backup code lo invalida permanentemente
- Estado: activa | Configurable: Sí

**RULE-AUTH-007 — Dispositivo de confianza**
- Source: `TrustedDeviceService` (referenciado en `MfaService`)
- Rule: Fingerprint del dispositivo = hash(User-Agent + IP Address)
- Rule: Duración de confianza: `mfa.trusted-device-duration-days` (30)
- Estado: activa (verificar implementación completa en `TrustedDeviceService`)

**RULE-AUTH-008 — Lockout de MFA**
- Source: `MfaService`
- Config: `mfa.max-failed-attempts` (5), `mfa.lockout-minutes` (15)
- Rule: 5 intentos fallidos de código MFA → lockout de 15 minutos independiente del login lockout
- Estado: activa | Configurable: Sí

**RULE-AUTH-009 — Passkeys en el panel**
- Source: `PasskeyService`, `PasskeyLoginConfigurer`, `PasskeySettings` ([ADR-0062](../architecture/adr/0062-passkeys-acceso-panel.md))
- Config: `blocktics.security.passkeys.rp-id` (vacío = apagado; `BLOCKTICS_PASSKEYS_RP_ID`), `blocktics.security.passkeys.allowed-origins` (`https://<rp-id>`; `BLOCKTICS_PASSKEYS_ORIGINS`)
- Rule: La passkey exige PIN o biometría y sustituye a la contraseña y al código. Los roles forzados siguen obligados a configurar TOTP
- Rule: Solo entran cuentas `ACTIVE`. El bloqueo por contraseñas fallidas (RULE-AUTH-002) no las afecta
- Rule: Añadir una exige confirmar la contraseña o haber entrado con otra passkey en los últimos 5 minutos. Máximo 10 por usuario
- Rule: Límites en 15 minutos: 30 entradas por IP y 5 confirmaciones de contraseña por usuario, compartidas con el cambio de contraseña del perfil
- Rule: Si un administrador cambia la contraseña de una cuenta o la reactiva, se quitan todas sus passkeys
- Rule: La sesión guarda qué cuenta completó la entrada (`LoginStage`); si falta o es de otra cuenta, no da acceso
- Rule: Un administrador con `user:update` puede ver y quitar las de los usuarios que gestiona, no crearlas
- Rule: No aplican al login por API
- Estado: activa | Configurable: Sí

**RULE-AUTH-010 — Tokens de API personales**
- Source: `PersonalApiTokenService`, `PersonalApiTokenFilters`, `ApiTokensController`; contrato `ApiTokenFilters` y `ApiTokenScopeContribution` (`blocktics-sdk`)
- Rule: Ninguna ruta los acepta por defecto. Cada módulo abre las suyas con una cadena propia y `ApiTokenFilters.requiring("<alcance>")`
- Rule: Solo se crean con alcances declarados por un módulo. Vencen a los 90 días por defecto y al año como máximo. Máximo 20 activos por usuario
- Rule: Actúan a nombre de su dueño, sin sus roles ni permisos: la única autoridad es `SCOPE_<alcance>`
- Rule: No valen si están vencidos o revocados, o si la cuenta no está `ACTIVE`
- Rule: Crear uno exige confirmar la contraseña o, en el panel, haber entrado con passkey en los últimos 5 minutos. El valor se muestra una vez; se guarda su hash SHA-256
- Rule: Si un administrador cambia la contraseña de una cuenta o la reactiva, se revocan todos. Si el usuario cambia la suya, siguen activos
- Rule: Se gestionan en `/admin/profile` o en `/api/v1/auth/tokens` con JWT; un token de API no puede crear ni revocar otros
- Estado: activa | Configurable: No

**RULE-AUTH-011 — Acceso con la marca del sitio**
- Source: `LoginBrand`, `auth/brand.html`, `CmsLoginBranding`; contrato `LoginBrandingProvider` (`blocktics-sdk`)
- Rule: El login y el código de verificación muestran el logo y el tema del sitio cuyo dominio coincide con la dirección o, si no hay, del sitio principal. Solo cuentan los sitios activos. Sin ninguno, llevan la marca de BlockTics
- Rule: Siempre dicen «Desarrollado sobre BlockTics», con enlace a `blocktics.brand.url`
- Rule: El modo claro u oscuro es el que el visitante eligió en el sitio o, si no eligió, el del tema. En oscuro se usa el logo en blanco (`theme.darkLogoUrl`); si falta, el normal va sobre una placa clara, salvo que el esquema del tema ya sea oscuro
- Rule: La marca no cambia adónde llega el usuario: eso depende de `theme.privateLayout`
- Qué necesita cada sitio: [guía de workspaces](../guides/extension-workspace.md#login-con-la-marca-del-sitio)
- Estado: activa

---

### Sesiones

**RULE-SESSION-001 — Máximo de sesiones concurrentes**
- Source: `SessionManagementService`
- Config: `security.session.max-concurrent` (3)
- Rule: Cuando se excede el límite, la sesión **más antigua** se termina (no se rechaza la nueva)
- Rule: Quien vuelve con la sesión terminada va a `/login?expired`. Si visita una página pública, la ve como anónimo
- Estado: activa | Configurable: Sí

**RULE-SESSION-002 — Timeout absoluto de sesión**
- Source: `SessionManagementService`
- Config: `security.session.timeout-minutes` (60)
- Rule: Una sesión expira a los 60 minutos de su creación, independientemente de actividad
- Estado: activa | Configurable: Sí

**RULE-SESSION-003 — Timeout por inactividad**
- Source: `SessionManagementService`
- Config: `security.session.inactivity-timeout-minutes` (30)
- Rule: Una sesión expira a los 30 minutos sin actividad
- Estado: activa | Configurable: Sí

**RULE-SESSION-004 — Blacklist de tokens al cerrar sesión**
- Source: `TokenBlacklistService`, `AuthService.logout()`
- Rule: En logout el JWT se agrega a Redis blacklist con TTL = tiempo restante del token
- Rule: Logout o cerrar una sesión por la API invalida todos los tokens de esa entrada, también los de renovación
- Rule: `DELETE /api/v1/auth/sessions` invalida todos los tokens de API de la cuenta. No cierra el panel
- Rule: Cada usuario solo puede cerrar sus propias sesiones
- Rule: El filtro JWT valida contra Redis en cada request; si Redis no responde, rechaza el token
- Estado: activa

**RULE-SESSION-005 — Terminación de todas las sesiones al cambiar password**
- Source: `AccessRefreshFilter` (panel), `JwtService.matchesCredential` (API)
- Rule: Un cambio de contraseña termina TODAS las sesiones y tokens del usuario, salvo la sesión del panel desde la que él mismo la cambia
- Rule: Un token sin la marca de contraseña (emitido antes de esta comprobación) no vale: hay que volver a entrar
- Estado: activa

**RULE-SESSION-006 — Cleanup automático**
- Source: `SessionManagementService` (scheduled tasks)
- Rule: Sesiones expiradas (absoluto): limpieza cada 10 minutos
- Rule: Sesiones por inactividad: limpieza cada 15 minutos
- Estado: activa

---

### Contraseñas

**RULE-PASS-001 — Longitud mínima**
- Source: `PasswordPolicyService`
- Config: `password.policy.min-length` (12)
- Rule: Contraseña debe tener al menos 12 caracteres
- Estado: activa | Configurable: Sí

**RULE-PASS-002 — Requisitos de complejidad**
- Source: `PasswordPolicyService`
- Config: `password.policy.require-uppercase`, `require-lowercase`, `require-numbers`, `require-special-chars` (todos true)
- Rule: Debe contener al menos un carácter de cada tipo:
  - Mayúscula (A-Z)
  - Minúscula (a-z)
  - Dígito (0-9)
  - Carácter especial: `!@#$%^&*()_+-=[]{}|;:,.<>?`
- Estado: activa | Configurable: Sí

**RULE-PASS-003 — Límite de caracteres consecutivos**
- Source: `PasswordPolicyService`
- Config: `password.policy.max-consecutive-chars` (3)
- Rule: No más de 3 caracteres iguales consecutivos (ej: "aaa" bloqueado, "aa" permitido)
- Estado: activa | Configurable: Sí

**RULE-PASS-004 — Lista de contraseñas comunes**
- Source: `PasswordPolicyService.COMMON_PASSWORDS`
- Rule: Comparación case-insensitive contra lista de 18 contraseñas débiles conocidas
  (password, 123456, admin, qwerty, letmein, welcome, monkey, dragon, etc.)
- Estado: activa

**RULE-PASS-005 — Detección de patrones débiles**
- Source: `PasswordPolicyService.hasWeakPatterns()`
- Rule: Rechaza contraseñas que contengan: "123", "abc", "qwe"
- Rule: Rechaza contraseñas compuestas únicamente de letras o únicamente de dígitos
- Rule: Rechaza repetición excesiva (5+ caracteres iguales no consecutivos)
- Estado: activa

**RULE-PASS-006 — Fuerza de bcrypt**
- Source: `PasswordPolicyService` / `SecurityConfig`
- Config: `security.bcrypt.strength` (12)
- Rule: Todas las contraseñas se hashean con bcrypt strength 12
- Estado: activa | Configurable: Sí

---

### Tokens JWT

**RULE-TOKEN-001 — Expiración de tokens**
- Source: `application.yml` / `JwtConfig`
- Config: `jwt.expiration` (3,600,000 ms = 1 hora), `jwt.refresh-expiration` (604,800,000 ms = 7 días)
- Rule: Access token expira en 1 hora; refresh token expira en 7 días
- Rule: Cada refresh token sirve una sola vez y solo para cuentas `ACTIVE`: al renovar se entrega otro y el anterior queda revocado
- Estado: activa | Configurable: Sí

---

## MODULE: Users — `module-users`

### Identidad de usuario

**RULE-USER-001 — Unicidad de username por tenant**
- Source: `User.java` `@UniqueConstraint(columnNames = {"instance_id", "username"})`
- Rule: El username es único dentro de una instancia (tenant), NO globalmente
- Rule: El mismo username "admin" puede existir en instancia A y en instancia B sin conflicto
- Estado: activa (enforced por constraint de DB)

**RULE-USER-002 — Estados de usuario**
- Source: `User.UserStatus` enum, `AuthService`
- States: `ACTIVE`, `INACTIVE`, `SUSPENDED`
- Rule: Solo usuarios con status `ACTIVE` pueden autenticarse exitosamente
- Estado: activa

**RULE-USER-004 — Cuentas por defecto fuera de desarrollo**
- Source: `DefaultAccountGuard`, `DefaultAccountPolicy`, `DefaultCredentials`, `PasswordChangeFilter` (module-auth)
- Rule: Antes de abrir el puerto se desactivan `admin`, `superadmin`, `editor`, `viewer` y `guest` si conservan la credencial de las migraciones V13/V25 (cualquier versión) o la de ejemplo de la plantilla de workspaces
- Rule: No se tocan las cuentas a las que ya se les cambió la contraseña
- Excepción: si no queda otro `SUPER_ADMIN` (o, para un `ADMIN`, nadie más que administre su instancia), se conserva una sola cuenta con contraseña publicada, con un error en cada arranque
- Rule: Esa cuenta solo puede cambiar su contraseña al entrar; el login por API se rechaza hasta entonces
- Rule: La provisión automática del workspace reactiva una cuenta desactivada que conserve su credencial inicial, aunque la haya desactivado una persona, porque le asigna una contraseña propia
- Config: `blocktics.security.default-accounts.deactivate` (`true`; `false` en el perfil `dev`)
- Estado: activa

**RULE-SETUP-001 — Acceso al asistente de instalación**
- Source: `SetupWizardAccess`, `SetupService.isPristine` (module-site-initializer)
- Rule: `/setup` solo se abre si todas las cuentas son las de las migraciones y conservan su contraseña de relleno
- Rule: Exige el código `blocktics.setup.token` (mínimo 16 caracteres); sin código permanece cerrado
- Rule: 5 códigos incorrectos por IP (30 entre todas) en 15 min bloquean nuevos intentos. Fallos, desbloqueo y creación quedan en la auditoría
- Rule: Reutiliza la instancia sembrada y, si se elige el mismo nombre, la cuenta sembrada. Se ejecuta una sola vez
- Config: `blocktics.setup.token` (`BLOCKTICS_SETUP_TOKEN`)
- Estado: activa

**RULE-SETUP-002 — Primer SUPER_ADMIN de una instalación desde archivos**
- Source: `HeadlessInitializerRunner`, `SetupService.provisionFirstAdmin` (module-site-initializer)
- Rule: La cuenta `blocktics.initializer.admin-*` recibe el rol `SUPER_ADMIN`; si no existe, se crea
- Rule: Solo mientras todas las cuentas sean las de las migraciones y conserven su contraseña de relleno. En una instalación en uso no cambia roles
- Rule: La contraseña debe cumplir la política; si no, la instalación se detiene con el motivo y no crea nada
- Estado: activa

---

## DOMAIN: Jerarquía multi-tenant

**RULE-DOMAIN-001 — Jerarquía de entidades del platform**
- Source: Entidades JPA en `data-access/core-data-access/` (origen), `modules/` (target)
- Rule: La jerarquía del **platform** es: `Instance → Organization → User`
- Rule: `User` pertenece a una `Instance`; su `organization_id` es opcional
- Rule: Las apps extienden esta jerarquía con sus propias entidades; cada entidad de app incluye `instance_id`
- Rule: El platform no conoce ni referencia entidades definidas por apps (Site, Page, Content, etc.)
- Estado: activa (enforced por constraints de DB)
- Ver: [DOMAIN_MODEL.md](./DOMAIN_MODEL.md) para detalle de entidades del platform
- Ver: [docs/apps/cms/DOMAIN_MODEL.md](../apps/cms/DOMAIN_MODEL.md) para entidades de app-cms

**RULE-DOMAIN-002 — Username de usuario por instancia**
- Ver RULE-USER-001

---

## Stubs y TODOs — reglas declaradas pero no enforced

| RULE-ID | Archivo | Comportamiento actual | Comportamiento esperado |
|---------|---------|----------------------|------------------------|
| — | `PageService.java` | `findAll`, `findById`, `create`, `update`, `delete` retornan mock data | Deben consultar `PageRepository` en `app-cms` |
| — | `UserService.java` | Todos los métodos retornan mock data | Deben usar `module-users` |

Reglas de contenido (RULE-CONTENT-*): ver [docs/apps/cms/RULES.md](../apps/cms/RULES.md)

---

## Monitoreo

**RULE-MONITOR-001 — Monitoreo de la plataforma**
- Source: `MonitoringController`, `MonitoringService`, `ActivityMonitor`
- Rule: La tarjeta del inicio y `/admin/monitoring` son solo para SUPER_ADMIN: muestran datos de todas las instancias
- Rule: De cada error se guarda el tipo, la app, la hora y la ruta declarada (`/admin/users/{id}`); nunca el mensaje ni
  la dirección real, que pueden llevar datos personales
- Rule: Los datos viven en memoria, con tamaño acotado, y empiezan de cero en cada arranque
- Rule: Es «problema» un servicio que no responde o un interbloqueo de hilos. Pide «atención» un error en la última hora,
  una petición de más de 10 segundos, esperas por conexiones a la base, o CPU, memoria o disco al 90 % o más
- Rule: El disco que se muestra es el del servidor entero, porque Docker no da uno propio a cada contenedor; lo que
  ocupan la base y los archivos se mide aparte, cada hora. La memoria es la del contenedor si tiene límite
- Rule: Las apps comparten proceso: se miden sus peticiones, tiempos y errores, no su memoria ni su CPU
- Estado: activa

---

## Módulos en caliente

**RULE-PLUGIN-001 — Revisar antes de activar**
- Source: `PluginStorageService`, `AppLifecycleAdminController`
- Rule: Subir un JAR (o descargarlo del Marketplace) no ejecuta nada de él. Queda en `plugins/pending/` y el panel muestra
  versión, permisos que declara, requisitos, módulos que se reiniciarán y SHA-256. Solo se carga al confirmar
- Rule: No se puede activar si no es compatible con el core o con Spring Boot, si le falta un requisito, si su `id` es el de
  una app incluida en BlockTics o si otro módulo usa el mismo nombre de archivo
- Rule: Subir, activar, retirar y escanear es solo para SUPER_ADMIN: un JAR tiene acceso a todo el servidor y los permisos
  que declara son informativos
- Rule: Un JAR sin confirmar se borra después de un día, al subir el siguiente
- Estado: activa

**RULE-PLUGIN-002 — Si la actualización falla, sigue la versión anterior**
- Source: `PluginStorageService.activate`, `Pf4jPluginRuntime.affectedBy`
- Rule: Al actualizar se reinician los módulos que dependen del que cambia y los que comparten un `-api` con él
- Rule: Si algo no arranca, se recuperan el JAR y los módulos anteriores. Los cambios que la versión nueva ya hizo en la
  base de datos no se deshacen
- Rule: En `enabled/` queda un solo JAR por módulo; la versión reemplazada se guarda en `plugins/previous/{id}/`. Si alguien
  copia dos a mano, se carga la más alta
- Estado: activa

**RULE-PLUGIN-003 — Retirar un módulo**
- Source: `PluginStorageService.disable`, `AppLifecycleManager.uninstall`
- Rule: Retirar descarga el módulo de todas las instancias y mueve su JAR a `plugins/disabled/`: no vuelve al reiniciar, sus
  datos se conservan y se puede volver a activar. No se permite mientras otro módulo lo use
- Rule: «Desinstalar» una app solo afecta a la instancia actual; no descarga el módulo del servidor
- Estado: activa

---

## Auditoría de seguridad

**RULE-AUDIT-001 — Eventos auditables**
- Source: `SecurityAuditService`
- Rule: Los siguientes eventos se loggean siempre:
  `LOGIN_SUCCESS`, `LOGIN_FAILED`, `LOGIN_BLOCKED`, `LOGOUT`,
  `PASSWORD_CHANGE`, `PASSWORD_RESET_REQUEST`, `PASSWORD_RESET_SUCCESS`,
  `TOKEN_BLACKLISTED`, `TOKEN_VALIDATION_FAILED`,
  `SUSPICIOUS_ACTIVITY`, `ACCOUNT_LOCKED`, `ACCOUNT_UNLOCKED`

**RULE-AUDIT-002 — Sanitización de datos sensibles en logs**
- Source: `SecurityAuditService`
- Rule: Passwords, tokens y secrets son REMOVIDOS antes de loggear
- Rule: IP address: último octeto enmascarado (ej: `192.168.1.xxx`)
- Rule: User-Agent: truncado a máximo 100 caracteres
- Rule: Retención en Redis: 90 días
- Estado: activa
