package io.blocktics.lifecycle.marketplace;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Configuración del BlockTics Marketplace ({@code blocktics.marketplace.*}).
 */
@Component
@ConfigurationProperties(prefix = "blocktics.marketplace")
public class MarketplaceProperties {

    private boolean enabled = true;
    private String coreVersion = "2.0.0";
    private String catalogUrl = "classpath:marketplace/default-catalog.json";
    private List<String> allowedDownloadHosts = new ArrayList<>(List.of(
        "marketplace.blocktics.io",
        "github.com",
        "objects.githubusercontent.com"
    ));
    private long maxJarSizeBytes = 104_857_600L; // 100 MB

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getCoreVersion() {
        return coreVersion;
    }

    public void setCoreVersion(String coreVersion) {
        this.coreVersion = coreVersion;
    }

    public String getCatalogUrl() {
        return catalogUrl;
    }

    public void setCatalogUrl(String catalogUrl) {
        this.catalogUrl = catalogUrl;
    }

    public List<String> getAllowedDownloadHosts() {
        return allowedDownloadHosts;
    }

    public void setAllowedDownloadHosts(List<String> allowedDownloadHosts) {
        this.allowedDownloadHosts = allowedDownloadHosts == null ? new ArrayList<>() : new ArrayList<>(allowedDownloadHosts);
    }

    public long getMaxJarSizeBytes() {
        return maxJarSizeBytes;
    }

    public void setMaxJarSizeBytes(long maxJarSizeBytes) {
        this.maxJarSizeBytes = maxJarSizeBytes;
    }
}
