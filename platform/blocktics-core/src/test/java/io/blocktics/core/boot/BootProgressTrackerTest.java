package io.blocktics.core.boot;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BootProgressTrackerTest {

    @Test
    void tracksPhasesAndReadyState() {
        BootProgressTracker tracker = new BootProgressTracker();
        assertThat(tracker.snapshot().ready()).isFalse();
        assertThat(tracker.snapshot().phase()).isEqualTo(BootPhase.INFRA_CORE.name());

        tracker.recordPhase(BootPhase.SERVER_LISTENING, "HTTP activo");
        assertThat(tracker.snapshot().progressPercent()).isEqualTo(70);
        assertThat(tracker.snapshot().ready()).isFalse();

        tracker.setActiveApps(List.of("cms@1.0.0", "workflows@1.0.0"));
        tracker.recordPhase(BootPhase.READY, "Operativo");

        var snap = tracker.snapshot();
        assertThat(snap.ready()).isTrue();
        assertThat(snap.progressPercent()).isEqualTo(100);
        assertThat(snap.activeApps()).containsExactly("cms@1.0.0", "workflows@1.0.0");
        assertThat(snap.phases()).hasSizeGreaterThanOrEqualTo(3);
    }
}
