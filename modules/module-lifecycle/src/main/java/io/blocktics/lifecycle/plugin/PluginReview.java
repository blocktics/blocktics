package io.blocktics.lifecycle.plugin;

import java.util.List;

/**
 * Lo que un JAR subido declara y lo que pasaría al activarlo. Se muestra antes de ejecutar nada de él.
 *
 * @param token            identifica el archivo en {@code pending/} hasta que se activa o se descarta
 * @param permissions      permisos que declara en {@code plugin.json}
 * @param missing          requisitos que no están cargados
 * @param installedVersion versión activa que reemplazaría, o {@code null} si es nuevo
 * @param restarts         módulos que se reiniciarán por usar el que se reemplaza
 * @param problems         motivos por los que no se puede activar
 * @param warnings         avisos que no impiden activarlo
 */
public record PluginReview(
    String token,
    String fileName,
    long sizeBytes,
    String sha256,
    String id,
    String name,
    String version,
    String vendor,
    String description,
    String form,
    String typeCode,
    List<String> permissions,
    List<String> requires,
    List<String> missing,
    List<String> infraRequirements,
    String installedVersion,
    List<String> restarts,
    List<String> problems,
    List<String> warnings
) {
    public boolean activatable() {
        return problems.isEmpty();
    }

    public String sizeLabel() {
        return sizeBytes < 1024 * 1024
            ? Math.max(1, sizeBytes / 1024) + " KB"
            : String.format(java.util.Locale.ROOT, "%.1f MB", sizeBytes / (1024.0 * 1024.0));
    }
}
