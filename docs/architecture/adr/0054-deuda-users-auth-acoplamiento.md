# ADR-0054 — Deuda: module-users depende directamente de module-auth

**Estado:** Deuda documentada (no resuelta)
**Fecha:** 2026-12-05

## Contexto

`module-users` importa directamente entidades y repositorios de `module-auth`:
- `io.blocktics.auth.domain.User`
- `io.blocktics.auth.domain.Role`
- `io.blocktics.auth.repository.UserRepository`
- `io.blocktics.auth.repository.RoleRepository`
- `io.blocktics.auth.repository.InstanceRepository`

Esto viola el principio de módulos con fronteras claras y bloquea que `module-users` pueda compilarse de forma independiente.

## Por qué existe

La migración del monolito legacy a la estructura modular movió `User` y `Role` a `module-auth` como parte del dominio de autenticación. Sin embargo, `User` es también el sujeto principal del dominio de usuarios (perfil, gestión admin), lo que creó un acoplamiento bidirecional implícito.

## Consecuencias actuales

- `module-users` no puede compilarse sin `module-auth` en el classpath
- Los site-repos que quieran usar `module-users` deben incluir también `module-auth`
- Agregar más lógica de usuarios sin pasar por auth es difícil

## Solución futura

Mover `User` y `Role` al SDK (`blocktics-sdk`) como interfaces/contratos, o crear un módulo `module-identity` que los posea y del que tanto `module-auth` como `module-users` dependan.

## Regla mientras no se resuelve

**No agregar nuevos imports de `io.blocktics.auth.*` en `module-users` más allá de los ya existentes.**
Cualquier nueva funcionalidad de usuarios que necesite datos de auth debe pasar por eventos de dominio (`ApplicationEventPublisher`).
