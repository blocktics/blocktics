package io.blocktics.lifecycle.marketplace;

import java.util.List;

/**
 * Entrada de un componente instalable en el catálogo del BlockTics Marketplace.
 */
public record MarketplaceCatalogEntry(
    String id,
    String appName,
    String name,
    String version,
    String category,
    String vendor,
    String description,
    String coreVersionRange,
    List<String> requires,
    List<String> infraRequirements,
    String downloadUrl,
    String sha256,
    long sizeBytes,
    String fileName
) {
    public MarketplaceCatalogEntry {
        requires = requires == null ? List.of() : List.copyOf(requires);
        infraRequirements = infraRequirements == null ? List.of() : List.copyOf(infraRequirements);
    }

    public boolean hasDownloadArtifact() {
        return downloadUrl != null && !downloadUrl.isBlank()
            && sha256 != null && !sha256.isBlank();
    }
}
