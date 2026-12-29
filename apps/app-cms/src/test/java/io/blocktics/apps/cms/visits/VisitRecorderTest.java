package io.blocktics.apps.cms.visits;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class VisitRecorderTest {

    private static final String UA = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148 Safari/604.1";
    private final UUID instance = UUID.randomUUID();
    private final UUID site = UUID.randomUUID();
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);

    /** Reloj que se puede mover. */
    private static final class MovableClock extends Clock {
        final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-15T15:00:00Z"));
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now.get(); }
    }

    private MockHttpServletRequest request(String ip) {
        MockHttpServletRequest r = new MockHttpServletRequest("GET", "/public/kiosco/catalogo");
        r.setRemoteAddr(ip);
        r.addHeader("User-Agent", UA);
        r.setServerName("kiosco.example");
        return r;
    }

    private SqlParameterSource[] flushAndCapture(VisitRecorder rec) {
        ArgumentCaptor<SqlParameterSource[]> rows = ArgumentCaptor.forClass(SqlParameterSource[].class);
        rec.flush();
        verify(jdbc).batchUpdate(anyString(), rows.capture());
        return rows.getValue();
    }

    @Test
    void sameVisitorTwiceIsTwoViewsAndOneVisitor() {
        VisitRecorder rec = new VisitRecorder(jdbc, new MovableClock());
        rec.record(instance, site, "catalogo", request("10.0.0.1"));
        rec.record(instance, site, "catalogo", request("10.0.0.1"));
        rec.record(instance, site, "catalogo", request("10.0.0.2"));

        SqlParameterSource[] rows = flushAndCapture(rec);
        assertThat(rows).hasSize(1);
        assertThat(rows[0].getValue("views")).isEqualTo(3);
        assertThat(rows[0].getValue("visitors")).isEqualTo(2);
        assertThat(rows[0].getValue("source")).isEqualTo("directo");
        assertThat(rows[0].getValue("device")).isEqualTo("movil");
        assertThat(rows[0].getValue("day").toString()).isEqualTo("2026-12-15");
    }

    @Test
    void visitorCountsOnceAtTheEntryPage() {
        VisitRecorder rec = new VisitRecorder(jdbc, new MovableClock());
        rec.record(instance, site, "inicio", request("10.0.0.1"));
        rec.record(instance, site, "catalogo", request("10.0.0.1"));

        SqlParameterSource[] rows = flushAndCapture(rec);
        int visitors = Arrays.stream(rows).mapToInt(r -> (Integer) r.getValue("visitors")).sum();
        assertThat(visitors).isEqualTo(1);
        assertThat(Arrays.stream(rows).filter(r -> "inicio".equals(r.getValue("page"))).findFirst().orElseThrow()
            .getValue("visitors")).isEqualTo(1);
    }

    @Test
    void newDayCountsTheSamePersonAgain() {
        MovableClock clock = new MovableClock();
        VisitRecorder rec = new VisitRecorder(jdbc, clock);
        rec.record(instance, site, "inicio", request("10.0.0.1"));
        clock.now.set(Instant.parse("2026-12-16T15:00:00Z"));
        rec.record(instance, site, "inicio", request("10.0.0.1"));

        SqlParameterSource[] rows = flushAndCapture(rec);
        assertThat(rows).hasSize(2);
        assertThat(Arrays.stream(rows).mapToInt(r -> (Integer) r.getValue("visitors")).sum()).isEqualTo(2);
    }

    @Test
    void ignoresRobotsHtmxPrefetchAndNonGet() {
        VisitRecorder rec = new VisitRecorder(jdbc, new MovableClock());
        MockHttpServletRequest bot = request("10.0.0.1");
        bot.removeHeader("User-Agent");
        bot.addHeader("User-Agent", "WhatsApp/2.23.20.0 A");
        MockHttpServletRequest htmx = request("10.0.0.1");
        htmx.addHeader("HX-Request", "true");
        MockHttpServletRequest prefetch = request("10.0.0.1");
        prefetch.addHeader("Sec-Purpose", "prefetch;prerender");
        MockHttpServletRequest head = request("10.0.0.1");
        head.setMethod("HEAD");
        for (MockHttpServletRequest r : new MockHttpServletRequest[]{bot, htmx, prefetch, head}) {
            rec.record(instance, site, "inicio", r);
        }
        assertThat(rec.pendingRows()).isZero();
        rec.flush();
        verifyNoInteractions(jdbc);
    }

    @Test
    void failedWriteIsRetriedNextTime() {
        VisitRecorder rec = new VisitRecorder(jdbc, new MovableClock());
        rec.record(instance, site, "inicio", request("10.0.0.1"));
        when(jdbc.batchUpdate(anyString(), any(SqlParameterSource[].class)))
            .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("caída"))
            .thenReturn(new int[]{1});
        assertThatThrownBy(rec::flush).isInstanceOf(RuntimeException.class);
        assertThat(rec.pendingRows()).isEqualTo(1);
        rec.flush();
        assertThat(rec.pendingRows()).isZero();
        verify(jdbc, times(2)).batchUpdate(anyString(), any(SqlParameterSource[].class));
    }

    @Test
    void usesFirstForwardedIp() {
        MockHttpServletRequest r = request("172.18.0.1");
        r.addHeader("X-Forwarded-For", "181.50.1.2, 172.18.0.1");
        assertThat(VisitRecorder.clientIp(r)).isEqualTo("181.50.1.2");
        assertThat(VisitRecorder.clientIp(request("181.50.1.3"))).isEqualTo("181.50.1.3");
    }
}
