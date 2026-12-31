package io.blocktics.monitoring.service;

import io.blocktics.monitoring.service.ActivityMonitor.ActiveRequestDto;
import io.blocktics.monitoring.service.ActivityMonitor.ActivityDto;
import io.blocktics.monitoring.service.ActivityMonitor.ErrorDto;
import io.blocktics.monitoring.service.ComponentResolver.MonitoredComponent;
import io.blocktics.monitoring.service.ResourceReader.ResourcesDto;
import io.blocktics.monitoring.service.ResourceReader.ThreadsDto;
import io.blocktics.monitoring.service.ServiceHealthReader.ServiceDto;
import io.blocktics.monitoring.service.ServiceHealthReader.ServiceHealthDto;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Reúne el estado de la plataforma y decide si algo necesita atención (RULE-MONITOR-001). */
@Service
public class MonitoringService {

    /** Un error deja de pedir atención pasado este tiempo; sigue en los totales y en la lista. */
    static final Duration RECENT = Duration.ofHours(1);
    static final int HIGH_USAGE_PERCENT = 90;

    public enum Level { OK, ATTENTION, PROBLEM }

    public record AppActivityDto(String name, ActivityDto activity, boolean recentErrors) {}

    /** {@code reasons}: por qué el estado no es {@link Level#OK}, primero lo más grave. */
    public record OverviewDto(Level level, List<String> reasons, ResourcesDto resources, ThreadsDto threads,
                              List<ServiceDto> services, List<AppActivityDto> apps, List<ActiveRequestDto> activeRequests,
                              List<ErrorDto> errors) {

        public long appsWithRecentErrors() {
            return apps.stream().filter(AppActivityDto::recentErrors).count();
        }

        /** Hilos de plataforma bloqueados más peticiones bloqueadas en hilos virtuales, que Java no lista. */
        public long blockedThreads() {
            return threads.blocked().size() + activeRequests.stream()
                .filter(r -> r.virtual() && r.state() == Thread.State.BLOCKED).count();
        }

        public List<ActiveRequestDto> slowRequests() {
            return activeRequests.stream().filter(ActiveRequestDto::slow).toList();
        }
    }

    private final ServiceHealthReader health;
    private final ResourceReader resourceReader;
    private final ActivityMonitor activity;
    private final ComponentResolver components;

    public MonitoringService(ServiceHealthReader health, ResourceReader resourceReader, ActivityMonitor activity,
                             ComponentResolver components) {
        this.health = health;
        this.resourceReader = resourceReader;
        this.activity = activity;
        this.components = components;
    }

    public OverviewDto overview() {
        ServiceHealthDto services = health.read();
        ResourcesDto resources = resourceReader.resources();
        ThreadsDto threads = resourceReader.threads();
        List<AppActivityDto> apps = apps(Instant.now());
        List<ActiveRequestDto> active = activity.activeRequests();
        long slow = active.stream().filter(ActiveRequestDto::slow).count();

        List<String> problems = new ArrayList<>();
        if (!services.healthy()) {
            problems.add(services.failing().isEmpty() ? "Un servicio no responde"
                : "No responde: " + String.join(", ", services.failing()));
        }
        if (threads.deadlock()) problems.add("Hay hilos bloqueados entre sí: hace falta reiniciar");

        List<String> warnings = new ArrayList<>();
        List<String> failingApps = apps.stream().filter(AppActivityDto::recentErrors).map(AppActivityDto::name).toList();
        if (!failingApps.isEmpty()) warnings.add("Errores en la última hora: " + String.join(", ", failingApps));
        if (slow > 0) {
            warnings.add((slow == 1 ? "Una petición lleva" : slow + " peticiones llevan") + " más de "
                + ActivityMonitor.SLOW_REQUEST.toSeconds() + " segundos");
        }
        if (resources.database() != null && resources.database().waiting() > 0) {
            warnings.add("Hay peticiones esperando una conexión a la base de datos");
        }
        if (resources.heap().percent() >= HIGH_USAGE_PERCENT) warnings.add("Queda poca memoria para BlockTics");
        if (resources.totalMemory().percent() >= HIGH_USAGE_PERCENT) {
            warnings.add("Queda poca memoria en el " + (resources.memoryLimited() ? "contenedor" : "servidor"));
        }
        if (resources.disk().percent() >= HIGH_USAGE_PERCENT) warnings.add("Queda poco espacio en el disco del servidor");
        if (resources.appCpuPercent() >= HIGH_USAGE_PERCENT) warnings.add("BlockTics está usando casi toda la CPU");

        Level level = !problems.isEmpty() ? Level.PROBLEM : !warnings.isEmpty() ? Level.ATTENTION : Level.OK;
        problems.addAll(warnings);
        return new OverviewDto(level, List.copyOf(problems), resources, threads, services.services(), apps, active,
            activity.recentErrors());
    }

    /** Todas las apps instaladas y el núcleo; primero las que tienen errores recientes y luego las más usadas. */
    private List<AppActivityDto> apps(Instant now) {
        List<MonitoredComponent> all = new ArrayList<>(components.installedApps());
        all.add(ComponentResolver.CORE);
        ActivityDto other = activity.activityOf(ComponentResolver.OTHER);
        if (other.requests() > 0 || other.errors() > 0) all.add(ComponentResolver.OTHER);
        return all.stream()
            .map(c -> {
                ActivityDto a = activity.activityOf(c);
                return new AppActivityDto(c.name(), a,
                    a.lastErrorAt() != null && a.lastErrorAt().isAfter(now.minus(RECENT)));
            })
            .sorted(Comparator.comparing(AppActivityDto::recentErrors).reversed()
                .thenComparing(a -> a.activity().requests(), Comparator.reverseOrder()))
            .toList();
    }
}
