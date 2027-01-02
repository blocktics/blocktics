package io.blocktics.lifecycle.marketplace;

import io.blocktics.lifecycle.plugin.PluginLoadException;
import io.blocktics.lifecycle.plugin.PluginStorageService;
import io.blocktics.registry.AppRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class MarketplaceServiceTest {

    private MarketplaceProperties properties;
    private MarketplaceService service;

    @BeforeEach
    void setUp() {
        properties = new MarketplaceProperties();
        properties.setCoreVersion("2.0.0");
        properties.setCatalogUrl("classpath:marketplace/default-catalog.json");
        properties.setAllowedDownloadHosts(List.of("plugins.example.com", "github.com"));

        AppRegistry appRegistry = new AppRegistry(List.of());
        PluginStorageService storageService = mock(PluginStorageService.class);
        service = new MarketplaceService(properties, storageService, appRegistry, new DefaultResourceLoader());
    }

    @Test
    void loadsAndFiltersDefaultCatalog() {
        var all = service.listCatalog("", "");
        assertThat(all).isNotEmpty();
        assertThat(all).anyMatch(i -> "io.blocktics.plugins.notifications".equals(i.entry().id()));

        var filtered = service.listCatalog("notificaciones", "plataforma");
        assertThat(filtered).hasSize(1);
        assertThat(filtered.get(0).compatible()).isTrue();
    }

    @Test
    void blocksUnallowedHostsAndInsecureHttp() throws Exception {
        service.validateAllowedDownloadUri(URI.create("https://plugins.example.com/plugins/app-ejemplo-2.0.0.jar"));

        assertThatThrownBy(() -> service.validateAllowedDownloadUri(URI.create("https://evil.example.com/a.jar")))
            .isInstanceOf(PluginLoadException.class)
            .hasMessageContaining("allowlist");

        assertThatThrownBy(() -> service.validateAllowedDownloadUri(URI.create("http://plugins.example.com/a.jar")))
            .isInstanceOf(PluginLoadException.class)
            .hasMessageContaining("HTTPS");
    }

    @Test
    void onlyGitHubIsAllowedByDefault() {
        assertThat(new MarketplaceProperties().getAllowedDownloadHosts())
            .containsExactly("github.com", "objects.githubusercontent.com");
    }

    @Test
    void verifiesSha256Integrity() throws Exception {
        byte[] payload = "blocktics-plugin-jar-bytes".getBytes(StandardCharsets.UTF_8);
        String validHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload));

        MarketplaceService.verifySha256(payload, validHash, "app-ejemplo");

        assertThatThrownBy(() -> MarketplaceService.verifySha256(payload, "0000deadbeef", "app-ejemplo"))
            .isInstanceOf(PluginLoadException.class)
            .hasMessageContaining("SHA-256");
    }
}
