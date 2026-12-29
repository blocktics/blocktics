package io.blocktics.apps.cms.service;

import io.blocktics.apps.cms.domain.CmsMedia;
import io.blocktics.apps.cms.repository.CmsMediaRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Biblioteca de medios (ADR-0056, fase 3). */
class CmsMediaServiceTest {

    @TempDir
    Path dir;

    private static byte[] png(int w, int h) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }

    @Test
    void detectsImagesByTheirBytesNotTheirName() throws Exception {
        assertThat(CmsMediaService.detect(png(2, 2))).isEqualTo(CmsMediaService.ImageKind.PNG);
        assertThat(CmsMediaService.detect("<svg onload=alert(1)></svg>".getBytes(StandardCharsets.UTF_8))).isNull();
        assertThat(CmsMediaService.detect("<html><script></script></html>".getBytes(StandardCharsets.UTF_8))).isNull();
    }

    @Test
    void storesUploadUnderInstanceFolderAndPublishesUrl() throws Exception {
        CmsMediaRepository repo = mock(CmsMediaRepository.class);
        when(repo.save(any(CmsMedia.class))).thenAnswer(inv -> inv.getArgument(0));
        CmsMediaService service = new CmsMediaService(repo, dir.toString());
        UUID instance = UUID.randomUUID();

        CmsMedia m = service.upload(instance, null, "../../Logo_Principal.png", png(40, 20));

        assertThat(m.getUrl()).startsWith("/cms/media/" + instance + "/").endsWith(".png");
        assertThat(m.getFileName()).isEqualTo("Logo_Principal.png");
        assertThat(m.getAltText()).isEqualTo("logo principal");
        assertThat(m.getWidth()).isEqualTo(40);
        assertThat(m.getHeight()).isEqualTo(20);
        assertThat(Files.exists(dir.toAbsolutePath().resolve(m.getStoragePath()))).isTrue();
    }

    @Test
    void rejectsFilesThatAreNotImages() {
        CmsMediaService service = new CmsMediaService(mock(CmsMediaRepository.class), dir.toString());
        assertThatThrownBy(() -> service.upload(UUID.randomUUID(), null, "x.png",
                "<svg xmlns='http://www.w3.org/2000/svg'/>".getBytes(StandardCharsets.UTF_8)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.upload(UUID.randomUUID(), null, "x.txt",
                "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8)))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void uploadsDocumentsPdfAndCsvAsDocumentMediaType() throws Exception {
        CmsMediaRepository repo = mock(CmsMediaRepository.class);
        when(repo.save(any(CmsMedia.class))).thenAnswer(inv -> inv.getArgument(0));
        CmsMediaService service = new CmsMediaService(repo, dir.toString());
        UUID instance = UUID.randomUUID();
        UUID site = UUID.randomUUID();

        byte[] pdfBytes = "%PDF-1.7\n1 0 obj\n<<>>\nendobj\n".getBytes(StandardCharsets.UTF_8);
        CmsMedia pdf = service.upload(instance, site, "Brochure.pdf", pdfBytes);
        assertThat(pdf.getMediaType()).isEqualTo(CmsMedia.MediaType.DOCUMENT);
        assertThat(pdf.getMimeType()).isEqualTo("application/pdf");
        assertThat(pdf.getUrl()).endsWith(".pdf");
        assertThat(pdf.getWidth()).isNull();

        byte[] csvBytes = "nombre,precio\nPlan Pro,100\n".getBytes(StandardCharsets.UTF_8);
        CmsMedia csv = service.upload(instance, site, "tarifas.csv", csvBytes);
        assertThat(csv.getMediaType()).isEqualTo(CmsMedia.MediaType.DOCUMENT);
        assertThat(csv.getMimeType()).isEqualTo("text/csv");
        assertThat(csv.getUrl()).endsWith(".csv");
    }

    @Test
    void importsFromInitializerIdempotentlyWithoutDuplicating() throws Exception {
        CmsMediaRepository repo = mock(CmsMediaRepository.class);
        when(repo.save(any(CmsMedia.class))).thenAnswer(inv -> inv.getArgument(0));
        CmsMediaService service = new CmsMediaService(repo, dir.toString());
        UUID instance = UUID.randomUUID();
        UUID site = UUID.randomUUID();
        byte[] bytes = png(32, 16);

        when(repo.findByInstanceIdAndSiteIdAndSourceKey(instance, site, "hero.png")).thenReturn(java.util.Optional.empty());
        CmsMedia first = service.importFromInitializer(instance, site, "hero.png", "hero.png", "Hero alt", bytes, false);
        assertThat(first.getSourceKey()).isEqualTo("hero.png");
        assertThat(first.getAltText()).isEqualTo("Hero alt");
        assertThat(first.getChecksumSha256()).isNotBlank();

        when(repo.findByInstanceIdAndSiteIdAndSourceKey(instance, site, "hero.png")).thenReturn(java.util.Optional.of(first));
        CmsMedia second = service.importFromInitializer(instance, site, "hero.png", "hero.png", "Hero alt", bytes, false);
        assertThat(second.getUrl()).isEqualTo(first.getUrl());
        verify(repo, times(1)).save(any(CmsMedia.class));
    }

    @Test
    void uploadsVideosMp4AndWebmAsVideoMediaType() throws Exception {
        CmsMediaRepository repo = mock(CmsMediaRepository.class);
        when(repo.save(any(CmsMedia.class))).thenAnswer(inv -> inv.getArgument(0));
        CmsMediaService service = new CmsMediaService(repo, dir.toString());
        UUID instance = UUID.randomUUID();
        UUID site = UUID.randomUUID();

        // Cabecera mínima ISO BMFF (MP4): size=20 + "ftyp" + "isom" + versión + compatible
        byte[] mp4Bytes = new byte[]{
                0x00, 0x00, 0x00, 0x14, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0x00, 0x00, 0x02, 0x00, 'i', 's', 'o', 'm'
        };
        CmsMedia mp4 = service.upload(instance, site, "Promo.mp4", mp4Bytes);
        assertThat(mp4.getMediaType()).isEqualTo(CmsMedia.MediaType.VIDEO);
        assertThat(mp4.getMimeType()).isEqualTo("video/mp4");
        assertThat(mp4.getUrl()).endsWith(".mp4");
        assertThat(mp4.isVideo()).isTrue();
        assertThat(mp4.getWidth()).isNull();

        // Cabecera mínima EBML/WebM
        byte[] webmBytes = new byte[]{
                0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, 0x01, 0x00, 'w', 'e', 'b', 'm', 0x00, 0x00
        };
        CmsMedia webm = service.upload(instance, site, "demo.webm", webmBytes);
        assertThat(webm.getMediaType()).isEqualTo(CmsMedia.MediaType.VIDEO);
        assertThat(webm.getMimeType()).isEqualTo("video/webm");
        assertThat(webm.getUrl()).endsWith(".webm");
    }
}
