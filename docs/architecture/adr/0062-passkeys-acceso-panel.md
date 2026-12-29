# ADR-0062: Passkeys (WebAuthn) para el acceso al panel

## Estado

Aceptado (fases 1 y 2 implementadas)

## Fecha

2026-12-22

## Contexto

Al panel se entra con contraseña y, si el usuario lo activó o su rol lo exige, con un código TOTP o de respaldo
(RULE-AUTH-003, RULE-AUTH-004). Los dos factores se escriben a mano, así que una página falsa puede pedirlos y
usarlos al momento.

Una passkey es un par de claves ligado a un dominio. La privada no sale del dispositivo o de su gestor de
contraseñas, y el navegador solo la usa en el dominio donde se creó. Por eso resiste el phishing, y en el servidor
solo queda una clave pública.

Spring Security 7.2.1, la versión que usa el proyecto, incluye soporte en `spring-security-webauthn`. No basta con
activarlo. Según su código y el nuestro:

| Comportamiento de Spring Security | Efecto en BlockTics si no se adapta |
|---|---|
| El usuario autenticado es un `PublicKeyCredentialUserEntity`, no nuestro `User` | `MfaEnforcementInterceptor` y `AccessRefreshFilter` lo ignoran: no se exigiría MFA ni se cerraría la sesión de una cuenta desactivada. `PlatformAPI` y los permisos tampoco lo reconocen |
| `WebAuthnAuthenticationProvider` carga el usuario, pero no comprueba si está activo | Una cuenta `INACTIVE` podría entrar (RULE-USER-002) |
| El filtro de login no recibe estrategia de sesión | No se renovaría la sesión al entrar ni se aplicaría el máximo de 3 (RULE-SESSION-001) |
| Busca al usuario por nombre | El nombre es único por instancia, no global (RULE-USER-001): podría elegir la cuenta de otra |
| Pide la verificación del usuario como `preferred` | Una llave sin PIN ni biometría bastaría, y sería un solo factor |
| Admite un único dominio (`rpId`) por configuración | Los sitios con otro dominio no comparten las passkeys |
| Guarda las credenciales en memoria si no se define un repositorio | Se perderían al reiniciar |

## Decisión

Decidimos añadir passkeys como forma **opcional** de entrar al panel, sobre `spring-security-webauthn` y con
adaptadores propios en `module-auth`. La contraseña con TOTP se mantiene.

### 1. Qué sustituye

- Una passkey con verificación del usuario (PIN, huella o rostro) equivale a contraseña **más** TOTP: tras usarla no
  se pide código. La verificación es `required` al registrar y al entrar.
- Los roles con MFA obligatorio siguen teniendo que configurar TOTP, que queda como recuperación si pierden la passkey.
- Queda fuera el login por API (`/api/v1/auth/login`). Una integración no puede usar passkeys.

### 2. Un dominio de panel por servidor

- `blocktics.security.passkeys.rp-id` (`BLOCKTICS_PASSKEYS_RP_ID`): dominio del panel. **Vacío, la función está apagada**;
  es el valor por defecto.
- `blocktics.security.passkeys.allowed-origins` (`BLOCKTICS_PASSKEYS_ORIGINS`): orígenes exactos admitidos.
- El core no arranca si un origen no es `https` (salvo `localhost`) o no pertenece al `rp-id`.
- En los demás dominios no se muestra la opción y se entra con contraseña.
- **Cambiar el `rp-id` inutiliza todas las passkeys registradas.** Debe elegirse como un dominio definitivo.

### 3. Entrada

- No se usa `http.webAuthn()`. `PasskeyLoginConfigurer` monta solo los dos filtros de entrada de Spring, y el alta va en un
  controlador bajo `/admin/profile`, que hereda los filtros del panel.
- El proveedor propio busca la cuenta por el id de usuario guardado con la credencial, nunca por nombre. Exige estado
  `ACTIVE` y entrega un `UsernamePasswordAuthenticationToken` con nuestro `User`, como el login con contraseña.
- El filtro usa la misma estrategia de sesión que el formulario: renueva el identificador y respeta el máximo.
- El cambio de contraseña obligatorio (RULE-USER-004) también se aplica al entrar con passkey.
- El bloqueo por contraseñas fallidas (RULE-AUTH-002) no afecta a las passkeys: así nadie puede dejar fuera a otra
  persona fallando su contraseña. Una cuenta en estado `LOCKED` sí queda fuera.
- El botón no pide el nombre de usuario, y los errores no dicen si la cuenta existe.
- Los intentos se limitan por IP, y las entradas y los fallos se registran en la auditoría.

### 4. Registro y baja

- Desde el perfil, con sesión completa: sin MFA ni cambio de contraseña pendientes. Hay que confirmar la contraseña o
  usar otra passkey en los 5 minutos anteriores, para que una sesión robada no pueda añadir una credencial.
- Varias passkeys por usuario, cada una con nombre, fecha de alta y último uso.
- El usuario puede quitar las suyas. Un administrador puede revocar las de un usuario de su instancia, no crearlas.
- Cada alta y cada baja se audita y se notifica al usuario.
- Cambiar la contraseña de otra cuenta o reactivarla quita todas sus passkeys, para cortar el acceso de quien hubiera
  registrado una antes.
- Se desactiva la página de registro que genera Spring; la pantalla es Thymeleaf.

### 5. Datos

Una tabla `user_passkeys`, con migración Flyway: `instance_id` y `user_id` obligatorios, id de credencial único,
clave pública, datos de atestación (Spring los necesita para comprobar cada entrada), contador de firmas, transportes, estado de respaldo, nombre y fechas. Los repositorios propios
implementan `UserCredentialRepository` y `PublicKeyCredentialUserEntityRepository`; no se usan los esquemas SQL de Spring,
que no guardan la instancia. El identificador entregado al dispositivo es el UUID del usuario, sin datos personales.

Las passkeys no se incluyen en los respaldos `.btbak` (ADR-0060): solo sirven en su dominio.

### 6. Fases

1. **Entrada y registro**: dependencia, configuración, tabla, adaptadores, pantallas de perfil y login, regla de negocio
   y pruebas. Las pruebas cubren cuenta inactiva, mismo nombre en dos instancias, origen ajeno, falta de verificación,
   desafío reutilizado, renovación de sesión y máximo de sesiones.
2. **Administración**: listar y revocar las passkeys de un usuario.
3. **Por decidir con datos de uso**: exigir passkey a los administradores o permitir cuentas sin contraseña.

### Alternativas descartadas

- **Solo como segundo factor tras la contraseña:** más simple, pero mantiene la contraseña en cada entrada.
- **Usar `http.webAuthn()` sin adaptar:** deja abiertos los problemas de la tabla anterior.
- **Un `rpId` por instancia o por petición:** Spring no lo trae resuelto y obligaría a registrar passkeys por dominio. Se
  puede retomar si hay paneles de clientes en dominios distintos dentro de un mismo servidor.
- **Delegar en Google o Microsoft (SSO):** es compatible con esta decisión, pero añade un proveedor externo.
- **Códigos por correo o SMS:** también se pueden robar con una página falsa.

## Consecuencias

### Positivas

- El acceso con passkey resiste el phishing y es más rápido que contraseña y código.
- Una fuga de la tabla no permite entrar: solo contiene claves públicas.
- Activarlo es decisión de cada servidor, y apagarlo devuelve el login actual sin perder cuentas.

### Negativas

- Mientras la contraseña con TOTP siga disponible, un atacante puede intentar esa vía.
- Las passkeys sincronizadas dependen de la seguridad de la cuenta de Apple, Google o del gestor que las guarde.
- Los adaptadores dependen de clases de Spring Security que pueden cambiar entre versiones.
- Suma la librería `webauthn4j`, que hay que mantener al día.

### Mitigaciones

- Avisar al usuario de cada passkey nueva y registrar en la auditoría con qué método entró.
- Mantener TOTP y códigos de respaldo como recuperación, y recomendar dos passkeys a los administradores.
- Cubrir los adaptadores con pruebas de contexto completo, para detectar cambios al actualizar Spring Boot.
- Revisión de `@owasp-specialist` antes de integrar la fase 1.

## Referencias

- [Passkeys en Spring Security](https://docs.spring.io/spring-security/reference/servlet/authentication/passkeys.html)
- [`WebAuthnConfigurer` 7.2.1](https://github.com/spring-projects/spring-security/blob/7.2.1/config/src/main/java/org/springframework/security/config/annotation/web/configurers/WebAuthnConfigurer.java)
- [ADR-0053: Identidad externa con JWT RS256](./0053-identidad-externa-jwt-rs256-jwks.md)
- [ADR-0057: Permisos por acción](./0057-permisos-por-accion-y-alcance-por-sitio.md)
- [ADR-0060: Respaldos](./0060-estandar-respaldos-modulos-y-configuracion.md)
