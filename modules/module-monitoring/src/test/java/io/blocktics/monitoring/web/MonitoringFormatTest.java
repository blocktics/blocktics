package io.blocktics.monitoring.web;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class MonitoringFormatTest {

    private final MonitoringFormat fmt = new MonitoringFormat();

    @Test
    void sizesAndTimesAreReadable() {
        assertThat(fmt.bytes(650L << 20)).isEqualTo("650 MB");
        assertThat(fmt.bytes(3L << 29)).isEqualTo("1,5 GB");
        assertThat(fmt.percent(0)).isEqualTo("< 1 %");
        assertThat(fmt.percent(12)).isEqualTo("12 %");
        assertThat(fmt.millis(35)).isEqualTo("35 ms");
        assertThat(fmt.millis(1230)).isEqualTo("1,2 s");
        assertThat(fmt.duration(Duration.ofSeconds(40))).isEqualTo("40 s");
        assertThat(fmt.duration(Duration.ofMinutes(312))).isEqualTo("5 h 12 min");
        assertThat(fmt.duration(Duration.ofHours(28))).isEqualTo("1 día 4 h");
        assertThat(fmt.duration(Duration.ofHours(76))).isEqualTo("3 días 4 h");
        assertThat(fmt.ago(Instant.now())).isEqualTo("hace un momento");
    }
}
