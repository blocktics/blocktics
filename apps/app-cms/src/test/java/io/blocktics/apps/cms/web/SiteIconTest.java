package io.blocktics.apps.cms.web;

import io.blocktics.apps.cms.domain.Site;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SiteIconTest {

    @TempDir
    Path root;
    private Path statics;

    @BeforeEach
    void createStatics() throws IOException {
        statics = Files.createDirectory(root.resolve("static"));
    }

    private SiteIcon icon() {
        return new SiteIcon(new DefaultResourceLoader(), List.of("classpath:/no-existe/", statics.toUri().toString()));
    }

    private static Site site(String favicon) {
        Site site = new Site();
        site.setConfig(Map.of("theme", Map.of("faviconUrl", favicon)));
        return site;
    }

    @Test
    void addressChangesOnlyWhenTheFileChanges() throws IOException {
        Files.writeString(statics.resolve("favicon.ico"), "uno");
        String first = icon().href(site("/favicon.ico"));
        assertThat(first).matches("/favicon\\.ico\\?v=[0-9a-f]{8}");
        assertThat(icon().href(site("/favicon.ico"))).isEqualTo(first);

        Files.writeString(statics.resolve("favicon.ico"), "dos");
        assertThat(icon().href(site("/favicon.ico"))).isNotEqualTo(first).startsWith("/favicon.ico?v=");
    }

    @Test
    void noTagWithoutIcon() {
        assertThat(icon().href(new Site())).isNull();
        assertThat(icon().href(site(""))).isNull();
    }

    @Test
    void otherAddressesAreUsedAsTheyAre() throws IOException {
        Files.writeString(root.resolve("secreto.txt"), "x");
        for (String url : List.of("https://cdn.ejemplo.com/i.png", "//cdn.ejemplo.com/i.png", "/favicon.ico?v=3",
                "/cms/media/no-es-estatico.png", "/../secreto.txt", "/%2e%2e/secreto.txt")) {
            assertThat(icon().href(site(url))).isEqualTo(url);
        }
    }
}
