package io.blocktics.core.storage;

import io.blocktics.monitoring.service.StoredFilesSize;
import io.blocktics.platform.storage.MediaStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Almacenamiento de objetos en un servicio compatible con S3 usando direcciones path-style
 * ({@code endpoint/bucket/clave}), como <strong>SeaweedFS</strong>, Garage o MinIO.
 *
 * <p>Crea el bucket automáticamente en la primera escritura. Soporta lecturas parciales ({@code Range})
 * para streaming de video HTTP 206.</p>
 */
public class S3MediaStorage implements MediaStorage, StoredFilesSize {

    private static final Logger log = LoggerFactory.getLogger(S3MediaStorage.class);
    private static final DateTimeFormatter AMZ_DATE = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");
    private static final String EMPTY_SHA256 = SigV4.sha256Hex(new byte[0]);
    private static final Pattern CONTENT_RANGE = Pattern.compile("bytes\\s+(\\d+)-(\\d+)/(\\d+)");
    private static final Pattern LISTED = Pattern.compile("<Key>([^<]*)</Key>|<Size>(\\d+)</Size>");

    private final URI endpoint;
    private final String bucket;
    private final String region;
    private final String accessKey;
    private final String secretKey;
    private final HttpClient http;
    private volatile boolean bucketReady;

    public S3MediaStorage(String endpoint, String bucket, String region, String accessKey, String secretKey) {
        this.endpoint = URI.create(endpoint.endsWith("/") ? endpoint.substring(0, endpoint.length() - 1) : endpoint);
        this.bucket = MediaStorage.checkKey(bucket);
        this.region = region == null || region.isBlank() ? "us-east-1" : region;
        this.accessKey = accessKey;
        this.secretKey = secretKey;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @Override
    public String kind() {
        return "s3";
    }

    @Override
    public void put(String key, byte[] data, String contentType) {
        ensureBucket();
        HttpResponse<byte[]> res = send("PUT", "/" + bucket + "/" + MediaStorage.checkKey(key), data, contentType, null);
        if (res.statusCode() / 100 != 2) {
            throw new IllegalStateException("El almacenamiento S3 respondió " + res.statusCode() + " al guardar.");
        }
    }

    @Override
    public Optional<StoredObject> get(String key) {
        HttpResponse<byte[]> res = send("GET", "/" + bucket + "/" + MediaStorage.checkKey(key), null, null, null);
        if (res.statusCode() == 404) {
            return Optional.empty();
        }
        if (res.statusCode() / 100 != 2) {
            throw new IllegalStateException("El almacenamiento S3 respondió " + res.statusCode() + " al leer.");
        }
        String type = res.headers().firstValue("content-type").orElse("application/octet-stream");
        String etag = res.headers().firstValue("etag").orElse(null);
        byte[] body = res.body();
        return Optional.of(new StoredObject(body, type, etag, body.length));
    }

    @Override
    public Optional<StoredRange> getRange(String key, long start, long end) {
        if (start < 0) {
            throw new IllegalArgumentException("El inicio del rango no puede ser negativo.");
        }
        String rangeHeader = end >= start ? ("bytes=" + start + "-" + end) : ("bytes=" + start + "-");
        HttpResponse<byte[]> res = send("GET", "/" + bucket + "/" + MediaStorage.checkKey(key), null, null, rangeHeader);
        if (res.statusCode() == 404 || res.statusCode() == 416) {
            return Optional.empty();
        }
        if (res.statusCode() != 206 && res.statusCode() != 200) {
            throw new IllegalStateException("El almacenamiento S3 respondió " + res.statusCode() + " al leer rango.");
        }
        String type = res.headers().firstValue("content-type").orElse("application/octet-stream");
        String etag = res.headers().firstValue("etag").orElse(null);
        byte[] body = res.body();

        if (res.statusCode() == 206) {
            Optional<String> cr = res.headers().firstValue("content-range");
            if (cr.isPresent()) {
                Matcher m = CONTENT_RANGE.matcher(cr.get());
                if (m.matches()) {
                    long rs = Long.parseLong(m.group(1));
                    long re = Long.parseLong(m.group(2));
                    long total = Long.parseLong(m.group(3));
                    return Optional.of(new StoredRange(body, type, etag, rs, re, total));
                }
            }
            long actualEnd = start + Math.max(0, body.length - 1);
            return Optional.of(new StoredRange(body, type, etag, start, actualEnd, actualEnd + 1));
        }

        // Fallback si el servidor S3 devolvió 200 completo ignorando Range
        long total = body.length;
        if (start >= total) {
            return Optional.empty();
        }
        long clampedEnd = (end >= start && end < total) ? end : (total - 1);
        byte[] slice = Arrays.copyOfRange(body, (int) start, (int) clampedEnd + 1);
        return Optional.of(new StoredRange(slice, type, etag, start, clampedEnd, total));
    }

    @Override
    public boolean exists(String key) {
        HttpResponse<byte[]> res = send("HEAD", "/" + bucket + "/" + MediaStorage.checkKey(key), null, null, null);
        if (res.statusCode() == 404) {
            return false;
        }
        if (res.statusCode() / 100 == 2) {
            return true;
        }
        throw new IllegalStateException("El almacenamiento S3 respondió " + res.statusCode() + " al verificar existencia.");
    }

    @Override
    public void delete(String key) {
        HttpResponse<byte[]> res = send("DELETE", "/" + bucket + "/" + MediaStorage.checkKey(key), null, null, null);
        if (res.statusCode() / 100 != 2 && res.statusCode() != 404) {
            throw new IllegalStateException("El almacenamiento S3 respondió " + res.statusCode() + " al borrar.");
        }
    }

    /** Suma los tamaños de la lista del bucket, que llega en páginas de hasta 1000 archivos. */
    @Override
    public long storedBytes() {
        long total = 0;
        String last = "";
        while (true) {
            // Los parámetros van en orden alfabético: así los exige la firma
            HttpResponse<byte[]> res = send("GET", "/" + bucket, "list-type=2&max-keys=1000&start-after="
                    + SigV4.encodePath(last).replace("/", "%2F"), null, null, null);
            if (res.statusCode() == 404) return 0;
            if (res.statusCode() / 100 != 2) {
                throw new IllegalStateException("El almacenamiento S3 respondió " + res.statusCode() + " al listar.");
            }
            String xml = new String(res.body(), StandardCharsets.UTF_8);
            String previous = last;
            Matcher m = LISTED.matcher(xml);
            while (m.find()) {
                if (m.group(1) != null) last = m.group(1);
                else total += Long.parseLong(m.group(2));
            }
            if (last.equals(previous) || !xml.contains("<IsTruncated>true</IsTruncated>")) return total;
        }
    }

    private void ensureBucket() {
        if (bucketReady) return;
        synchronized (this) {
            if (bucketReady) return;
            HttpResponse<byte[]> head = send("HEAD", "/" + bucket, null, null, null);
            if (head.statusCode() == 404) {
                HttpResponse<byte[]> created = send("PUT", "/" + bucket, new byte[0], null, null);
                if (created.statusCode() / 100 != 2 && created.statusCode() != 409) {
                    throw new IllegalStateException("No se pudo crear el bucket '" + bucket + "' (" + created.statusCode() + ").");
                }
                log.info("Bucket S3 '{}' creado en {}", bucket, endpoint);
            } else if (head.statusCode() / 100 != 2) {
                throw new IllegalStateException("El almacenamiento S3 respondió " + head.statusCode() + " al revisar el bucket.");
            }
            bucketReady = true;
        }
    }

    private HttpResponse<byte[]> send(String method, String path, byte[] body, String contentType, String range) {
        return send(method, path, "", body, contentType, range);
    }

    private HttpResponse<byte[]> send(String method, String path, String query, byte[] body, String contentType, String range) {
        String canonicalUri = SigV4.encodePath(endpoint.getPath() + path);
        URI uri = URI.create(endpoint.getScheme() + "://" + endpoint.getRawAuthority() + canonicalUri
                + (query.isEmpty() ? "" : "?" + query));
        String amzDate = ZonedDateTime.now(ZoneOffset.UTC).format(AMZ_DATE);
        String payloadHash = body == null || body.length == 0 ? EMPTY_SHA256 : SigV4.sha256Hex(body);
        Map<String, String> signed = new LinkedHashMap<>();
        signed.put("host", endpoint.getRawAuthority());
        signed.put("x-amz-content-sha256", payloadHash);
        signed.put("x-amz-date", amzDate);
        if (contentType != null) signed.put("content-type", contentType);
        if (range != null) signed.put("range", range);

        String auth = SigV4.authorization(method, canonicalUri, query, signed, payloadHash, amzDate, region, "s3", accessKey, secretKey);
        HttpRequest.Builder req = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(120))
                .header("x-amz-content-sha256", payloadHash)
                .header("x-amz-date", amzDate)
                .header("Authorization", auth);
        if (contentType != null) req.header("Content-Type", contentType);
        if (range != null) req.header("Range", range);

        HttpRequest.BodyPublisher pub = body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofByteArray(body);
        req.method(method, pub);
        try {
            return http.send(req.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException e) {
            throw new IllegalStateException("No hay conexión con el almacenamiento S3 (" + endpoint + ").", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Se interrumpió la conexión con el almacenamiento S3.", e);
        }
    }
}
