package io.blocktics.monitoring.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import io.blocktics.monitoring.service.ActivityMonitor.ActiveRequest;
import io.blocktics.monitoring.service.ActivityMonitor.ErrorDto;
import io.blocktics.monitoring.service.ComponentResolver.MonitoredComponent;
import io.blocktics.monitoring.web.MonitoringController;
import io.blocktics.platform.app.AppContext;
import io.blocktics.platform.app.AppDescriptor;
import io.blocktics.platform.app.Permission;
import io.blocktics.platform.app.PlatformApp;
import io.blocktics.platform.app.RouteDefinition;
import io.blocktics.registry.AppRegistry;
import jakarta.servlet.DispatcherType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Atribución de peticiones y errores a cada app: interceptor, log y contadores. */
class ActivityTest {

    /** La app de prueba vive en este paquete: sus clases son «de la app». */
    static class TestApp implements PlatformApp {
        @Override public AppDescriptor descriptor() { return AppDescriptor.of("tienda", "1.0.0", "Tienda"); }
        @Override public List<RouteDefinition> routes() { return List.of(); }
        @Override public List<Permission> permissions() { return List.of(); }
        @Override public void onInstall(AppContext ctx) { }
    }

    static class AppHandler {
        public void handle() {}
    }

    private static final MonitoredComponent APP = new MonitoredComponent("app:tienda", "Tienda");
    private static final String PERSONAL = "ana@example.test";

    private final ActivityMonitor monitor = new ActivityMonitor();
    private ComponentResolver components;
    private RequestActivityInterceptor interceptor;
    private ErrorLogAppender appender;

    @BeforeEach
    void setUp() {
        AppRegistry registry = mock(AppRegistry.class);
        when(registry.getInstalledApps()).thenReturn(List.of(new TestApp()));
        @SuppressWarnings("unchecked")
        ObjectProvider<AppRegistry> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(registry);
        components = new ComponentResolver(provider);
        interceptor = new RequestActivityInterceptor(monitor, components);
        appender = new ErrorLogAppender(monitor, components);
    }

    private MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/clientes/" + PERSONAL);
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/clientes/{correo}");
        return request;
    }

    private static HandlerMethod handler() throws NoSuchMethodException {
        return new HandlerMethod(new AppHandler(), "handle");
    }

    private void serve(MockHttpServletRequest request, int status, Exception resolved, Exception thrown) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        interceptor.preHandle(request, response, handler());
        if (resolved != null) assertThat(interceptor.resolveException(request, response, handler(), resolved)).isNull();
        response.setStatus(status);
        interceptor.afterCompletion(request, response, handler(), thrown);
    }

    private void log(String logger, Throwable error) {
        Logger source = new LoggerContext().getLogger(logger);
        appender.append(new LoggingEvent("test", source, Level.ERROR, "falló " + PERSONAL, error, null));
    }

    @Test
    void componentsAreFoundByPackage() {
        assertThat(components.ofName(AppHandler.class.getName())).isEqualTo(APP);
        assertThat(components.ofName("io.blocktics.auth.X")).isEqualTo(ComponentResolver.CORE);
        assertThat(components.ofName("io.blocktics.apps.sinregistro.X")).isEqualTo(ComponentResolver.OTHER);
        assertThat(components.ofName("org.hibernate.X")).isNull();
        assertThat(components.ofHandler(String.class)).isEqualTo(ComponentResolver.OTHER);
    }

    @Test
    void successfulRequestIsCountedAndClosed() throws Exception {
        serve(request(), 200, null, null);
        assertThat(monitor.activityOf(APP).requests()).isEqualTo(1);
        assertThat(monitor.activityOf(APP).errors()).isZero();
        assertThat(monitor.activeRequests()).isEmpty();
        assertThat(monitor.currentRequest()).isNull();
    }

    @Test
    void errorsKeepRootTypeAndRouteButNoPersonalData() throws Exception {
        serve(request(), 500, new IllegalStateException(PERSONAL, new ArithmeticException(PERSONAL)), null);
        serve(request(), 200, null, new IllegalArgumentException(PERSONAL));
        serve(request(), 503, null, null);
        assertThat(monitor.recentErrors()).extracting(ErrorDto::type)
            .containsExactly("Respuesta 503", "IllegalArgumentException", "ArithmeticException");
        assertThat(monitor.recentErrors()).allSatisfy(e -> {
            assertThat(e.place()).isEqualTo("GET /clientes/{correo}");
            assertThat(e.toString()).doesNotContain(PERSONAL);
        });
    }

    @Test
    void deniedAccessAndClientErrorsAreNotFailures() throws Exception {
        serve(request(), 200, null, new AccessDeniedException("no"));
        serve(request(), 404, new IllegalStateException(), null);
        assertThat(monitor.activityOf(APP).requests()).isEqualTo(2);
        assertThat(monitor.activityOf(APP).errors()).isZero();
    }

    @Test
    void forwardsAndTheMonitoringScreenAreNotCounted() throws Exception {
        MockHttpServletRequest forward = request();
        forward.setDispatcherType(DispatcherType.ERROR);
        serve(forward, 500, null, null);
        interceptor.preHandle(request(), new MockHttpServletResponse(), new HandlerMethod(
            new MonitoringController(null), MonitoringController.class.getMethod("page", org.springframework.ui.Model.class)));
        assertThat(monitor.activityOf(APP).requests()).isZero();
        assertThat(monitor.activeRequests()).isEmpty();
    }

    @Test
    void openResponsesStopCountingWhenTheyStart() throws Exception {
        MockHttpServletRequest request = request();
        MockHttpServletResponse response = new MockHttpServletResponse();
        interceptor.preHandle(request, response, handler());
        assertThat(monitor.activeRequests()).singleElement().satisfies(r -> {
            assertThat(r.component()).isEqualTo("Tienda");
            assertThat(r.slow()).isFalse();
        });
        interceptor.afterConcurrentHandlingStarted(request, response, handler());
        interceptor.afterCompletion(request, response, handler(), null);
        assertThat(monitor.activeRequests()).isEmpty();
        assertThat(monitor.activityOf(APP).requests()).isEqualTo(1);
    }

    @Test
    void backgroundErrorsAreAttributedByLoggerOrStackTrace() {
        log("io.blocktics.auth.Limpieza", null);
        log("org.springframework.scheduling.support.TaskUtils", new IllegalStateException(PERSONAL));
        assertThat(monitor.activityOf(ComponentResolver.CORE).errors()).isEqualTo(1);
        // La traza del error creado aquí pasa por el paquete de la app
        assertThat(monitor.activityOf(APP).lastErrorType()).isEqualTo("IllegalStateException");
        assertThat(monitor.recentErrors().toString()).doesNotContain(PERSONAL);
    }

    @Test
    void libraryAndServletContainerLogsAreIgnored() {
        log("org.hibernate.SqlExceptionHelper", null);
        log("org.apache.catalina.core.ContainerBase", new IllegalStateException());
        assertThat(monitor.recentErrors()).isEmpty();
    }

    @Test
    void errorLoggedDuringARequestCountsOnce() {
        ActiveRequest request = monitor.start(APP, "GET /x");
        log("org.hibernate.SqlExceptionHelper", null);
        log(AppHandler.class.getName(), new IllegalStateException());
        log(AppHandler.class.getName(), new ArithmeticException());
        monitor.finish(request);
        monitor.finish(request);
        assertThat(monitor.activityOf(APP).errors()).isEqualTo(1);
        assertThat(monitor.activityOf(APP).requests()).isEqualTo(1);
        assertThat(monitor.activityOf(APP).lastErrorType()).isEqualTo("IllegalStateException");
    }

    @Test
    void recentErrorsAreBounded() {
        for (int i = 0; i < ActivityMonitor.MAX_RECENT_ERRORS + 10; i++) monitor.recordError(APP, "E" + i, "x");
        assertThat(monitor.recentErrors()).hasSize(ActivityMonitor.MAX_RECENT_ERRORS)
            .first().extracting(ErrorDto::type).isEqualTo("E59");
        assertThat(monitor.activityOf(APP).errors()).isEqualTo(60);
    }
}
