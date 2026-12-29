package io.blocktics.apps.cms.service;

import io.blocktics.apps.cms.domain.CmsMedia;
import io.blocktics.apps.cms.repository.CmsMediaRepository;
import io.blocktics.platform.storage.MediaStorage;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Biblioteca de Documentos y Multimedia (ADR-0035 / ADR-0056 / ADR-0059).
 *
 * <p>Almacena imágenes, documentos y videos en {@link MediaStorage} (preferiblemente SeaweedFS vía S3,
 * con disco local como respaldo) bajo claves {@code {instancia}/{año}/{mes}/{uuid}.{ext}} y los publica
 * en {@code /cms/media/...}. El tipo se valida por los bytes del archivo, no por el encabezado del navegador.</p>
 */
@Service
@Transactional
public class CmsMediaService {

    private static final Logger log = LoggerFactory.getLogger(CmsMediaService.class);

    public static final String URL_PREFIX = "/cms/media/";
    public static final long MAX_BYTES = 10L * 1024 * 1024;
    public static final long MAX_DOCUMENT_BYTES = 25L * 1024 * 1024;
    public static final long MAX_VIDEO_BYTES = 100L * 1024 * 1024;

    /** Tipos de imagen admitidos. SVG queda fuera a propósito: puede llevar scripts y se serviría desde el mismo dominio. */
    public enum ImageKind {
        JPEG("image/jpeg", "jpg"), PNG("image/png", "png"), GIF("image/gif", "gif"), WEBP("image/webp", "webp");
        public final String mime;
        public final String ext;
        ImageKind(String mime, String ext) { this.mime = mime; this.ext = ext; }
    }

    /** Tipos de archivo admitidos en Documentos y Multimedia (imágenes, documentos y videos seguros). */
    public enum FileKind {
        JPEG("image/jpeg", "jpg", CmsMedia.MediaType.IMAGE),
        PNG("image/png", "png", CmsMedia.MediaType.IMAGE),
        GIF("image/gif", "gif", CmsMedia.MediaType.IMAGE),
        WEBP("image/webp", "webp", CmsMedia.MediaType.IMAGE),
        PDF("application/pdf", "pdf", CmsMedia.MediaType.DOCUMENT),
        DOCX("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx", CmsMedia.MediaType.DOCUMENT),
        XLSX("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx", CmsMedia.MediaType.DOCUMENT),
        PPTX("application/vnd.openxmlformats-officedocument.presentationml.presentation", "pptx", CmsMedia.MediaType.DOCUMENT),
        ZIP("application/zip", "zip", CmsMedia.MediaType.DOCUMENT),
        CSV("text/csv", "csv", CmsMedia.MediaType.DOCUMENT),
        TXT("text/plain", "txt", CmsMedia.MediaType.DOCUMENT),
        MP4("video/mp4", "mp4", CmsMedia.MediaType.VIDEO),
        WEBM("video/webm", "webm", CmsMedia.MediaType.VIDEO),
        MOV("video/quicktime", "mov", CmsMedia.MediaType.VIDEO),
        OGV("video/ogg", "ogv", CmsMedia.MediaType.VIDEO);

        public final String mime;
        public final String ext;
        public final CmsMedia.MediaType mediaType;

        FileKind(String mime, String ext, CmsMedia.MediaType mediaType) {
            this.mime = mime;
            this.ext = ext;
            this.mediaType = mediaType;
        }

        public boolean isImage() {
            return mediaType == CmsMedia.MediaType.IMAGE;
        }

        public boolean isVideo() {
            return mediaType == CmsMedia.MediaType.VIDEO;
        }
    }

    private final CmsMediaRepository repository;
    private final MediaStorage storage;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    public CmsMediaService(CmsMediaRepository repository, MediaStorage storage) {
        this.repository = repository;
        this.storage = storage;
    }

    /** Constructor de conveniencia para pruebas unitarias sobre una carpeta temporal. */
    public CmsMediaService(CmsMediaRepository repository, String mediaDir) {
        this(repository, localDirectoryStorage(Path.of(mediaDir).toAbsolutePath().normalize()));
    }

    public String storageKind() {
        return storage.kind();
    }

    public MediaStorage storage() {
        return storage;
    }

    @Transactional(readOnly = true)
    public List<CmsMedia> list(UUID instanceId, UUID siteId) {
        return list(instanceId, siteId, null);
    }

    @Transactional(readOnly = true)
    public List<CmsMedia> list(UUID instanceId, UUID siteId, CmsMedia.MediaType mediaType) {
        if (mediaType == null) {
            return siteId != null
                ? repository.findForSite(instanceId, siteId)
                : repository.findByInstanceIdOrderByCreatedAtDesc(instanceId);
        }
        return siteId != null
            ? repository.findForSiteAndType(instanceId, siteId, mediaType)
            : repository.findByInstanceIdAndMediaTypeOrderByCreatedAtDesc(instanceId, mediaType);
    }

    /** Lista todos los archivos de la instancia (Panel de Control), opcionalmente filtrados por sitio/compartidos y tipo. */
    @Transactional(readOnly = true)
    public List<CmsMedia> listForControlPanel(UUID instanceId, UUID onlySiteId, boolean sharedOnly, CmsMedia.MediaType mediaType) {
        List<CmsMedia> base;
        if (sharedOnly) {
            base = repository.findByInstanceIdAndSiteIdIsNullOrderByCreatedAtDesc(instanceId);
        } else if (onlySiteId != null) {
            base = repository.findByInstanceIdAndSiteIdOrderByCreatedAtDesc(instanceId, onlySiteId);
        } else {
            base = repository.findByInstanceIdOrderByCreatedAtDesc(instanceId);
        }
        if (mediaType == null) {
            return base;
        }
        return base.stream().filter(m -> m.getMediaType() == mediaType).toList();
    }

    /** Detecta el tipo de imagen por su firma; null si no es una imagen admitida. */
    public static ImageKind detect(byte[] bytes) {
        if (bytes == null || bytes.length < 12) return null;
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) return ImageKind.JPEG;
        if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') return ImageKind.PNG;
        if (bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == '8') return ImageKind.GIF;
        if (bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') return ImageKind.WEBP;
        return null;
    }

    /** Detecta el tipo de archivo (imagen, video o documento admitido) por su firma binaria / estructura. */
    public static FileKind detectFile(String originalName, byte[] bytes) {
        if (bytes == null || bytes.length == 0) return null;

        ImageKind img = detect(bytes);
        if (img != null) {
            return switch (img) {
                case JPEG -> FileKind.JPEG;
                case PNG -> FileKind.PNG;
                case GIF -> FileKind.GIF;
                case WEBP -> FileKind.WEBP;
            };
        }

        String ext = extensionOf(originalName);

        // Video ISO Base Media File Format: MP4 / QuickTime MOV (box "ftyp" en offset 4..7)
        if (bytes.length >= 12 && bytes[4] == 'f' && bytes[5] == 't' && bytes[6] == 'y' && bytes[7] == 'p') {
            boolean isQt = (bytes[8] == 'q' && bytes[9] == 't') || "mov".equals(ext);
            return isQt ? FileKind.MOV : FileKind.MP4;
        }

        // Video WebM: cabecera EBML (0x1A 0x45 0xDF 0xA3) con marca "webm" o extensión .webm
        if (bytes.length >= 4
                && (bytes[0] & 0xFF) == 0x1A && (bytes[1] & 0xFF) == 0x45
                && (bytes[2] & 0xFF) == 0xDF && (bytes[3] & 0xFF) == 0xA3) {
            if ("webm".equals(ext) || containsAscii(bytes, Math.min(bytes.length, 64), "webm")) {
                return FileKind.WEBM;
            }
            return null;
        }

        // Video Ogg (OggS) con extensión .ogv
        if (bytes.length >= 4
                && bytes[0] == 'O' && bytes[1] == 'g' && bytes[2] == 'g' && bytes[3] == 'S'
                && "ogv".equals(ext)) {
            return FileKind.OGV;
        }

        // PDF: %PDF-
        if (bytes.length >= 5
                && bytes[0] == '%' && bytes[1] == 'P' && bytes[2] == 'D' && bytes[3] == 'F' && bytes[4] == '-') {
            return FileKind.PDF;
        }

        // ZIP / OOXML (DOCX, XLSX, PPTX)
        if (bytes.length >= 4 && bytes[0] == 'P' && bytes[1] == 'K'
                && ((bytes[2] == 3 && bytes[3] == 4) || (bytes[2] == 5 && bytes[3] == 6))) {
            FileKind ooxml = detectOoxml(bytes);
            if (ooxml != null) return ooxml;
            if ("zip".equals(ext)) return FileKind.ZIP;
            return null;
        }

        // Texto plano seguro: solo .txt o .csv, UTF-8 válido sin NUL ni marcas HTML/SVG/script
        if (("txt".equals(ext) || "csv".equals(ext)) && isSafePlainText(bytes)) {
            return "csv".equals(ext) ? FileKind.CSV : FileKind.TXT;
        }

        return null;
    }

    private static boolean containsAscii(byte[] bytes, int limit, String needle) {
        String head = new String(bytes, 0, limit, StandardCharsets.ISO_8859_1).toLowerCase(Locale.ROOT);
        return head.contains(needle);
    }

    private static FileKind detectOoxml(byte[] bytes) {
        boolean hasContentTypes = false;
        boolean hasWord = false;
        boolean hasXl = false;
        boolean hasPpt = false;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            int count = 0;
            while ((entry = zis.getNextEntry()) != null && count++ < 500) {
                String name = entry.getName();
                if ("[Content_Types].xml".equals(name)) hasContentTypes = true;
                else if (name.startsWith("word/")) hasWord = true;
                else if (name.startsWith("xl/")) hasXl = true;
                else if (name.startsWith("ppt/")) hasPpt = true;
            }
        } catch (IOException e) {
            return null;
        }
        if (!hasContentTypes) return null;
        if (hasWord) return FileKind.DOCX;
        if (hasXl) return FileKind.XLSX;
        if (hasPpt) return FileKind.PPTX;
        return null;
    }

    private static boolean isSafePlainText(byte[] bytes) {
        for (byte b : bytes) {
            if (b == 0) return false;
        }
        try {
            String decoded = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
            String head = decoded.substring(0, Math.min(decoded.length(), 1024)).toLowerCase(Locale.ROOT);
            if (head.contains("<svg") || head.contains("<html") || head.contains("<script") || head.contains("<!doctype")) {
                return false;
            }
            return true;
        } catch (CharacterCodingException e) {
            return false;
        }
    }

    public CmsMedia upload(UUID instanceId, UUID siteId, String originalName, byte[] bytes) throws IOException {
        return upload(instanceId, siteId, originalName, bytes, CmsMedia.Visibility.PUBLIC, null);
    }

    public CmsMedia upload(UUID instanceId,
                           UUID siteId,
                           String originalName,
                           byte[] bytes,
                           CmsMedia.Visibility visibility,
                           String requiredPermission) throws IOException {
        return storeFile(instanceId, siteId, null, originalName, null, bytes, visibility, requiredPermission);
    }

    /**
     * Importa de forma idempotente un archivo declarado en un Site Initializer.
     * Si ya existe un registro con el mismo {@code sourceKey} en ese ámbito (sitio o compartido),
     * lo reutiliza sin duplicar archivos; si {@code refreshExisting} es true y el contenido cambió
     * (o falta en el almacenamiento), lo reemplaza preservando el registro.
     */
    public CmsMedia importFromInitializer(UUID instanceId,
                                          UUID siteId,
                                          String sourceKey,
                                          String originalName,
                                          String altText,
                                          byte[] bytes,
                                          boolean refreshExisting) throws IOException {
        String normalizedKey = normalizeSourceKey(sourceKey != null && !sourceKey.isBlank() ? sourceKey : originalName);
        String checksum = sha256(bytes);

        Optional<CmsMedia> existingOpt = siteId != null
                ? repository.findByInstanceIdAndSiteIdAndSourceKey(instanceId, siteId, normalizedKey)
                : repository.findByInstanceIdAndSiteIdIsNullAndSourceKey(instanceId, normalizedKey);

        if (existingOpt.isPresent()) {
            CmsMedia existing = existingOpt.get();
            boolean filePresent = existing.getStoragePath() != null && storage.exists(existing.getStoragePath());
            boolean sameContent = checksum.equals(existing.getChecksumSha256());
            if (filePresent && (!refreshExisting || sameContent)) {
                if (refreshExisting && altText != null && !altText.isBlank() && !altText.trim().equals(existing.getAltText())) {
                    existing.setAltText(truncateAlt(altText));
                    return repository.save(existing);
                }
                return existing;
            }

            FileKind kind = validateBytes(originalName, bytes);
            Dimensions dims = readDimensions(kind, bytes);
            String newRelative = writeToStorage(instanceId, kind, bytes);
            String oldStoragePath = existing.getStoragePath();

            existing.setFileName(cleanName(originalName, kind));
            existing.setStoragePath(newRelative);
            existing.setUrl(URL_PREFIX + newRelative);
            existing.setMimeType(kind.mime);
            existing.setMediaType(kind.mediaType);
            existing.setSizeBytes((long) bytes.length);
            existing.setWidth(dims.width());
            existing.setHeight(dims.height());
            existing.setChecksumSha256(checksum);
            if (altText != null && !altText.isBlank()) {
                existing.setAltText(truncateAlt(altText));
            }
            CmsMedia updated = repository.save(existing);

            if (oldStoragePath != null && !oldStoragePath.equals(newRelative)) {
                storage.delete(oldStoragePath);
            }
            log.info("Archivo actualizado desde initializer [{}]: {} -> {}", storage.kind(), updated.getFileName(), updated.getUrl());
            return updated;
        }

        return storeFile(instanceId, siteId, normalizedKey, originalName, altText, bytes, CmsMedia.Visibility.PUBLIC, null);
    }

    private CmsMedia storeFile(UUID instanceId,
                               UUID siteId,
                               String sourceKey,
                               String originalName,
                               String altText,
                               byte[] bytes,
                               CmsMedia.Visibility visibility,
                               String requiredPermission) throws IOException {
        FileKind kind = validateBytes(originalName, bytes);
        Dimensions dims = readDimensions(kind, bytes);
        String relative = writeToStorage(instanceId, kind, bytes);

        CmsMedia media = new CmsMedia();
        media.setInstanceId(instanceId);
        media.setSiteId(siteId);
        media.setMediaType(kind.mediaType);
        media.setSourceKey(sourceKey);
        media.setChecksumSha256(sha256(bytes));
        media.setFileName(cleanName(originalName, kind));
        media.setStoragePath(relative);
        media.setUrl(URL_PREFIX + relative);
        media.setMimeType(kind.mime);
        media.setSizeBytes((long) bytes.length);
        media.setWidth(dims.width());
        media.setHeight(dims.height());
        media.setAltText(altText != null && !altText.isBlank() ? truncateAlt(altText) : defaultAlt(originalName));
        media.setVisibility(visibility != null ? visibility : CmsMedia.Visibility.PUBLIC);
        media.setRequiredPermission(cleanPermission(requiredPermission));
        CmsMedia saved = repository.save(media);
        log.info("Archivo subido [{} / {} / {}]: {} ({} bytes) -> {}",
                kind.mediaType, saved.getVisibility(), storage.kind(), saved.getFileName(), bytes.length, saved.getUrl());
        return saved;
    }

    private FileKind validateBytes(String originalName, byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("El archivo está vacío");
        }
        FileKind kind = detectFile(originalName, bytes);
        if (kind == null) {
            throw new IllegalArgumentException(
                    "Formato no admitido. Se permiten imágenes (JPG, PNG, GIF, WebP), videos (MP4, WebM, MOV, OGV) y documentos (PDF, DOCX, XLSX, PPTX, TXT, CSV, ZIP)");
        }
        long limit = switch (kind.mediaType) {
            case IMAGE -> MAX_BYTES;
            case DOCUMENT -> MAX_DOCUMENT_BYTES;
            case VIDEO -> MAX_VIDEO_BYTES;
        };
        if (bytes.length > limit) {
            throw new IllegalArgumentException(switch (kind.mediaType) {
                case IMAGE -> "La imagen supera 10 MB";
                case DOCUMENT -> "El documento supera 25 MB";
                case VIDEO -> "El video supera 100 MB";
            });
        }
        return kind;
    }

    private record Dimensions(Integer width, Integer height) {}

    private Dimensions readDimensions(FileKind kind, byte[] bytes) throws IOException {
        if (!kind.isImage() || kind == FileKind.WEBP) {
            return new Dimensions(null, null);
        }
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
        if (img == null) {
            throw new IllegalArgumentException("La imagen está dañada o no se puede leer");
        }
        return new Dimensions(img.getWidth(), img.getHeight());
    }

    private String writeToStorage(UUID instanceId, FileKind kind, byte[] bytes) {
        LocalDate today = LocalDate.now();
        String relative = instanceId.toString().toLowerCase(Locale.ROOT)
                + "/" + today.getYear()
                + "/" + String.format("%02d", today.getMonthValue())
                + "/" + UUID.randomUUID().toString().toLowerCase(Locale.ROOT) + "." + kind.ext;
        storage.put(relative, bytes, kind.mime);
        return relative;
    }

    public CmsMedia updateAlt(UUID instanceId, UUID id, String alt) {
        CmsMedia media = repository.findByIdAndInstanceId(id, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Medio no encontrado"));
        media.setAltText(truncateAlt(alt));
        return repository.save(media);
    }

    public CmsMedia updateVisibility(UUID instanceId, UUID id, CmsMedia.Visibility visibility, String requiredPermission) {
        CmsMedia media = repository.findByIdAndInstanceId(id, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Medio no encontrado"));
        CmsMedia.Visibility resolved = visibility != null ? visibility : CmsMedia.Visibility.PUBLIC;
        media.setVisibility(resolved);
        media.setRequiredPermission(resolved == CmsMedia.Visibility.RESTRICTED ? cleanPermission(requiredPermission) : null);
        return repository.save(media);
    }

    private static String cleanPermission(String perm) {
        if (perm == null || perm.isBlank()) return null;
        String trimmed = perm.trim();
        return trimmed.length() > 120 ? trimmed.substring(0, 120) : trimmed;
    }

    /** Cuántos contenidos, páginas o sitios mencionan la URL del medio (para avisar antes de borrar). */
    @Transactional(readOnly = true)
    public long usageCount(UUID instanceId, String url) {
        if (entityManager == null || url == null) return 0;
        String like = "%" + url.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        Number n = (Number) entityManager.createNativeQuery("""
                SELECT
                  (SELECT COUNT(*) FROM contents c WHERE c.instance_id = :i AND (
                       c.body LIKE :u OR COALESCE(c.featured_image_url, '') LIKE :u OR COALESCE(c.data::text, '') LIKE :u))
                + (SELECT COUNT(*) FROM pages p WHERE p.instance_id = :i AND COALESCE(p.layout_data, '') LIKE :u)
                + (SELECT COUNT(*) FROM sites s WHERE s.instance_id = :i AND COALESCE(s.config::text, '') LIKE :u)
                """)
            .setParameter("i", instanceId)
            .setParameter("u", like)
            .getSingleResult();
        return n == null ? 0 : n.longValue();
    }

    public void delete(UUID instanceId, UUID id) throws IOException {
        CmsMedia media = repository.findByIdAndInstanceId(id, instanceId)
            .orElseThrow(() -> new IllegalArgumentException("Medio no encontrado"));
        String storagePath = media.getStoragePath();
        repository.delete(media);
        if (storagePath != null && !storagePath.isBlank()) {
            storage.delete(storagePath);
        }
    }

    public static String normalizeSourceKey(String raw) {
        if (raw == null) return "";
        String cleaned = raw.trim().replace('\\', '/');
        while (cleaned.startsWith("/")) cleaned = cleaned.substring(1);
        return cleaned.toLowerCase(Locale.ROOT);
    }

    public static String sha256(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(bytes != null ? bytes : new byte[0]));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }

    private static String extensionOf(String fileName) {
        if (fileName == null) return "";
        String base = Path.of(fileName.replace('\\', '/')).getFileName().toString();
        int dot = base.lastIndexOf('.');
        if (dot < 0 || dot == base.length() - 1) return "";
        return base.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static String cleanName(String original, FileKind kind) {
        String name = original == null ? "" : Path.of(original.replace('\\', '/')).getFileName().toString();
        name = name.replaceAll("[\\p{Cntrl}<>\"'`]", "").trim();
        if (name.isEmpty()) {
            String base = switch (kind.mediaType) {
                case IMAGE -> "imagen.";
                case VIDEO -> "video.";
                case DOCUMENT -> "documento.";
            };
            name = base + kind.ext;
        }
        return name.length() > 200 ? name.substring(name.length() - 200) : name;
    }

    private static String truncateAlt(String alt) {
        String value = alt == null ? "" : alt.trim();
        return value.length() > 300 ? value.substring(0, 300) : value;
    }

    private static String defaultAlt(String original) {
        if (original == null) return "";
        String base = Path.of(original.replace('\\', '/')).getFileName().toString();
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        return base.replaceAll("[-_]+", " ").replaceAll("[\\p{Cntrl}<>\"'`]", "").trim().toLowerCase(Locale.ROOT);
    }

    /** Respaldo minimalista en disco usado únicamente por el constructor de pruebas con carpeta local. */
    private static MediaStorage localDirectoryStorage(Path root) {
        return new MediaStorage() {
            private Path resolve(String key) {
                Path p = root.resolve(MediaStorage.checkKey(key)).normalize();
                if (!p.startsWith(root)) throw new IllegalArgumentException("Clave de archivo no válida.");
                return p;
            }
            @Override public String kind() { return "disk"; }
            @Override public void put(String key, byte[] data, String contentType) {
                try {
                    Path p = resolve(key);
                    Files.createDirectories(p.getParent());
                    Files.write(p, data, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }
            @Override public Optional<StoredObject> get(String key) {
                Path p = resolve(key);
                if (!Files.isRegularFile(p)) return Optional.empty();
                try {
                    byte[] data = Files.readAllBytes(p);
                    return Optional.of(new StoredObject(data, "application/octet-stream", "\"" + data.length + "\"", data.length));
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }
            @Override public Optional<StoredRange> getRange(String key, long start, long end) {
                Path p = resolve(key);
                if (!Files.isRegularFile(p)) return Optional.empty();
                try {
                    long total = Files.size(p);
                    if (start >= total) return Optional.empty();
                    long clampedEnd = (end >= start && end < total) ? end : (total - 1);
                    byte[] buf = new byte[Math.toIntExact(clampedEnd - start + 1)];
                    try (RandomAccessFile raf = new RandomAccessFile(p.toFile(), "r")) {
                        raf.seek(start);
                        raf.readFully(buf);
                    }
                    return Optional.of(new StoredRange(buf, "application/octet-stream", "\"" + total + "\"", start, clampedEnd, total));
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }
            @Override public boolean exists(String key) { return Files.isRegularFile(resolve(key)); }
            @Override public void delete(String key) {
                try { Files.deleteIfExists(resolve(key)); } catch (IOException e) { throw new IllegalStateException(e); }
            }
        };
    }
}
