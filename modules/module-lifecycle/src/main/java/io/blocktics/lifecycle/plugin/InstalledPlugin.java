package io.blocktics.lifecycle.plugin;

import java.nio.file.Path;
import java.util.List;

/**
 * JAR cargado en el servidor, sea cual sea el cargador que lo atiende.
 *
 * @param usedBy módulos que dejarían de funcionar sin él; mientras existan no se puede retirar
 */
public record InstalledPlugin(
    String id,
    String version,
    String form,
    String typeCode,
    Path jarPath,
    List<String> requires,
    List<String> usedBy
) {
    public String fileName() {
        return jarPath.getFileName().toString();
    }
}
