package io.blocktics.auth.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.web.session.SessionInformationExpiredEvent;

import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

/** RULE-SESSION-001. */
class ExpiredSessionStrategyTest {

    private final ExpiredSessionStrategy strategy =
        new ExpiredSessionStrategy(request -> request.getRequestURI().startsWith("/public/"));

    private String redirectFor(String method, String uri, String query) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setQueryString(query);
        MockHttpServletResponse response = new MockHttpServletResponse();
        strategy.onExpiredSessionDetected(new SessionInformationExpiredEvent(
            new SessionInformation("ana", "s1", new Date()), request, response));
        return response.getRedirectedUrl();
    }

    @Test
    void publicPagesAreShownAgainAsAnonymous() throws Exception {
        assertThat(redirectFor("GET", "/public/sitio/inicio", null)).isEqualTo("/public/sitio/inicio");
        assertThat(redirectFor("GET", "/public/sitio/inicio", "lang=en&q=a%20b")).isEqualTo("/public/sitio/inicio?lang=en&q=a%20b");
    }

    @Test
    void everythingElseGoesToLoginWithANotice() throws Exception {
        assertThat(redirectFor("GET", "/admin/dashboard", null)).isEqualTo("/login?expired");
        assertThat(redirectFor("GET", "/private/sitio/inicio", null)).isEqualTo("/login?expired");
        assertThat(redirectFor("POST", "/public/sitio/inicio", null)).isEqualTo("/login?expired");
    }
}
