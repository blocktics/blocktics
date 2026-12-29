package io.blocktics.core.boot;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Rastreador thread-safe del progreso de arranque de BlockTics Core.
 *
 * Expone una instantánea inmutable sin PII para:
 * - Retroalimentación estructurada en consola por fase (tiempos en ms).
 * - Endpoint público {@code GET /api/v1/system/boot-status}.
 */
@Component
public class BootProgressTracker {

    private static final Logger log = LoggerFactory.getLogger(BootProgressTracker.class);

    private final Instant startedAt = Instant.now();
    private final AtomicReference<BootPhase> currentPhase = new AtomicReference<>(BootPhase.STARTING);
    private final AtomicReference<String> currentMessage = new AtomicReference<>(BootPhase.STARTING.defaultMessage());
    private final CopyOnWriteArrayList<PhaseRecord> completedPhases = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<String> activeApps = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<String> warnings = new CopyOnWriteArrayList<>();
    private volatile long lastTransitionMillis = System.currentTimeMillis();

    public BootProgressTracker() {
        recordPhase(BootPhase.INFRA_CORE, BootPhase.INFRA_CORE.defaultMessage());
    }

    public void recordPhase(BootPhase phase, String message) {
        long now = System.currentTimeMillis();
        long durationMs = Math.max(0L, now - lastTransitionMillis);
        lastTransitionMillis = now;

        String effectiveMessage = (message == null || message.isBlank()) ? phase.defaultMessage() : message;
        currentPhase.set(phase);
        currentMessage.set(effectiveMessage);
        completedPhases.add(new PhaseRecord(phase.name(), effectiveMessage, durationMs, Instant.ofEpochMilli(now)));

        log.info("[BOOT {}%] {} — {} ({} ms)",
            phase.progressPercent(), phase.name(), effectiveMessage, durationMs);
    }

    public void recordWarning(String warning) {
        if (warning != null && !warning.isBlank()) {
            warnings.add(warning);
            log.warn("[BOOT WARN] {}", warning);
        }
    }

    public void setActiveApps(List<String> apps) {
        activeApps.clear();
        if (apps != null) {
            activeApps.addAll(apps);
        }
    }

    public BootStatusSnapshot snapshot() {
        BootPhase phase = currentPhase.get();
        long uptimeMs = Math.max(0L, Instant.now().toEpochMilli() - startedAt.toEpochMilli());
        boolean ready = phase == BootPhase.READY || phase == BootPhase.DEGRADED;
        return new BootStatusSnapshot(
            phase.name(),
            ready,
            phase.progressPercent(),
            currentMessage.get(),
            startedAt,
            uptimeMs,
            List.copyOf(new ArrayList<>(completedPhases)),
            List.copyOf(new ArrayList<>(activeApps)),
            List.copyOf(new ArrayList<>(warnings))
        );
    }

    public record PhaseRecord(
        String phase,
        String message,
        long durationMs,
        Instant completedAt
    ) {}

    public record BootStatusSnapshot(
        String phase,
        boolean ready,
        int progressPercent,
        String message,
        Instant startedAt,
        long uptimeMs,
        List<PhaseRecord> phases,
        List<String> activeApps,
        List<String> warnings
    ) {}
}
