package io.blocktics.auth.service;

import io.blocktics.auth.domain.PersonalApiToken;
import io.blocktics.auth.repository.PersonalApiTokenRepository;
import io.blocktics.platform.security.ApiTokenScope;
import io.blocktics.platform.security.ApiTokenScopeContribution;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PersonalApiTokenServiceTest {

    private final PersonalApiTokenRepository repo = mock(PersonalApiTokenRepository.class);
    private PersonalApiTokenService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ObjectProvider<ApiTokenScopeContribution> contributions = mock(ObjectProvider.class);
        when(contributions.stream()).thenAnswer(call -> Stream.<ApiTokenScopeContribution>of(
            () -> List.of(new ApiTokenScope("pedidos:exportar", "Exportar pedidos"))));
        when(repo.save(any())).thenAnswer(call -> call.getArgument(0));
        service = new PersonalApiTokenService(repo, contributions, mock(SecurityAuditService.class));
    }

    @Test
    void storesOnlyTheHashAndRejectsExpiredTokens() {
        var created = create(List.of("pedidos:exportar"), null);
        ArgumentCaptor<PersonalApiToken> captor = ArgumentCaptor.forClass(PersonalApiToken.class);
        verify(repo).save(captor.capture());
        PersonalApiToken stored = captor.getValue();

        assertThat(created.plainTextToken()).startsWith("btk_");
        assertThat(created.toString()).doesNotContain(created.plainTextToken());
        assertThat(stored.getTokenHash()).hasSize(64).isNotEqualTo(created.plainTextToken());
        assertThat(stored.getExpiresAt()).as("vencimiento por defecto")
            .isBetween(OffsetDateTime.now().plusDays(89), OffsetDateTime.now().plusDays(91));
        assertThat(stored.hasScope("pedidos:exportar")).isTrue();
        assertThat(stored.hasScope("pedidos")).isFalse();

        when(repo.findByTokenHashAndRevokedFalse(stored.getTokenHash())).thenReturn(Optional.of(stored));
        assertThat(service.verify(created.plainTextToken())).isPresent();
        stored.setExpiresAt(OffsetDateTime.now().minusMinutes(5));
        assertThat(service.verify(created.plainTextToken())).isEmpty();
        stored.setExpiresAt(null);
        assertThat(service.verify(created.plainTextToken())).as("sin vencimiento").isEmpty();
    }

    @Test
    void rejectsUnknownScopesAndExcessiveDuration() {
        assertThatThrownBy(() -> create(List.of(), 30)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> create(List.of("pedidos:exportar", "admin:todo"), 30)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> create(List.of("pedidos:exportar"), 366)).isInstanceOf(IllegalArgumentException.class);
        when(repo.countByUserIdAndRevokedFalseAndExpiresAtAfter(any(), any())).thenReturn(20L);
        assertThatThrownBy(() -> create(List.of("pedidos:exportar"), 30)).isInstanceOf(IllegalArgumentException.class);
        verify(repo, never()).save(any());
    }

    private PersonalApiTokenService.CreatedToken create(List<String> scopes, Integer days) {
        return service.createToken(UUID.randomUUID(), UUID.randomUUID(), "Mi app", scopes, days, "10.0.0.1", "test");
    }
}
