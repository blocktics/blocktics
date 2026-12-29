package io.blocktics.apps.cms.widget.provider;

import io.blocktics.platform.widget.PageWidgetRenderContext;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ClientExtensionWidgetProviderTest {

    @Test
    void supportsStyleUrlAliasFullBleedAndLocaleAttribute() {
        ClientExtensionWidgetProvider provider = new ClientExtensionWidgetProvider();
        Map<String, Object> config = Map.of(
                "tagName", "bt-avatar-creator",
                "scriptUrl", "/extensions/avatar/avatar-extension.js",
                "styleUrl", "/extensions/avatar/avatar-extension.css",
                "fullBleed", "true",
                "locale", "en",
                "minHeight", "720px"
        );
        PageWidgetRenderContext ctx = new PageWidgetRenderContext(
                UUID.randomUUID(), UUID.randomUUID(),
                "mi-sitio", "Mi Sitio", "",
                UUID.randomUUID(), "inicio", "Inicio", "",
                "/public/mi-sitio", false, config, Map.of()
        );
        Map<String, Object> templateCtx = new HashMap<>();

        provider.enrichContext("client-extension", ctx, templateCtx);

        assertThat(templateCtx.get("hasValidExtension")).isEqualTo(true);
        assertThat(templateCtx.get("fullBleed")).isEqualTo(true);
        String mount = String.valueOf(templateCtx.get("extensionMountHtml"));
        assertThat(mount).contains("<link rel=\"stylesheet\" href=\"/extensions/avatar/avatar-extension.css\"/>");
        assertThat(mount).contains("data-locale=\"en\"");
        assertThat(mount).contains("<bt-avatar-creator");
    }

    @Test
    void rejectsUnsafeExtensionUrlsAndInvalidTagNames() {
        ClientExtensionWidgetProvider provider = new ClientExtensionWidgetProvider();
        PageWidgetRenderContext ctx = new PageWidgetRenderContext(
                UUID.randomUUID(), UUID.randomUUID(),
                "demo", "Demo", "",
                UUID.randomUUID(), "inicio", "Inicio", "",
                "/public/demo", false,
                Map.of("tagName", "script", "scriptUrl", "javascript:alert(1)"),
                Map.of()
        );
        Map<String, Object> templateCtx = new HashMap<>();

        provider.enrichContext("client-extension", ctx, templateCtx);

        assertThat(templateCtx.get("hasValidExtension")).isEqualTo(false);
        assertThat(String.valueOf(templateCtx.get("extensionError"))).contains("tagName inválido");
    }
}
