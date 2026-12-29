package io.blocktics.auth.passkey;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PasskeySettingsTest {

    @Test
    void offUntilADomainIsConfigured() {
        PasskeySettings settings = new PasskeySettings("", "");
        assertThat(settings.isEnabled()).isFalse();
        assertThat(settings.isAvailableAt("localhost")).isFalse();
    }

    @Test
    void acceptsTheDomainAndItsSubdomains() {
        assertThat(new PasskeySettings("example.com", "").origins()).containsExactly("https://example.com");
        PasskeySettings settings = new PasskeySettings("Example.com", "https://panel.example.com, https://example.com:8443");
        assertThat(settings.isAvailableAt("PANEL.example.com")).isTrue();
        assertThat(settings.isAvailableAt("otra.example.com")).isFalse();
        assertThat(new PasskeySettings("localhost", "http://localhost:8081").isAvailableAt("localhost")).isTrue();
    }

    @ParameterizedTest
    @CsvSource({
        "https://example.com, ''",
        "example.com, http://example.com",
        "example.com, https://evil-example.com",
        "example.com, https://example.com.evil.test",
        "example.com, https://example.com/admin",
        "example.com, https://user@example.com",
        "example.com, *",
    })
    void refusesToStartWithAnUnsafeConfiguration(String rpId, String origins) {
        assertThatThrownBy(() -> new PasskeySettings(rpId, origins)).isInstanceOf(IllegalStateException.class);
    }
}
