package io.blocktics.apps.cms.visits;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Cuenta las vistas de páginas públicas (ADR-0058). Acumula en memoria y escribe el resumen diario cada 30 segundos;
 * la página nunca espera a la base de datos. El visitante distinto se reconoce con una huella de un día que solo vive
 * en memoria.
 */
@Component
public class VisitRecorder {

    private static final Logger log = LoggerFactory.getLogger(VisitRecorder.class);
    static final ZoneId ZONE = ZoneId.of("America/Bogota");
    static final int MAX_FINGERPRINTS_PER_SITE = 200_000;
    private static final long FLUSH_SECONDS = 30;

    private static final String UPSERT = """
        INSERT INTO site_visits_daily (instance_id, site_id, day, page, source, device, views, visitors)
        VALUES (:instance, :site, :day, :page, :source, :device, :views, :visitors)
        ON CONFLICT (instance_id, site_id, day, page, source, device)
        DO UPDATE SET views = site_visits_daily.views + EXCLUDED.views,
                      visitors = site_visits_daily.visitors + EXCLUDED.visitors""";

    /** Una fila del resumen. */
    record Key(UUID instanceId, UUID siteId, LocalDate day, String page, String source, String device) {}

    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    private Map<Key, int[]> pending = new HashMap<>();
    private LocalDate saltDay;
    private byte[] salt;
    private final Map<UUID, Set<ByteBuffer>> seen = new HashMap<>();
    private ScheduledExecutorService executor;

    @Autowired
    public VisitRecorder(NamedParameterJdbcTemplate jdbc) {
        this(jdbc, Clock.system(ZONE));
    }

    VisitRecorder(NamedParameterJdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @PostConstruct
    void start() {
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "visit-recorder");
            t.setDaemon(true);
            return t;
        });
        executor.scheduleWithFixedDelay(this::flushQuietly, FLUSH_SECONDS, FLUSH_SECONDS, TimeUnit.SECONDS);
    }

    @PreDestroy
    void stop() {
        if (executor != null) executor.shutdownNow();
        flushQuietly();
    }

    /**
     * Registra la vista de una página pública ya servida. Quien llama decide que la página es pública y que el usuario
     * no tiene sesión; aquí se descartan robots, peticiones HTMX, de precarga y las que no son GET.
     */
    public void record(UUID instanceId, UUID siteId, String page, HttpServletRequest request) {
        if (instanceId == null || siteId == null || page == null || request == null) return;
        if (!"GET".equalsIgnoreCase(request.getMethod())) return;
        if (request.getHeader("HX-Request") != null) return;
        if (isPrefetch(request.getHeader("Purpose")) || isPrefetch(request.getHeader("Sec-Purpose"))) return;
        String ua = request.getHeader("User-Agent");
        if (VisitClassifier.isBot(ua)) return;
        String source = VisitClassifier.source(request.getHeader("Referer"), request.getParameter("utm_source"),
            request.getServerName());
        count(instanceId, siteId, page, source, VisitClassifier.device(ua), clientIp(request) + "|" + ua);
    }

    /** Suma una vista; si la huella es nueva en el día y el sitio, también un visitante. */
    synchronized void count(UUID instanceId, UUID siteId, String page, String source, String device, String who) {
        LocalDate today = LocalDate.now(clock);
        if (!today.equals(saltDay)) {
            saltDay = today;
            salt = new byte[32];
            random.nextBytes(salt);
            seen.clear();
        }
        String p = page.length() > 200 ? page.substring(0, 200) : page;
        int[] counts = pending.computeIfAbsent(new Key(instanceId, siteId, today, p, source, device), k -> new int[2]);
        counts[0]++;
        Set<ByteBuffer> site = seen.computeIfAbsent(siteId, k -> new HashSet<>());
        if (site.size() < MAX_FINGERPRINTS_PER_SITE && site.add(fingerprint(siteId, who))) {
            counts[1]++;
        }
    }

    /** Escribe lo acumulado. Si la base de datos falla, se devuelve a la cola para el siguiente intento. */
    public void flush() {
        Map<Key, int[]> batch;
        synchronized (this) {
            if (pending.isEmpty()) return;
            batch = pending;
            pending = new HashMap<>();
        }
        List<SqlParameterSource> rows = new ArrayList<>(batch.size());
        batch.forEach((k, v) -> rows.add(new MapSqlParameterSource()
            .addValue("instance", k.instanceId())
            .addValue("site", k.siteId())
            .addValue("day", Date.valueOf(k.day()))
            .addValue("page", k.page())
            .addValue("source", k.source())
            .addValue("device", k.device())
            .addValue("views", v[0])
            .addValue("visitors", v[1])));
        try {
            jdbc.batchUpdate(UPSERT, rows.toArray(SqlParameterSource[]::new));
        } catch (RuntimeException e) {
            synchronized (this) {
                batch.forEach((k, v) -> {
                    int[] c = pending.computeIfAbsent(k, x -> new int[2]);
                    c[0] += v[0];
                    c[1] += v[1];
                });
            }
            throw e;
        }
    }

    synchronized int pendingRows() {
        return pending.size();
    }

    private void flushQuietly() {
        try {
            flush();
        } catch (RuntimeException e) {
            log.warn("No se pudieron guardar las visitas; se reintenta en {} s: {}", FLUSH_SECONDS, e.toString());
        }
    }

    private ByteBuffer fingerprint(UUID siteId, String who) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update(salt);
            sha.update(siteId.toString().getBytes(StandardCharsets.UTF_8));
            sha.update(who.getBytes(StandardCharsets.UTF_8));
            byte[] full = sha.digest();
            byte[] head = new byte[16];
            System.arraycopy(full, 0, head, 0, 16);
            return ByteBuffer.wrap(head);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean isPrefetch(String header) {
        return header != null && header.toLowerCase(Locale.ROOT).contains("prefetch");
    }

    /** Primera IP de {@code X-Forwarded-For} (si hay un proxy delante) o la del socket. */
    static String clientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            int comma = xff.indexOf(',');
            return (comma >= 0 ? xff.substring(0, comma) : xff).trim();
        }
        return String.valueOf(request.getRemoteAddr());
    }
}
