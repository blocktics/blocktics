package io.blocktics.apps.cms.web;

import io.blocktics.apps.cms.domain.CmsMedia;
import io.blocktics.apps.cms.repository.CmsMediaRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.TenantContext;
import io.blocktics.platform.api.UserContext;
import io.blocktics.platform.security.AccessService;
import io.blocktics.platform.storage.MediaStorage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sirve los archivos de Documentos y Multimedia en {@code /cms/media/{instancia}/{año}/{mes}/{archivo}}
 * directamente desde {@link MediaStorage} (SeaweedFS/S3 o disco local), aplicando el control de acceso
 * definido en {@link CmsMedia#getVisibility()} antes de leer del almacenamiento (ADR-0057 / ADR-0059):
 * <ul>
 *   <li>{@code PUBLIC}: acceso sin sesión y caché inmutable de 1 año.</li>
 *   <li>{@code AUTHENTICATED}: exige usuario autenticado de la misma {@code instance_id}; caché {@code private, no-store}.</li>
 *   <li>{@code RESTRICTED}: exige permiso (por defecto {@code cms:media:manage}) en el sitio/instancia vía {@link AccessService}; caché {@code private, no-store}.</li>
 * </ul>
 */
@RestController
public class CmsMediaPublicController {

    private static final Pattern RANGE_PATTERN = Pattern.compile("^bytes=(\\d*)-(\\d*)$");
    private static final long OPEN_RANGE_CHUNK_BYTES = 2L * 1024 * 1024; // 2 MB por bloque cuando Range es "bytes=N-"
    private static final CacheControl PUBLIC_CACHE = CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable();
    private static final CacheControl PRIVATE_CACHE = CacheControl.noStore().cachePrivate();
    private static final String DEFAULT_RESTRICTED_PERMISSION = "cms:media:manage";

    private final MediaStorage storage;
    private final CmsMediaRepository repository;
    private final PlatformAPI platformAPI;
    private final AccessService accessService;

    @Autowired
    public CmsMediaPublicController(MediaStorage storage,
                                    CmsMediaRepository repository,
                                    PlatformAPI platformAPI,
                                    AccessService accessService) {
        this.storage = storage;
        this.repository = repository;
        this.platformAPI = platformAPI;
        this.accessService = accessService;
    }

    /** Constructor simplificado para pruebas sin metadatos en BD (trata los objetos como públicos). */
    public CmsMediaPublicController(MediaStorage storage) {
        this(storage, null, null, null);
    }

    @GetMapping("/cms/media/{instanceId:[a-f0-9-]{36}}/{year:\\d{4}}/{month:\\d{2}}/{file:[a-f0-9-]{36}\\.[a-z0-9]{2,5}}")
    public ResponseEntity<byte[]> get(@PathVariable String instanceId,
                                      @PathVariable String year,
                                      @PathVariable String month,
                                      @PathVariable String file,
                                      @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch,
                                      @RequestHeader(value = HttpHeaders.RANGE, required = false) String rangeHeader) {
        String key = instanceId + "/" + year + "/" + month + "/" + file;
        Optional<CmsMedia> metaOpt = repository != null ? repository.findByStoragePath(key) : Optional.empty();
        CmsMedia.Visibility visibility = metaOpt.map(CmsMedia::getVisibility).orElse(CmsMedia.Visibility.PUBLIC);

        if (visibility != CmsMedia.Visibility.PUBLIC) {
            ResponseEntity<byte[]> denied = checkAccess(metaOpt.get());
            if (denied != null) {
                return denied;
            }
        }

        CacheControl cache = visibility == CmsMedia.Visibility.PUBLIC ? PUBLIC_CACHE : PRIVATE_CACHE;
        MediaType fallbackType = mediaTypeFor(file);

        if (rangeHeader != null && !rangeHeader.isBlank()) {
            Matcher m = RANGE_PATTERN.matcher(rangeHeader.trim());
            if (m.matches() && !m.group(1).isEmpty()) {
                long start = Long.parseLong(m.group(1));
                long end = m.group(2).isEmpty() ? (start + OPEN_RANGE_CHUNK_BYTES - 1) : Long.parseLong(m.group(2));
                if (end < start) {
                    return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE).build();
                }
                return storage.getRange(key, start, end)
                        .map(r -> {
                            ResponseEntity.BodyBuilder b = ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
                                    .cacheControl(cache)
                                    .contentType(parseType(r.contentType(), fallbackType))
                                    .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                                    .header(HttpHeaders.CONTENT_RANGE, "bytes " + r.start() + "-" + r.end() + "/" + r.totalLength())
                                    .header("X-Content-Type-Options", "nosniff")
                                    .contentLength(r.data().length);
                            if (r.etag() != null && visibility == CmsMedia.Visibility.PUBLIC) b.eTag(r.etag());
                            return b.body(r.data());
                        })
                        .orElseGet(() -> ResponseEntity.notFound().build());
            }
        }

        return storage.get(key)
                .map(o -> {
                    if (visibility == CmsMedia.Visibility.PUBLIC && o.etag() != null && o.etag().equals(ifNoneMatch)) {
                        return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                                .cacheControl(cache)
                                .eTag(o.etag())
                                .<byte[]>build();
                    }
                    ResponseEntity.BodyBuilder b = ResponseEntity.ok()
                            .cacheControl(cache)
                            .contentType(parseType(o.contentType(), fallbackType))
                            .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                            .header("X-Content-Type-Options", "nosniff")
                            .contentLength(o.data().length);
                    if (o.etag() != null && visibility == CmsMedia.Visibility.PUBLIC) b.eTag(o.etag());
                    return b.body(o.data());
                })
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    private ResponseEntity<byte[]> checkAccess(CmsMedia media) {
        if (platformAPI == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).cacheControl(PRIVATE_CACHE).build();
        }
        UserContext user;
        TenantContext tenant;
        try {
            user = platformAPI.currentUser();
            tenant = platformAPI.currentTenant();
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).cacheControl(PRIVATE_CACHE).build();
        }
        if (user == null || user.id() == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).cacheControl(PRIVATE_CACHE).build();
        }
        if (tenant == null || tenant.instanceId() == null || !tenant.instanceId().equals(media.getInstanceId())) {
            // Aislamiento multi-tenant: no revela si el archivo existe en otra instancia
            return ResponseEntity.status(HttpStatus.NOT_FOUND).cacheControl(PRIVATE_CACHE).build();
        }
        if (media.getVisibility() == CmsMedia.Visibility.RESTRICTED) {
            String perm = (media.getRequiredPermission() != null && !media.getRequiredPermission().isBlank())
                    ? media.getRequiredPermission()
                    : DEFAULT_RESTRICTED_PERMISSION;
            boolean allowed = accessService != null
                    ? accessService.can(perm, media.getSiteId())
                    : platformAPI.hasPermission(perm);
            if (!allowed) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).cacheControl(PRIVATE_CACHE).build();
            }
        }
        return null;
    }

    private static MediaType parseType(String raw, MediaType fallback) {
        if (raw == null || raw.isBlank() || MediaType.APPLICATION_OCTET_STREAM_VALUE.equals(raw)) {
            return fallback;
        }
        try {
            return MediaType.parseMediaType(raw);
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private static MediaType mediaTypeFor(String file) {
        String lower = file.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return MediaType.IMAGE_JPEG;
        if (lower.endsWith(".png")) return MediaType.IMAGE_PNG;
        if (lower.endsWith(".gif")) return MediaType.IMAGE_GIF;
        if (lower.endsWith(".webp")) return MediaType.parseMediaType("image/webp");
        if (lower.endsWith(".mp4")) return MediaType.parseMediaType("video/mp4");
        if (lower.endsWith(".webm")) return MediaType.parseMediaType("video/webm");
        if (lower.endsWith(".mov")) return MediaType.parseMediaType("video/quicktime");
        if (lower.endsWith(".ogv")) return MediaType.parseMediaType("video/ogg");
        if (lower.endsWith(".pdf")) return MediaType.APPLICATION_PDF;
        if (lower.endsWith(".docx")) return MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        if (lower.endsWith(".xlsx")) return MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        if (lower.endsWith(".pptx")) return MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.presentationml.presentation");
        if (lower.endsWith(".zip")) return MediaType.parseMediaType("application/zip");
        if (lower.endsWith(".csv")) return MediaType.parseMediaType("text/csv; charset=utf-8");
        if (lower.endsWith(".txt")) return MediaType.parseMediaType("text/plain; charset=utf-8");
        return MediaType.APPLICATION_OCTET_STREAM;
    }
}
