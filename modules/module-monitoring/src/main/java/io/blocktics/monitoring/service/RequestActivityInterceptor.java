package io.blocktics.monitoring.service;

import io.blocktics.monitoring.service.ActivityMonitor.ActiveRequest;
import io.blocktics.monitoring.web.MonitoringController;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.AsyncHandlerInterceptor;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.util.DisconnectedClientHelper;

/**
 * Mide las peticiones de cada app, también las de plugins cargados en caliente. Es además un
 * {@link HandlerExceptionResolver} que solo mira: así conoce el tipo del error aunque otro componente lo convierta
 * en una respuesta 500.
 */
@Component
public class RequestActivityInterceptor implements AsyncHandlerInterceptor, HandlerExceptionResolver, Ordered {

    private static final String ACTIVE = RequestActivityInterceptor.class.getName() + ".ACTIVE";
    private static final String EXCEPTION = RequestActivityInterceptor.class.getName() + ".EXCEPTION";

    private final ActivityMonitor monitor;
    private final ComponentResolver components;

    public RequestActivityInterceptor(ActivityMonitor monitor, ComponentResolver components) {
        this.monitor = monitor;
        this.components = components;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // Los reenvíos internos (página de error, forward) son la misma petición; esta pantalla no se mide a sí misma
        if (request.getDispatcherType() == DispatcherType.REQUEST && handler instanceof HandlerMethod method
                && method.getBeanType() != MonitoringController.class) {
            Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
            request.setAttribute(ACTIVE, monitor.start(components.ofHandler(method.getBeanType()),
                request.getMethod() + " " + (pattern != null ? pattern : "ruta sin nombre")));
        }
        return true;
    }

    @Override
    public ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response, Object handler,
                                         Exception ex) {
        request.setAttribute(EXCEPTION, ex);
        return null;
    }

    /** Respuestas que siguen abiertas (avisos en vivo, descargas): la petición ya se atendió y no cuenta como lenta. */
    @Override
    public void afterConcurrentHandlingStarted(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (request.getAttribute(ACTIVE) instanceof ActiveRequest active) monitor.finish(active);
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        if (request.getDispatcherType() != DispatcherType.REQUEST
                || !(request.getAttribute(ACTIVE) instanceof ActiveRequest active)) return;
        if (response.getStatus() >= 500 || (ex != null && isServerError(ex))) {
            Throwable cause = ex != null ? ex : (Throwable) request.getAttribute(EXCEPTION);
            active.failedWith(cause != null ? ErrorTypes.of(cause) : "Respuesta " + response.getStatus());
        }
        monitor.finish(active);
    }

    /** Un acceso denegado o un navegador que se cierra a mitad de la respuesta no son fallos de la app. */
    private static boolean isServerError(Exception ex) {
        return !(ex instanceof AccessDeniedException) && !(ex instanceof AuthenticationException)
            && !DisconnectedClientHelper.isClientDisconnectedException(ex);
    }
}
