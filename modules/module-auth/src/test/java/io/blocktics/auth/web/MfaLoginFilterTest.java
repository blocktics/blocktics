package io.blocktics.auth.web;

import io.blocktics.auth.domain.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Dos peticiones simultáneas pueden dejar en la sesión la cuenta de una y el estado de otra. */
class MfaLoginFilterTest {

    private final User user = new User();

    @BeforeEach
    void authenticated() {
        user.setId(UUID.randomUUID());
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void completedLoginContinues() throws Exception {
        assertThat(request(new LoginStage(user.getId(), false, false))).isNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
    }

    @Test
    void pendingCodeGoesToTheMfaStep() throws Exception {
        assertThat(request(new LoginStage(user.getId(), true, false))).isEqualTo("/login/mfa");
    }

    @Test
    void anotherAccountsLoginDoesNotCount() throws Exception {
        assertThat(request(new LoginStage(UUID.randomUUID(), false, false))).isNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void sessionWithoutACompletedLoginDoesNotCount() throws Exception {
        assertThat(request(null)).isNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    private String request(LoginStage stage) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/admin/dashboard");
        if (stage != null) stage.saveIn(request.getSession());
        MockHttpServletResponse response = new MockHttpServletResponse();
        new MfaLoginFilter().doFilter(request, response, new MockFilterChain());
        return response.getRedirectedUrl();
    }
}
