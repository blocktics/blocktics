package io.blocktics.apps.cms.web;

import io.blocktics.apps.cms.domain.CmsMedia;
import io.blocktics.apps.cms.repository.CmsMediaRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.TenantContext;
import io.blocktics.platform.api.UserContext;
import io.blocktics.platform.security.AccessService;
import io.blocktics.platform.storage.MediaStorage;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Pruebas del controlador /cms/media/... sobre MediaStorage y control de visibilidad (ADR-0057 / ADR-0059). */
class CmsMediaPublicControllerTest {

    private static MediaStorage inMemoryStorage() {
        Map<String, byte[]> files = new ConcurrentHashMap<>();
        Map<String, String> types = new ConcurrentHashMap<>();
        return new MediaStorage() {
            @Override public String kind() { return "s3"; }
            @Override public void put(String key, byte[] data, String contentType) {
                files.put(key, data);
                types.put(key, contentType);
            }
            @Override public Optional<StoredObject> get(String key) {
                byte[] d = files.get(key);
                if (d == null) return Optional.empty();
                return Optional.of(new StoredObject(d, types.get(key), "\"v1\"", d.length));
            }
            @Override public Optional<StoredRange> getRange(String key, long start, long end) {
                byte[] d = files.get(key);
                if (d == null || start >= d.length) return Optional.empty();
                long clampedEnd = (end >= start && end < d.length) ? end : (d.length - 1);
                byte[] slice = Arrays.copyOfRange(d, (int) start, (int) clampedEnd + 1);
                return Optional.of(new StoredRange(slice, types.get(key), "\"v1\"", start, clampedEnd, d.length));
            }
            @Override public boolean exists(String key) { return files.containsKey(key); }
            @Override public void delete(String key) { files.remove(key); types.remove(key); }
        };
    }

    @Test
    void servesFullObject304AndVideoRange206() {
        MediaStorage storage = inMemoryStorage();
        String inst = UUID.randomUUID().toString();
        String file = UUID.randomUUID() + ".mp4";
        String key = inst + "/2026/12/" + file;
        byte[] payload = "0123456789abcdefghij".getBytes(StandardCharsets.UTF_8);
        storage.put(key, payload, "video/mp4");

        CmsMediaPublicController controller = new CmsMediaPublicController(storage);

        ResponseEntity<byte[]> full = controller.get(inst, "2026", "12", file, null, null);
        assertThat(full.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(full.getBody()).isEqualTo(payload);
        assertThat(full.getHeaders().getFirst(HttpHeaders.ACCEPT_RANGES)).isEqualTo("bytes");
        assertThat(full.getHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(full.getHeaders().getETag()).isEqualTo("\"v1\"");

        ResponseEntity<byte[]> notModified = controller.get(inst, "2026", "12", file, "\"v1\"", null);
        assertThat(notModified.getStatusCode()).isEqualTo(HttpStatus.NOT_MODIFIED);

        ResponseEntity<byte[]> partial = controller.get(inst, "2026", "12", file, null, "bytes=5-9");
        assertThat(partial.getStatusCode()).isEqualTo(HttpStatus.PARTIAL_CONTENT);
        assertThat(new String(partial.getBody(), StandardCharsets.UTF_8)).isEqualTo("56789");
        assertThat(partial.getHeaders().getFirst(HttpHeaders.CONTENT_RANGE)).isEqualTo("bytes 5-9/20");

        ResponseEntity<byte[]> missing = controller.get(inst, "2026", "12", UUID.randomUUID() + ".png", null, null);
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void enforcesAuthenticatedAndRestrictedVisibilityWithPrivateCache() {
        MediaStorage storage = inMemoryStorage();
        UUID inst = UUID.randomUUID();
        UUID otherInst = UUID.randomUUID();
        UUID site = UUID.randomUUID();
        String file = UUID.randomUUID() + ".pdf";
        String key = inst + "/2026/12/" + file;
        byte[] pdf = "%PDF-1.7\nsecret".getBytes(StandardCharsets.UTF_8);
        storage.put(key, pdf, "application/pdf");

        CmsMedia meta = new CmsMedia();
        meta.setInstanceId(inst);
        meta.setSiteId(site);
        meta.setStoragePath(key);
        meta.setVisibility(CmsMedia.Visibility.AUTHENTICATED);

        CmsMediaRepository repo = mock(CmsMediaRepository.class);
        when(repo.findByStoragePath(key)).thenReturn(Optional.of(meta));

        PlatformAPI api = mock(PlatformAPI.class);
        AccessService access = mock(AccessService.class);
        CmsMediaPublicController controller = new CmsMediaPublicController(storage, repo, api, access);

        // 1. Anónimo -> 401
        when(api.currentUser()).thenReturn(null);
        assertThat(controller.get(inst.toString(), "2026", "12", file, null, null).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        // 2. Autenticado en otra instancia -> 404 (aislamiento multi-tenant)
        UserContext user = new UserContext(UUID.randomUUID(), "alice", "alice@test.local", Set.of("USER"), otherInst, null);
        when(api.currentUser()).thenReturn(user);
        when(api.currentTenant()).thenReturn(new TenantContext(otherInst, "other.local", null));
        assertThat(controller.get(inst.toString(), "2026", "12", file, null, null).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        // 3. Autenticado en la misma instancia -> 200 con Cache-Control private, no-store
        when(api.currentTenant()).thenReturn(new TenantContext(inst, "main.local", null));
        ResponseEntity<byte[]> okAuth = controller.get(inst.toString(), "2026", "12", file, null, null);
        assertThat(okAuth.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(okAuth.getHeaders().getCacheControl()).contains("no-store").contains("private");
        assertThat(okAuth.getHeaders().getETag()).isNull();

        // 4. RESTRICTED sin permiso -> 403
        meta.setVisibility(CmsMedia.Visibility.RESTRICTED);
        meta.setRequiredPermission("cms:media:manage");
        when(access.can("cms:media:manage", site)).thenReturn(false);
        assertThat(controller.get(inst.toString(), "2026", "12", file, null, null).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        // 5. RESTRICTED con permiso en el sitio -> 200
        when(access.can("cms:media:manage", site)).thenReturn(true);
        assertThat(controller.get(inst.toString(), "2026", "12", file, null, null).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }
}
