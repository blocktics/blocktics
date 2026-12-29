package io.blocktics.monitoring.service;

import org.springframework.boot.health.actuate.endpoint.CompositeHealthDescriptor;
import org.springframework.boot.health.actuate.endpoint.HealthDescriptor;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.health.contributor.Status;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Estado de los servicios que usa la plataforma, según Actuator y con nombres legibles. */
@Component
public class ServiceHealthReader {

    /** Los que no están aquí se muestran con su nombre técnico. */
    private static final Map<String, String> SERVICE_NAMES = Map.of(
        "db", "Base de datos",
        "redis", "Redis (sesiones y caché)",
        "diskSpace", "Espacio en disco",
        "mail", "Correo",
        "elasticsearch", "Buscador",
        "opensearch", "Buscador");

    /** Datos internos de Spring que no son un servicio; si fallan se muestran igual. */
    private static final List<String> INTERNAL = List.of("ping", "livenessState", "readinessState", "ssl");

    /** Comprobar el correo abre una conexión: no se repite en cada actualización de la pantalla. */
    private static final long CACHE_NANOS = Duration.ofSeconds(30).toNanos();

    public record ServiceDto(String name, boolean up) {}

    public record ServiceHealthDto(boolean healthy, List<ServiceDto> services) {
        public List<String> failing() {
            return services.stream().filter(s -> !s.up()).map(ServiceDto::name).toList();
        }
    }

    private record Cached(ServiceHealthDto health, long atNanos) {}

    private final HealthEndpoint healthEndpoint;
    private volatile Cached cached;

    public ServiceHealthReader(HealthEndpoint healthEndpoint) {
        this.healthEndpoint = healthEndpoint;
    }

    public ServiceHealthDto read() {
        Cached last = cached;
        if (last == null || System.nanoTime() - last.atNanos() > CACHE_NANOS) {
            last = new Cached(check(), System.nanoTime());
            cached = last;
        }
        return last.health();
    }

    private ServiceHealthDto check() {
        HealthDescriptor health = healthEndpoint.health();
        List<ServiceDto> services = health instanceof CompositeHealthDescriptor composite
            ? composite.getComponents().entrySet().stream()
                .filter(e -> !INTERNAL.contains(e.getKey()) || isDown(e.getValue().getStatus()))
                .map(e -> new ServiceDto(SERVICE_NAMES.getOrDefault(e.getKey(), e.getKey()), !isDown(e.getValue().getStatus())))
                .sorted(Comparator.comparing(ServiceDto::name))
                .toList()
            : List.of();
        return new ServiceHealthDto(!isDown(health.getStatus()) && services.stream().allMatch(ServiceDto::up), services);
    }

    private static boolean isDown(Status status) {
        return Status.DOWN.equals(status) || Status.OUT_OF_SERVICE.equals(status);
    }
}
