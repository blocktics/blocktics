package io.blocktics.core.platform;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JdbcMessageOverrideServiceTest {

    @Test
    void buildsLocaleFallbackCandidatesInOrder() {
        assertThat(JdbcMessageOverrideService.localeCandidates(Locale.forLanguageTag("es-CO")))
            .containsExactly("es-CO", "es");
        assertThat(JdbcMessageOverrideService.localeCandidates(Locale.ENGLISH))
            .containsExactly("en");
        assertThat(JdbcMessageOverrideService.localeCandidates(null))
            .containsExactly("es");
    }

    @Test
    @SuppressWarnings("unchecked")
    void resolvesDefaultWithInterpolationWhenNoOverrideExists() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(), any(), any(), any(), any()))
            .thenReturn(List.of());
        when(jdbc.query(anyString(), any(RowMapper.class), any(), any(), any(), any()))
            .thenReturn(List.of());

        JdbcMessageOverrideService service = new JdbcMessageOverrideService(jdbc);
        String text = service.resolve("commerce", "price.from", Locale.forLanguageTag("es-CO"),
            UUID.randomUUID(), UUID.randomUUID(), "Desde {0}", "$25.000");

        assertThat(text).isEqualTo("Desde $25.000");
    }
}
