package io.blocktics.backup.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BackupRedactorTest {

    @Test
    void detectsSensitiveKeys() {
        assertThat(BackupRedactor.isSensitiveKey("smtp.password")).isTrue();
        assertThat(BackupRedactor.isSensitiveKey("stripe_api_key")).isTrue();
        assertThat(BackupRedactor.isSensitiveKey("webhook.secret")).isTrue();
        assertThat(BackupRedactor.isSensitiveKey("oauth.client_secret")).isTrue();
        assertThat(BackupRedactor.isSensitiveKey("jwt_private_key")).isTrue();
        assertThat(BackupRedactor.isSensitiveKey("access_token")).isTrue();
        assertThat(BackupRedactor.isSensitiveKey("totp_seed")).isTrue();
    }

    @Test
    void allowsNonSensitiveKeys() {
        assertThat(BackupRedactor.isSensitiveKey("site.title")).isFalse();
        assertThat(BackupRedactor.isSensitiveKey("cms.max_pages")).isFalse();
        assertThat(BackupRedactor.isSensitiveKey("theme.primary_color")).isFalse();
        assertThat(BackupRedactor.sanitizeValue("site.title", "Mi Portal")).isEqualTo("Mi Portal");
        assertThat(BackupRedactor.sanitizeValue("smtp.password", "super-secret")).isEqualTo("__REDACTED__");
    }
}
