package io.blocktics.core.boot;

/**
 * Fases priorizadas del arranque de BlockTics Core.
 *
 * El servidor responde HTTP desde {@link #SERVER_LISTENING} mientras las tareas
 * secundarias (plugins en disco, auto-instalación de apps bundled, warmup)
 * finalizan en segundo plano con retroalimentación continua.
 */
public enum BootPhase {
    STARTING(5, "Iniciando proceso BlockTics Core"),
    INFRA_CORE(25, "Infraestructura base (DB, Flyway, Redis) lista"),
    SECURITY_KERNEL(45, "Núcleo de seguridad y permisos activo"),
    SERVER_LISTENING(70, "Servidor HTTP escuchando — ejecutando tareas post-arranque"),
    POST_BOOT_TASKS(85, "Cargando plugins y sincronizando apps activas"),
    READY(100, "BlockTics Core completamente operativo"),
    DEGRADED(100, "BlockTics Core operativo con advertencias en tareas post-arranque");

    private final int progressPercent;
    private final String defaultMessage;

    BootPhase(int progressPercent, String defaultMessage) {
        this.progressPercent = progressPercent;
        this.defaultMessage = defaultMessage;
    }

    public int progressPercent() {
        return progressPercent;
    }

    public String defaultMessage() {
        return defaultMessage;
    }
}
