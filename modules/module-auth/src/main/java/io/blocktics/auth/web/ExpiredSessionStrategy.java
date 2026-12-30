package io.blocktics.auth.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.session.SessionInformationExpiredEvent;
import org.springframework.security.web.session.SessionInformationExpiredStrategy;
import org.springframework.security.web.util.matcher.RequestMatcher;

import java.io.IOException;

/**
 * RULE-SESSION-001: qué ve quien vuelve con una sesión cerrada por superar el máximo.
 *
 * <p>Spring Security ya cerró esa sesión al llegar aquí. En una página pública se repite la visita como anónimo;
 * en el resto se va al login con un aviso.
 */
public class ExpiredSessionStrategy implements SessionInformationExpiredStrategy {

    public static final String LOGIN_URL = "/login?expired";

    private final RequestMatcher publicPages;

    public ExpiredSessionStrategy(RequestMatcher publicPages) {
        this.publicPages = publicPages;
    }

    @Override
    public void onExpiredSessionDetected(SessionInformationExpiredEvent event) throws IOException {
        HttpServletRequest request = event.getRequest();
        // Solo lecturas: un envío no se puede repetir con una redirección sin perder sus datos.
        if (HttpMethod.GET.matches(request.getMethod()) && publicPages.matches(request)) {
            String query = request.getQueryString();
            event.getResponse().sendRedirect(request.getRequestURI() + (query != null ? "?" + query : ""));
            return;
        }
        event.getResponse().sendRedirect(request.getContextPath() + LOGIN_URL);
    }
}
