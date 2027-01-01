package io.blocktics.auth.service;

import io.blocktics.auth.domain.Instance;
import io.blocktics.auth.domain.User;
import io.blocktics.auth.repository.UserRepository;
import io.blocktics.platform.api.SiteContextProvider;
import io.blocktics.platform.api.SiteSummary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MfaAccountLabelTest {

    private final UUID userId = UUID.randomUUID();
    private final UserRepository users = mock(UserRepository.class);
    private final SiteContextProvider sites = mock(SiteContextProvider.class);
    private MfaAccountLabel label;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ObjectProvider<SiteContextProvider> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(sites);
        label = new MfaAccountLabel(users, provider);
    }

    @Test
    void usesTheInstanceNameAndTheRealEmail() {
        userOf("Panadería: Ana", "ana@ejemplo.org");

        assertThat(label.of(userId, "admin")).isEqualTo(new MfaAccountLabel.Label("BlockTics - Panadería Ana", "ana@ejemplo.org"));
    }

    @Test
    void usesTheFirstSiteWhenTheInstanceKeepsItsSeededName() {
        userOf("Default Instance", "ana@ejemplo.org");
        SiteSummary site = new SiteSummary(UUID.randomUUID(), UUID.randomUUID(), "Panadería Ana", "panaderia", null, true);
        when(sites.findSitesForInstance(any())).thenReturn(List.of(site));

        assertThat(label.of(userId, "admin").issuer()).isEqualTo("BlockTics - Panadería Ana");
    }

    @Test
    void stillWorksWithoutProjectOrEmail() {
        userOf("Default Instance", null);
        when(sites.findSitesForInstance(any())).thenThrow(new IllegalStateException("sin CMS"));

        assertThat(label.of(userId, "admin")).isEqualTo(new MfaAccountLabel.Label("BlockTics", "admin"));
    }

    private void userOf(String instanceName, String email) {
        Instance instance = Instance.builder().id(UUID.randomUUID()).name(instanceName).build();
        User user = User.builder().username("admin").email(email).instance(instance).build();
        when(users.findById(userId)).thenReturn(Optional.of(user));
    }
}
