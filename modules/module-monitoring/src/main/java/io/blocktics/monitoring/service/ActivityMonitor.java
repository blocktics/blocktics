package io.blocktics.monitoring.service;

import io.blocktics.monitoring.service.ComponentResolver.MonitoredComponent;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Peticiones y errores de cada app desde el último arranque. Solo en memoria y con tamaño acotado: un contador por
 * app y los últimos {@value #MAX_RECENT_ERRORS} errores.
 *
 * <p>De cada error se guarda el tipo y la ruta declarada ({@code /admin/users/{id}}), nunca el mensaje ni la
 * dirección real: ambos pueden llevar datos personales.</p>
 */
@Component
public class ActivityMonitor {

    public static final Duration SLOW_REQUEST = Duration.ofSeconds(10);
    static final int MAX_RECENT_ERRORS = 50;

    /** Petición que se está atendiendo. */
    public static final class ActiveRequest {
        private final MonitoredComponent component;
        private final String route;
        private final long startNanos;
        private final Thread thread = Thread.currentThread();
        private volatile String errorType;

        private ActiveRequest(MonitoredComponent component, String route, long startNanos) {
            this.component = component;
            this.route = route;
            this.startNanos = startNanos;
        }

        /** Anota un error ocurrido durante la petición; vale el primero, que suele ser la causa. */
        void failedWith(String type) {
            if (errorType == null) errorType = type;
        }
    }

    public record ActivityDto(long requests, long averageMillis, long maxMillis, long errors, Instant lastErrorAt,
                              String lastErrorType) {
        static final ActivityDto NONE = new ActivityDto(0, 0, 0, 0, null, null);
    }

    public record ErrorDto(Instant at, String component, String type, String place) {}

    public record ActiveRequestDto(String component, String route, long seconds, Thread.State state, boolean virtual) {
        public boolean slow() {
            return seconds >= SLOW_REQUEST.toSeconds();
        }
    }

    private static final class Counters {
        long requests;
        long totalNanos;
        long maxNanos;
        long errors;
        Instant lastErrorAt;
        String lastErrorType;

        synchronized void request(long nanos) {
            requests++;
            totalNanos += nanos;
            maxNanos = Math.max(maxNanos, nanos);
        }

        synchronized void error(Instant at, String type) {
            errors++;
            lastErrorAt = at;
            lastErrorType = type;
        }

        synchronized ActivityDto toDto() {
            long average = requests == 0 ? 0 : totalNanos / requests;
            return new ActivityDto(requests, average / 1_000_000, maxNanos / 1_000_000, errors, lastErrorAt, lastErrorType);
        }
    }

    private final Map<String, Counters> counters = new ConcurrentHashMap<>();
    private final Set<ActiveRequest> active = ConcurrentHashMap.newKeySet();
    private final Deque<ErrorDto> recentErrors = new ArrayDeque<>();
    private final ThreadLocal<ActiveRequest> current = new ThreadLocal<>();

    ActiveRequest start(MonitoredComponent component, String route) {
        ActiveRequest request = new ActiveRequest(component, route, System.nanoTime());
        active.add(request);
        current.set(request);
        return request;
    }

    /** Cierra la petición. Si ya estaba cerrada no hace nada. */
    void finish(ActiveRequest request) {
        if (current.get() == request) current.remove();
        if (!active.remove(request)) return;
        countersOf(request.component).request(System.nanoTime() - request.startNanos);
        if (request.errorType != null) recordError(request.component, request.errorType, request.route);
    }

    /** Petición que atiende este hilo, o nulo si es una tarea en segundo plano. */
    ActiveRequest currentRequest() {
        return current.get();
    }

    void recordError(MonitoredComponent component, String type, String place) {
        Instant now = Instant.now();
        countersOf(component).error(now, type);
        synchronized (recentErrors) {
            recentErrors.addFirst(new ErrorDto(now, component.name(), type, place));
            if (recentErrors.size() > MAX_RECENT_ERRORS) recentErrors.removeLast();
        }
    }

    public ActivityDto activityOf(MonitoredComponent component) {
        Counters found = counters.get(component.id());
        return found == null ? ActivityDto.NONE : found.toDto();
    }

    public List<ErrorDto> recentErrors() {
        synchronized (recentErrors) {
            return List.copyOf(recentErrors);
        }
    }

    /** Peticiones en curso, primero las que más tardan. */
    public List<ActiveRequestDto> activeRequests() {
        long now = System.nanoTime();
        return active.stream()
            .map(r -> new ActiveRequestDto(r.component.name(), r.route,
                Duration.ofNanos(now - r.startNanos).toSeconds(), r.thread.getState(), r.thread.isVirtual()))
            .sorted(Comparator.comparingLong(ActiveRequestDto::seconds).reversed())
            .toList();
    }

    private Counters countersOf(MonitoredComponent component) {
        return counters.computeIfAbsent(component.id(), id -> new Counters());
    }
}
