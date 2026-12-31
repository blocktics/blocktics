package io.blocktics.core.storage;

import com.sun.net.httpserver.HttpServer;
import io.blocktics.platform.storage.MediaStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Pruebas del almacenamiento unificado SeaweedFS (S3) y disco local (ADR-0059). */
class MediaStorageTest {

    @TempDir
    Path tempDir;

    @Test
    void sigV4MatchesOfficialAwsTestVector() {
        // Vector oficial de AWS S3 SigV4: GET /test.txt
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("host", "examplebucket.s3.amazonaws.com");
        headers.put("range", "bytes=0-9");
        headers.put("x-amz-content-sha256", "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
        headers.put("x-amz-date", "20130524T000000Z");

        String auth = SigV4.authorization(
                "GET",
                "/test.txt",
                "",
                headers,
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                "20130524T000000Z",
                "us-east-1",
                "s3",
                "AKIAIOSFODNN7EXAMPLE",
                "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY"
        );

        assertThat(auth).isEqualTo(
                "AWS4-HMAC-SHA256 Credential=AKIAIOSFODNN7EXAMPLE/20130524/us-east-1/s3/aws4_request, "
                        + "SignedHeaders=host;range;x-amz-content-sha256;x-amz-date, "
                        + "Signature=f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41"
        );
    }

    @Test
    void rejectsPathTraversalAndInvalidKeys() {
        assertThatThrownBy(() -> MediaStorage.checkKey("../secret.txt")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MediaStorage.checkKey("/leading/slash.png")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MediaStorage.checkKey("a/../b.mp4")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MediaStorage.checkKey("UPPER/file.jpg")).isInstanceOf(IllegalArgumentException.class);
        assertThat(MediaStorage.checkKey("inst-1/2026/12/video-01.mp4")).isEqualTo("inst-1/2026/12/video-01.mp4");
    }

    @Test
    void diskStorageSupportsPutGetRangeExistsAndDelete() {
        DiskMediaStorage storage = new DiskMediaStorage(tempDir.toString());
        byte[] content = "0123456789abcdef".getBytes(StandardCharsets.UTF_8);
        String key = "inst1/2026/12/clip.mp4";

        assertThat(storage.exists(key)).isFalse();
        assertThat(storage.storedBytes()).isZero();
        storage.put(key, content, "video/mp4");
        assertThat(storage.storedBytes()).isEqualTo(16L);
        assertThat(storage.exists(key)).isTrue();

        Optional<MediaStorage.StoredObject> obj = storage.get(key);
        assertThat(obj).isPresent();
        assertThat(obj.get().data()).isEqualTo(content);
        assertThat(obj.get().contentType()).isEqualTo("video/mp4");
        assertThat(obj.get().contentLength()).isEqualTo(16L);

        Optional<MediaStorage.StoredRange> range = storage.getRange(key, 4, 9);
        assertThat(range).isPresent();
        assertThat(new String(range.get().data(), StandardCharsets.UTF_8)).isEqualTo("456789");
        assertThat(range.get().start()).isEqualTo(4L);
        assertThat(range.get().end()).isEqualTo(9L);
        assertThat(range.get().totalLength()).isEqualTo(16L);

        storage.delete(key);
        assertThat(storage.exists(key)).isFalse();
        assertThat(storage.get(key)).isEmpty();
    }

    @Test
    void s3StorageCreatesBucketAndSupportsPutGetRangeHeadDelete() throws Exception {
        AtomicBoolean bucketCreated = new AtomicBoolean(false);
        Map<String, byte[]> store = new ConcurrentHashMap<>();
        Map<String, String> types = new ConcurrentHashMap<>();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();
            String auth = ex.getRequestHeaders().getFirst("Authorization");
            if (auth == null || !auth.startsWith("AWS4-HMAC-SHA256 ")) {
                ex.sendResponseHeaders(403, -1);
                ex.close();
                return;
            }
            if ("/blocktics-media".equals(path)) {
                if ("HEAD".equals(method)) {
                    ex.sendResponseHeaders(bucketCreated.get() ? 200 : 404, -1);
                } else if ("PUT".equals(method)) {
                    bucketCreated.set(true);
                    ex.sendResponseHeaders(200, -1);
                }
                ex.close();
                return;
            }
            String key = path.substring("/blocktics-media/".length());
            switch (method) {
                case "PUT" -> {
                    byte[] body = ex.getRequestBody().readAllBytes();
                    store.put(key, body);
                    types.put(key, ex.getRequestHeaders().getFirst("Content-Type"));
                    ex.sendResponseHeaders(200, -1);
                }
                case "HEAD" -> ex.sendResponseHeaders(store.containsKey(key) ? 200 : 404, -1);
                case "GET" -> {
                    byte[] data = store.get(key);
                    if (data == null) {
                        ex.sendResponseHeaders(404, -1);
                    } else {
                        ex.getResponseHeaders().set("Content-Type", types.getOrDefault(key, "application/octet-stream"));
                        ex.getResponseHeaders().set("ETag", "\"etag-1\"");
                        String range = ex.getRequestHeaders().getFirst("Range");
                        if (range != null && range.startsWith("bytes=")) {
                            String[] parts = range.substring(6).split("-");
                            int s = Integer.parseInt(parts[0]);
                            int e = parts.length > 1 && !parts[1].isEmpty() ? Math.min(Integer.parseInt(parts[1]), data.length - 1) : data.length - 1;
                            byte[] slice = Arrays.copyOfRange(data, s, e + 1);
                            ex.getResponseHeaders().set("Content-Range", "bytes " + s + "-" + e + "/" + data.length);
                            ex.sendResponseHeaders(206, slice.length);
                            ex.getResponseBody().write(slice);
                        } else {
                            ex.sendResponseHeaders(200, data.length);
                            ex.getResponseBody().write(data);
                        }
                    }
                }
                case "DELETE" -> {
                    store.remove(key);
                    types.remove(key);
                    ex.sendResponseHeaders(204, -1);
                }
                default -> ex.sendResponseHeaders(405, -1);
            }
            ex.close();
        });
        server.start();

        try {
            String endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
            S3MediaStorage storage = new S3MediaStorage(endpoint, "blocktics-media", "us-east-1", "test-key", "test-secret");
            byte[] videoBytes = "ABCDEFGHIJKLMNOPQRST".getBytes(StandardCharsets.UTF_8);
            String key = "inst1/2026/12/demo.mp4";

            assertThat(storage.kind()).isEqualTo("s3");
            assertThat(storage.exists(key)).isFalse();

            storage.put(key, videoBytes, "video/mp4");
            assertThat(bucketCreated.get()).isTrue();
            assertThat(storage.exists(key)).isTrue();

            Optional<MediaStorage.StoredObject> obj = storage.get(key);
            assertThat(obj).isPresent();
            assertThat(obj.get().data()).isEqualTo(videoBytes);
            assertThat(obj.get().contentType()).isEqualTo("video/mp4");
            assertThat(obj.get().etag()).isEqualTo("\"etag-1\"");

            Optional<MediaStorage.StoredRange> range = storage.getRange(key, 5, 10);
            assertThat(range).isPresent();
            assertThat(new String(range.get().data(), StandardCharsets.UTF_8)).isEqualTo("FGHIJK");
            assertThat(range.get().start()).isEqualTo(5L);
            assertThat(range.get().end()).isEqualTo(10L);
            assertThat(range.get().totalLength()).isEqualTo(20L);

            storage.delete(key);
            assertThat(storage.exists(key)).isFalse();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void s3StorageAddsUpEveryPageOfTheList() throws Exception {
        List<String> queries = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            queries.add(ex.getRequestURI().getRawQuery());
            boolean first = queries.size() == 1;
            byte[] xml = ("<ListBucketResult><IsTruncated>" + first + "</IsTruncated><Contents><Key>"
                    + (first ? "a/1.png" : "b/2.png") + "</Key><Size>" + (first ? 100 : 20) + "</Size></Contents>"
                    + "</ListBucketResult>").getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, xml.length);
            ex.getResponseBody().write(xml);
            ex.close();
        });
        server.start();
        try {
            assertThat(new S3MediaStorage("http://127.0.0.1:" + server.getAddress().getPort(), "blocktics-media", "", "k", "s")
                    .storedBytes()).isEqualTo(120L);
            assertThat(queries).hasSize(2);
            assertThat(queries.getLast()).endsWith("start-after=a%2F1.png");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void configSelectsS3WhenEndpointPresentAndFallsBackToDiskInAutoMode() throws Exception {
        MediaStorageConfig cfg = new MediaStorageConfig();

        MediaStorage autoDisk = cfg.platformMediaStorage("auto", "", "blocktics-media", "us-east-1", "", "", "", tempDir.toString());
        assertThat(autoDisk.kind()).isEqualTo("disk");

        Path secretFile = tempDir.resolve("s3-secret");
        Files.writeString(secretFile, "super-secret-value\n");
        MediaStorage autoS3 = cfg.platformMediaStorage("auto", "http://seaweedfs:8333", "blocktics-media", "us-east-1", "blocktics-media", "", secretFile.toString(), tempDir.toString());
        assertThat(autoS3.kind()).isEqualTo("s3");

        assertThatThrownBy(() -> cfg.platformMediaStorage("s3", "", "blocktics-media", "us-east-1", "", "", "", tempDir.toString()))
                .isInstanceOf(IllegalStateException.class);
    }
}
