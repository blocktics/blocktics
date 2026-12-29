package io.blocktics.initializer.service;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.initializer.config.InitializerProperties;
import io.blocktics.initializer.domain.SetupForm;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HeadlessInitializerRunnerTest {

    @Mock private SetupService setupService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void doesNothingWhenHeadlessDisabled() {
        InitializerProperties props = new InitializerProperties();
        props.setHeadless(false);

        new HeadlessInitializerRunner(props, setupService, objectMapper).run();

        verify(setupService, never()).executeSetup(any(), any(), any(), any());
    }

    @Test
    void loadsManifestAndAppliesPropertyOverrides(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("manifest.json"), """
                {
                  "blueprintId": "clinica-dental",
                  "siteName": "Clinica Dental Ejemplo",
                  "domain": "default.local",
                  "apps": ["cms", "catalog"],
                  "loadDemoData": false,
                  "attributes": { "brandColor": "#0ea5e9" }
                }
                """);

        InitializerProperties props = new InitializerProperties();
        props.setHeadless(true);
        props.setDir(tempDir.toString());
        props.setDomain("clinica.prod.example.com");
        props.setAdminUsername("admin");
        props.setAdminEmail("admin@clinica.example.com");
        props.setAdminPassword("StrongPass!2026");

        when(setupService.isAlreadySetup()).thenReturn(false);

        new HeadlessInitializerRunner(props, setupService, objectMapper).run();

        ArgumentCaptor<SetupForm> formCaptor = ArgumentCaptor.forClass(SetupForm.class);
        verify(setupService).executeSetup(
                formCaptor.capture(),
                eq(tempDir.toAbsolutePath().normalize()),
                eq(Map.of("brandColor", "#0ea5e9")),
                eq(List.of())
        );

        SetupForm form = formCaptor.getValue();
        assertThat(form.getBlueprintId()).isEqualTo("clinica-dental");
        assertThat(form.getSiteName()).isEqualTo("Clinica Dental Ejemplo");
        assertThat(form.getDomain()).isEqualTo("clinica.prod.example.com");
        assertThat(form.resolveAppsToInstall()).containsExactly("cms", "catalog");
    }

    @Test
    void passesManifestSiteOrderToPendingInitializers(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("manifest.json"), """
                { "siteName": "Grupo", "domain": "grupo.local", "sites": ["portal", "kiosco"] }
                """);
        InitializerProperties props = new InitializerProperties();
        props.setHeadless(true);
        props.setDir(tempDir.toString());

        when(setupService.isAlreadySetup()).thenReturn(true);

        new HeadlessInitializerRunner(props, setupService, objectMapper).run();

        InOrder order = inOrder(setupService);
        order.verify(setupService).provisionFirstAdmin(any(SetupForm.class));
        order.verify(setupService).runPendingInitializers(any(SetupForm.class), eq(tempDir.toAbsolutePath().normalize()),
                eq(Map.of()), eq(List.of("portal", "kiosco")));
    }
}
