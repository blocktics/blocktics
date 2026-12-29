package io.blocktics.lifecycle.plugin;

/**
 * Excepcion lanzada cuando un plugin JAR no puede cargarse correctamente.
 * Cubre: JAR invalido, MANIFEST ausente, clase no encontrada,
 * clase que no implementa PlatformApp, y errores de instanciacion.
 */
public class PluginLoadException extends Exception {

    public PluginLoadException(String message) {
        super(message);
    }

    public PluginLoadException(String message, Throwable cause) {
        super(message, cause);
    }
}
