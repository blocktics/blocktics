package io.blocktics.monitoring.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.core.AppenderBase;
import io.blocktics.monitoring.service.ActivityMonitor.ActiveRequest;
import io.blocktics.monitoring.service.ComponentResolver.MonitoredComponent;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

/**
 * Cuenta los errores que solo quedan en el log: tareas programadas, eventos y fallos que una app atrapa sin
 * devolver un 500. Ignora los de librerías que no pasan por código de BlockTics ni de una app.
 */
@Component
public class ErrorLogAppender extends AppenderBase<ILoggingEvent>
        implements SmartInitializingSingleton, DisposableBean {

    /** Tomcat repite en el log los errores de peticiones, que ya cuenta {@link RequestActivityInterceptor}. */
    private static final String SERVLET_CONTAINER = "org.apache.catalina.";

    private final ActivityMonitor monitor;
    private final ComponentResolver components;

    public ErrorLogAppender(ActivityMonitor monitor, ComponentResolver components) {
        this.monitor = monitor;
        this.components = components;
    }

    @Override
    public void afterSingletonsInstantiated() {
        if (LoggerFactory.getILoggerFactory() instanceof LoggerContext context) {
            setContext(context);
            setName("blocktics-monitoring");
            start();
            context.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(this);
        }
    }

    @Override
    public void destroy() {
        if (getContext() instanceof LoggerContext context) {
            context.getLogger(Logger.ROOT_LOGGER_NAME).detachAppender(this);
            stop();
        }
    }

    @Override
    protected void append(ILoggingEvent event) {
        if (!event.getLevel().isGreaterOrEqual(Level.ERROR) || event.getLoggerName().startsWith(SERVLET_CONTAINER)) return;
        IThrowableProxy error = rootCause(event.getThrowableProxy());
        MonitoredComponent component = components.ofName(event.getLoggerName());
        ActiveRequest request = monitor.currentRequest();
        String type = error != null ? ErrorTypes.shortName(error.getClassName()) : "Error registrado";
        if (request != null) {
            // Las librerías también registran fallos que la app resuelve (un dato repetido, por ejemplo)
            if (component != null) request.failedWith(type);
            return;
        }
        if (component == null) component = fromStackTrace(event.getThrowableProxy());
        if (component != null) {
            monitor.recordError(component, type, "En segundo plano · " + ErrorTypes.shortName(event.getLoggerName()));
        }
    }

    private MonitoredComponent fromStackTrace(IThrowableProxy error) {
        for (IThrowableProxy e = error; e != null; e = e.getCause()) {
            for (StackTraceElementProxy frame : e.getStackTraceElementProxyArray()) {
                MonitoredComponent component = components.ofName(frame.getStackTraceElement().getClassName());
                if (component != null) return component;
            }
        }
        return null;
    }

    private static IThrowableProxy rootCause(IThrowableProxy error) {
        IThrowableProxy root = error;
        while (root != null && root.getCause() != null) root = root.getCause();
        return root;
    }
}
