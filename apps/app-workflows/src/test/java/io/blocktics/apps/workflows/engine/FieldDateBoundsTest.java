package io.blocktics.apps.workflows.engine;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class FieldDateBoundsTest {

    @BeforeEach
    void fixClock() {
        FieldDateBounds.useClock(Clock.fixed(Instant.parse("2026-12-13T12:00:00Z"), ZoneOffset.UTC));
    }

    @AfterEach
    void resetClock() {
        FieldDateBounds.useClock(null);
    }

    @Test
    void resolvesRelativeAndIsoBounds() {
        assertEquals("2026-12-13", FieldDateBounds.resolveIso("today"));
        assertEquals("2026-12-15", FieldDateBounds.resolveIso("today+2"));
        assertEquals("2026-12-06", FieldDateBounds.resolveIso("TODAY - 7"));
        assertEquals("2027-01-31", FieldDateBounds.resolveIso("2027-01-31"));
        assertNull(FieldDateBounds.resolveIso("mañana"));
        assertNull(FieldDateBounds.resolveIso(""));
        assertNull(FieldDateBounds.resolveIso(null));
    }

    @Test
    void validatesAgainstBounds() {
        assertNull(FieldDateBounds.validate("2026-12-14", "today+1", "2026-12-31", "Fecha"));
        assertNotNull(FieldDateBounds.validate("2026-12-13", "today+1", null, "Fecha"));
        assertNotNull(FieldDateBounds.validate("2027-01-01", null, "2026-12-31", "Fecha"));
        assertNotNull(FieldDateBounds.validate("13/12/2026", null, null, "Fecha"));
        assertNull(FieldDateBounds.validate("2026-12-01", "no-valido", null, "Fecha"), "límite inválido se ignora");
    }
}
