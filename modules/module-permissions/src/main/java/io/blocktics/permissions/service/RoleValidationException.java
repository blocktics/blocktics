package io.blocktics.permissions.service;

/**
 * Error de validación de negocio sobre roles. Su mensaje es seguro para mostrar al usuario.
 */
public class RoleValidationException extends RuntimeException {
    public RoleValidationException(String message) {
        super(message);
    }
}
