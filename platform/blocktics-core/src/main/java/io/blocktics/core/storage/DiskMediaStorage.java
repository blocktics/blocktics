package io.blocktics.core.storage;

import io.blocktics.monitoring.service.StoredFilesSize;
import io.blocktics.platform.storage.MediaStorage;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Almacenamiento de archivos en una carpeta local (respaldo cuando SeaweedFS/S3 no está configurado).
 *
 * <p>Usa escrituras atómicas vía archivo temporal y lecturas de rango vía {@link RandomAccessFile}
 * para servir videos sin cargar archivos completos en memoria.</p>
 */
public class DiskMediaStorage implements MediaStorage, StoredFilesSize {

    private final Path root;

    public DiskMediaStorage(String dir) {
        this.root = Paths.get(dir).toAbsolutePath().normalize();
    }

    public Path root() {
        return root;
    }

    @Override
    public String kind() {
        return "disk";
    }

    private Path path(String key) {
        Path p = root.resolve(MediaStorage.checkKey(key)).normalize();
        if (!p.startsWith(root)) {
            throw new IllegalArgumentException("Clave de archivo no válida.");
        }
        return p;
    }

    @Override
    public void put(String key, byte[] data, String contentType) {
        Path p = path(key);
        try {
            Files.createDirectories(p.getParent());
            Path tmp = Files.createTempFile(p.getParent(), ".upload-", ".tmp");
            try {
                Files.write(tmp, data);
                Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.deleteIfExists(tmp);
                throw e;
            }
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo guardar el archivo en disco.", e);
        }
    }

    @Override
    public Optional<StoredObject> get(String key) {
        Path p = path(key);
        if (!Files.isRegularFile(p)) return Optional.empty();
        try {
            byte[] bytes = Files.readAllBytes(p);
            String etag = "\"" + Files.getLastModifiedTime(p).toMillis() + "-" + bytes.length + "\"";
            return Optional.of(new StoredObject(bytes, contentTypeFor(key), etag, bytes.length));
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo leer el archivo desde disco.", e);
        }
    }

    @Override
    public Optional<StoredRange> getRange(String key, long start, long end) {
        if (start < 0) {
            throw new IllegalArgumentException("El inicio del rango no puede ser negativo.");
        }
        Path p = path(key);
        if (!Files.isRegularFile(p)) return Optional.empty();
        try {
            long total = Files.size(p);
            if (start >= total) return Optional.empty();
            long clampedEnd = (end >= start && end < total) ? end : (total - 1);
            int length = Math.toIntExact(clampedEnd - start + 1);
            byte[] buf = new byte[length];
            try (RandomAccessFile raf = new RandomAccessFile(p.toFile(), "r")) {
                raf.seek(start);
                raf.readFully(buf);
            }
            String etag = "\"" + Files.getLastModifiedTime(p).toMillis() + "-" + total + "\"";
            return Optional.of(new StoredRange(buf, contentTypeFor(key), etag, start, clampedEnd, total));
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo leer el rango del archivo desde disco.", e);
        }
    }

    @Override
    public boolean exists(String key) {
        return Files.isRegularFile(path(key));
    }

    @Override
    public void delete(String key) {
        try {
            Files.deleteIfExists(path(key));
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo borrar el archivo en disco.", e);
        }
    }

    @Override
    public long storedBytes() {
        if (!Files.isDirectory(root)) return 0;
        try (Stream<Path> files = Files.walk(root)) {
            // Un archivo puede borrarse mientras se recorre la carpeta: File.length() da 0 en ese caso
            return files.filter(Files::isRegularFile).mapToLong(p -> p.toFile().length()).sum();
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo medir la carpeta de archivos.", e);
        }
    }

    static String contentTypeFor(String key) {
        String lower = key.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".mp4")) return "video/mp4";
        if (lower.endsWith(".webm")) return "video/webm";
        if (lower.endsWith(".mov")) return "video/quicktime";
        if (lower.endsWith(".ogv")) return "video/ogg";
        if (lower.endsWith(".pdf")) return "application/pdf";
        if (lower.endsWith(".docx")) return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
        if (lower.endsWith(".xlsx")) return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        if (lower.endsWith(".pptx")) return "application/vnd.openxmlformats-officedocument.presentationml.presentation";
        if (lower.endsWith(".zip")) return "application/zip";
        if (lower.endsWith(".csv")) return "text/csv; charset=utf-8";
        if (lower.endsWith(".txt")) return "text/plain; charset=utf-8";
        return "application/octet-stream";
    }
}
