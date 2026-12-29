package io.blocktics.core.storage;

import io.blocktics.platform.storage.MediaStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Configura el bean global {@link MediaStorage} de BlockTics (ADR-0059).
 *
 * <p>Backend preferido: <strong>SeaweedFS (S3)</strong> vía {@code BLOCKTICS_MEDIA_STORAGE=s3}
 * (o {@code auto} cuando {@code BLOCKTICS_MEDIA_S3_ENDPOINT} está definido). Si no hay S3 configurado
 * en modo {@code auto}, usa disco local ({@code BLOCKTICS_MEDIA_DIR}) como respaldo.</p>
 *
 * <pre>
 * BLOCKTICS_MEDIA_STORAGE=auto | s3 | disk | none   (por defecto auto; Docker usa s3 con SeaweedFS)
 * BLOCKTICS_MEDIA_S3_ENDPOINT=http://seaweedfs:8333
 * BLOCKTICS_MEDIA_S3_BUCKET=blocktics-media
 * BLOCKTICS_MEDIA_S3_REGION=us-east-1
 * BLOCKTICS_MEDIA_S3_ACCESS_KEY=blocktics-media
 * BLOCKTICS_MEDIA_S3_SECRET_KEY_FILE=/app/secrets/media-s3-secret-key
 * BLOCKTICS_MEDIA_DIR=./media
 * </pre>
 */
@Configuration("platformMediaStorageConfig")
public class MediaStorageConfig {

    private static final Logger log = LoggerFactory.getLogger(MediaStorageConfig.class);

    @Bean
    public MediaStorage platformMediaStorage(
            @Value("${blocktics.media.storage:auto}") String storage,
            @Value("${blocktics.media.s3.endpoint:}") String endpoint,
            @Value("${blocktics.media.s3.bucket:blocktics-media}") String bucket,
            @Value("${blocktics.media.s3.region:us-east-1}") String region,
            @Value("${blocktics.media.s3.access-key:}") String accessKey,
            @Value("${blocktics.media.s3.secret-key:}") String secretKey,
            @Value("${blocktics.media.s3.secret-key-file:}") String secretKeyFile,
            @Value("${blocktics.media.dir:./media}") String diskDir) {
        String mode = storage == null ? "auto" : storage.trim().toLowerCase();
        boolean hasEndpoint = endpoint != null && !endpoint.isBlank();

        if ("auto".equals(mode)) {
            mode = hasEndpoint ? "s3" : "disk";
        }

        return switch (mode) {
            case "s3" -> buildS3(endpoint, bucket, region, accessKey, secretKey, secretKeyFile);
            case "disk" -> {
                log.info("Almacenamiento de medios (documentos, imágenes, videos): disco local en {} (recomendado en producción: SeaweedFS S3)", diskDir);
                yield new DiskMediaStorage(diskDir);
            }
            case "none" -> {
                log.warn("Almacenamiento de medios deshabilitado (blocktics.media.storage=none).");
                yield MediaStorage.NONE;
            }
            default -> throw new IllegalStateException(
                    "Valor inválido para blocktics.media.storage: '" + storage + "'. Usa s3, disk, auto o none.");
        };
    }

    private MediaStorage buildS3(String endpoint, String bucket, String region,
                                 String accessKey, String secretKey, String secretKeyFile) {
        String secret = secretKey;
        if ((secret == null || secret.isBlank()) && secretKeyFile != null && !secretKeyFile.isBlank()) {
            try {
                secret = Files.readString(Path.of(secretKeyFile)).trim();
            } catch (IOException e) {
                throw new IllegalStateException(
                        "No se pudo leer BLOCKTICS_MEDIA_S3_SECRET_KEY_FILE (" + secretKeyFile + "): " + e.getMessage(), e);
            }
        }
        if (endpoint == null || endpoint.isBlank() || accessKey == null || accessKey.isBlank()
                || secret == null || secret.isBlank()) {
            throw new IllegalStateException(
                    "blocktics.media.storage=s3 requiere endpoint, access-key y secret-key (o secret-key-file).");
        }
        log.info("Almacenamiento de medios (documentos, imágenes, videos): SeaweedFS/S3 en {} (bucket '{}')", endpoint, bucket);
        return new S3MediaStorage(endpoint, bucket, region, accessKey, secret);
    }
}
