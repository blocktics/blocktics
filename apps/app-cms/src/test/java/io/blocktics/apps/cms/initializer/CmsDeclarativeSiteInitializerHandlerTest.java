package io.blocktics.apps.cms.initializer;

import tools.jackson.databind.ObjectMapper;
import io.blocktics.apps.cms.domain.CmsDisplayTemplate;
import io.blocktics.apps.cms.domain.CmsMedia;
import io.blocktics.apps.cms.domain.Content;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.PageType;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.dto.PageLayoutDto;
import io.blocktics.apps.cms.dto.PageSeo;
import io.blocktics.apps.cms.repository.CmsDisplayTemplateRepository;
import io.blocktics.apps.cms.repository.CmsMediaRepository;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.repository.PageRepository;
import io.blocktics.apps.cms.repository.PageTypeRepository;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.apps.cms.service.CmsI18nService;
import io.blocktics.apps.cms.service.CmsMediaService;
import io.blocktics.platform.api.ObjectProvisioningAPI;
import io.blocktics.platform.api.WorkflowProvisioningAPI;
import io.blocktics.platform.initializer.InitializerContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CmsDeclarativeSiteInitializerHandlerTest {

    @Mock private SiteRepository siteRepository;
    @Mock private CmsDisplayTemplateRepository displayTemplateRepository;
    @Mock private ContentRepository contentRepository;
    @Mock private PageRepository pageRepository;
    @Mock private PageTypeRepository pageTypeRepository;

    private CmsDeclarativeSiteInitializerHandler handler;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        handler = new CmsDeclarativeSiteInitializerHandler(
                siteRepository, displayTemplateRepository, contentRepository, pageRepository, pageTypeRepository
        );
    }

    @Test
    void doesNotBundleBlockticsSiteInCoreClasspath() {
        InitializerContext ctx = new InitializerContext(
                UUID.randomUUID(), "blocktics.local", "BlockTics",
                "es-CO", "America/Bogota", "blocktics-site", false, null,
                Map.of()
        );

        assertThat(handler.supports(ctx)).isFalse();
    }

    @Test
    void supportsBuiltInDemoSiteBlueprintAndInitializesFullSite() throws Exception {
        UUID instanceId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID siteId = UUID.randomUUID();

        InitializerContext ctx = new InitializerContext(
                instanceId, "demo.local", "Sitio Demo",
                "es-CO", "America/Bogota", "demo-site", false, null,
                Map.of("ownerUserId", ownerId)
        );

        assertThat(handler.supports(ctx)).isTrue();

        when(siteRepository.findByOrganizationIdAndCode(instanceId, "demo")).thenReturn(Optional.empty());
        when(siteRepository.save(any(Site.class))).thenAnswer(inv -> {
            Site s = inv.getArgument(0);
            ReflectionTestUtils.setField(s, "id", siteId);
            return s;
        });
        when(contentRepository.findBySiteIdAndInstanceIdAndSlugAndArchivedFalse(any(), any(), any()))
                .thenReturn(Optional.empty());
        when(contentRepository.save(any(Content.class))).thenAnswer(inv -> {
            Content c = inv.getArgument(0);
            ReflectionTestUtils.setField(c, "id", UUID.randomUUID());
            return c;
        });
        when(pageRepository.findBySiteIdAndInstanceIdAndSlug(any(), any(), any())).thenReturn(Optional.empty());
        when(pageRepository.save(any(Page.class))).thenAnswer(inv -> inv.getArgument(0));

        handler.initialize(ctx);

        ArgumentCaptor<Content> contentCaptor = ArgumentCaptor.forClass(Content.class);
        verify(contentRepository, times(8)).save(contentCaptor.capture());
        assertThat(contentCaptor.getAllValues())
                .extracting(Content::getSlug)
                .containsExactly(
                        "servicio-estrategia", "servicio-diseno-experiencia", "servicio-implementacion",
                        "hero-demo", "beneficios-demo", "destacado-demo", "faq-demo", "cta-contacto-demo"
                );

        ArgumentCaptor<Page> pageCaptor = ArgumentCaptor.forClass(Page.class);
        verify(pageRepository, times(4)).save(pageCaptor.capture());
        List<Page> savedPages = pageCaptor.getAllValues();
        assertThat(savedPages)
                .extracting(Page::getSlug)
                .containsExactly("inicio", "servicios", "nosotros", "contacto");

        Page inicio = savedPages.get(0);
        assertThat(inicio.getAuthorId()).isEqualTo(ownerId);
        PageLayoutDto layout = objectMapper.readValue(inicio.getLayoutData(), PageLayoutDto.class);
        assertThat(layout.getTemplate()).isEqualTo("sections-v2");
        assertThat(layout.hasSections()).isTrue();
        assertThat(layout.getSections()).hasSize(6);

        PageLayoutDto.LayoutSectionDto heroSec = layout.getSections().get(0);
        assertThat(heroSec.isFullWidth()).isTrue();
        assertThat(heroSec.getContentWidth()).isEqualTo("full");
        assertThat(heroSec.getPaddingY()).isEqualTo("none");
        assertThat(heroSec.getCardChrome()).isEqualTo("transparent");
        assertThat(heroSec.getSlots().get(0)).hasSize(1);
        assertThat(heroSec.getSlots().get(0).get(0).getType()).isEqualTo("content");

        List<String> widgetCodes = layout.getSections().stream()
                .flatMap(s -> s.getSlots().stream())
                .flatMap(List::stream)
                .filter(PageLayoutDto.LayoutItemDto::isWidget)
                .map(PageLayoutDto.LayoutItemDto::getWidgetCode)
                .toList();
        assertThat(widgetCodes).containsExactly("content-list");
    }

    @Test
    void loadsCustomAdtFromExternalDirectoryAndLinksToPageWidget(@TempDir Path tempDir) throws Exception {
        UUID instanceId = UUID.randomUUID();
        UUID siteId = UUID.randomUUID();
        UUID adtId = UUID.randomUUID();

        Files.writeString(tempDir.resolve("site.json"), """
                { "code": "custom", "name": "Custom Site", "domain": "custom.local" }
                """);
        Files.writeString(tempDir.resolve("display-templates.json"), """
                [
                  {
                    "widgetCode": "hero-banner",
                    "code": "hero-custom",
                    "name": "Hero Custom",
                    "templateBody": "<section>{{config.title}}</section>",
                    "isDefault": true
                  }
                ]
                """);
        Files.writeString(tempDir.resolve("pages.json"), """
                [
                  {
                    "slug": "inicio",
                    "title": "Inicio",
                    "zones": {
                      "hero": [
                        {
                          "type": "widget",
                          "widgetCode": "hero-banner",
                          "displayTemplateCode": "hero-custom",
                          "config": { "title": "Hola Mundo" }
                        }
                      ]
                    }
                  }
                ]
                """);

        InitializerContext ctx = new InitializerContext(
                instanceId, "custom.local", "Custom Site",
                "es-CO", "America/Bogota", null, false, tempDir, Map.of()
        );

        assertThat(handler.supports(ctx)).isTrue();

        when(siteRepository.findByOrganizationIdAndCode(instanceId, "custom")).thenReturn(Optional.empty());
        when(siteRepository.save(any(Site.class))).thenAnswer(inv -> {
            Site s = inv.getArgument(0);
            ReflectionTestUtils.setField(s, "id", siteId);
            return s;
        });
        when(displayTemplateRepository.existsByInstanceIdAndCode(instanceId, "hero-custom")).thenReturn(false);
        when(displayTemplateRepository.save(any(CmsDisplayTemplate.class))).thenAnswer(inv -> {
            CmsDisplayTemplate t = inv.getArgument(0);
            ReflectionTestUtils.setField(t, "id", adtId);
            return t;
        });
        when(pageRepository.findBySiteIdAndInstanceIdAndSlug(any(), any(), any())).thenReturn(Optional.empty());
        when(pageRepository.save(any(Page.class))).thenAnswer(inv -> inv.getArgument(0));

        handler.initialize(ctx);

        ArgumentCaptor<Page> pageCaptor = ArgumentCaptor.forClass(Page.class);
        verify(pageRepository).save(pageCaptor.capture());
        PageLayoutDto layout = objectMapper.readValue(pageCaptor.getValue().getLayoutData(), PageLayoutDto.class);
        assertThat(layout.getZones().get("hero").get(0).getDisplayTemplateId()).isEqualTo(adtId);
    }

    @Test
    void runsPerSiteAndResolvesAdtDeclaredByAnotherSiteOfTheInstance(@TempDir Path tempDir) throws Exception {
        UUID instanceId = UUID.randomUUID();
        UUID siteId = UUID.randomUUID();
        UUID sharedAdtId = UUID.randomUUID();

        Files.writeString(tempDir.resolve("site.json"), """
                { "code": "marca", "name": "Marca" }
                """);
        Files.writeString(tempDir.resolve("pages.json"), """
                [
                  {
                    "slug": "catalogo",
                    "title": "Catálogo",
                    "sections": [
                      { "id": "s1", "slots": [[
                        { "type": "widget", "widgetCode": "object-list", "displayTemplateCode": "tarjetas-compartidas" }
                      ]] },
                      { "id": "s2", "columns": "50-50", "slots": [[], []], "rows": [[], [
                        { "columns": "100", "slots": [[]] },
                        { "columns": "50-50", "slots": [[], [
                          { "type": "widget", "widgetCode": "object-list", "displayTemplateCode": "tarjetas-compartidas" }
                        ]] }
                      ]] }
                    ]
                  }
                ]
                """);

        CmsDisplayTemplate shared = new CmsDisplayTemplate();
        ReflectionTestUtils.setField(shared, "id", sharedAdtId);
        shared.setCode("tarjetas-compartidas");
        shared.setWidgetCode("object-list");

        stubNewSite(instanceId, "marca", siteId);
        when(displayTemplateRepository.findByInstanceIdAndWidgetCodeOrderByNameAsc(instanceId, "object-list"))
                .thenReturn(List.of(shared));
        when(pageRepository.findBySiteIdAndInstanceIdAndSlug(any(), any(), any())).thenReturn(Optional.empty());
        when(pageRepository.save(any(Page.class))).thenAnswer(inv -> inv.getArgument(0));

        InitializerContext root = new InitializerContext(instanceId, "grupo.local", "Grupo",
                "es-CO", "America/Bogota", null, false, tempDir.getParent(), Map.of());
        InitializerContext ctx = root.forSite(tempDir.getFileName().toString(), tempDir);

        assertThat(handler.perSite()).isTrue();
        assertThat(handler.supports(ctx)).isTrue();
        handler.initialize(ctx);

        ArgumentCaptor<Page> pageCaptor = ArgumentCaptor.forClass(Page.class);
        verify(pageRepository).save(pageCaptor.capture());
        PageLayoutDto layout = objectMapper.readValue(pageCaptor.getValue().getLayoutData(), PageLayoutDto.class);
        assertThat(layout.getSections().get(0).getSlots().get(0).get(0).getDisplayTemplateId()).isEqualTo(sharedAdtId);
        List<PageLayoutDto.LayoutRowDto> rows = layout.getSections().get(1).rowsOf(1);
        assertThat(rows).extracting(PageLayoutDto.LayoutRowDto::getColumns).containsExactly("100", "50-50");
        assertThat(rows.get(1).getSlots().get(1).get(0).getDisplayTemplateId()).isEqualTo(sharedAdtId);
        verify(displayTemplateRepository, never()).save(any(CmsDisplayTemplate.class));
    }

    // ── objects.json / workflows.json / object-entries.json ────────────────────────────────

    @Mock private ObjectProvisioningAPI objectProvisioning;
    @Mock private WorkflowProvisioningAPI workflowProvisioning;

    private CmsDeclarativeSiteInitializerHandler microAppHandler() {
        return new CmsDeclarativeSiteInitializerHandler(
                siteRepository, displayTemplateRepository, contentRepository, pageRepository, pageTypeRepository,
                null, null, null, objectProvisioning, workflowProvisioning);
    }

    private void stubNewSite(UUID instanceId, String code, UUID siteId) {
        when(siteRepository.findByOrganizationIdAndCode(instanceId, code)).thenReturn(Optional.empty());
        when(siteRepository.save(any(Site.class))).thenAnswer(inv -> {
            Site s = inv.getArgument(0);
            ReflectionTestUtils.setField(s, "id", siteId);
            return s;
        });
    }

    @Test
    void provisionsObjectsRelationshipsWorkflowsAndEntriesFromInitializerFiles(@TempDir Path tempDir) throws Exception {
        UUID instanceId = UUID.randomUUID();
        UUID siteId = UUID.randomUUID();

        Files.writeString(tempDir.resolve("site.json"), """
                { "code": "tienda", "name": "Tienda" }
                """);
        Files.writeString(tempDir.resolve("objects.json"), """
                [
                  {
                    "code": "producto", "name": "Producto", "pluralName": "Productos",
                    "fields": [
                      { "name": "nombre", "label": "Nombre", "type": "text", "required": true },
                      { "name": "sku", "label": "SKU", "type": "text" },
                      { "name": "variantes", "label": "Variantes", "type": "repeatable",
                        "fields": [ { "name": "nombre", "label": "Nombre" }, { "name": "precio", "label": "Precio", "type": "number" } ] }
                    ]
                  },
                  {
                    "code": "pedido", "name": "Pedido",
                    "fields": [ { "name": "numero", "label": "Número", "type": "text" } ],
                    "relationships": [ { "name": "productos", "label": "Productos", "target": "producto", "type": "MANY_TO_MANY" } ]
                  }
                ]
                """);
        Files.writeString(tempDir.resolve("workflows.json"), """
                [
                  {
                    "slug": "hacer-pedido", "name": "Hacer pedido",
                    "settingsJson": { "accessPolicy": "PUBLIC", "objectCode": "pedido" },
                    "steps": [
                      { "stepKey": "datos", "title": "Tus datos", "stepType": "SCREEN_FORM",
                        "schemaData": { "fields": [ { "name": "numero", "label": "Número" } ] },
                        "transitions": { "onSuccess": "crear" } },
                      { "stepKey": "crear", "stepType": "ACTION_LOGIC",
                        "schemaData": "{\\"setValues\\":{\\"estado\\":\\"recibido\\"},\\"objectBinding\\":{\\"objectCode\\":\\"pedido\\",\\"operation\\":\\"CREATE\\"}}",
                        "transitions": { "onSuccess": "TERMINAL" } }
                    ]
                  }
                ]
                """);
        Files.createDirectories(tempDir.resolve("data"));
        Files.writeString(tempDir.resolve("data/productos.json"), """
                [ { "sku": "P-2", "nombre": "Cupcakes", "variantes": [ { "nombre": "x6", "precio": 30000 } ] } ]
                """);
        Files.writeString(tempDir.resolve("object-entries.json"), """
                [
                  { "objectCode": "producto", "keyField": "sku",
                    "entries": [ { "sku": "P-1", "nombre": "Torta" } ],
                    "file": "data/productos.json" },
                  { "objectCode": "producto", "demoOnly": true, "entries": [ { "sku": "DEMO", "nombre": "Demo" } ] }
                ]
                """);

        InitializerContext ctx = new InitializerContext(
                instanceId, "tienda.local", "Tienda", "es-CO", "America/Bogota", null, false, tempDir, Map.of());
        stubNewSite(instanceId, "tienda", siteId);
        when(objectProvisioning.ensureObject(eq(instanceId), eq(siteId), any()))
                .thenAnswer(inv -> new ObjectProvisioningAPI.ObjectProvisionResult(
                        ((ObjectProvisioningAPI.ObjectSpec) inv.getArgument(2)).code(), true, true, List.of()));
        when(workflowProvisioning.ensureWorkflow(eq(instanceId), eq(siteId), any())).thenReturn(true);

        microAppHandler().initialize(ctx);

        ArgumentCaptor<ObjectProvisioningAPI.ObjectSpec> objCaptor = ArgumentCaptor.forClass(ObjectProvisioningAPI.ObjectSpec.class);
        verify(objectProvisioning, times(2)).ensureObject(eq(instanceId), eq(siteId), objCaptor.capture());
        assertThat(objCaptor.getAllValues()).extracting(ObjectProvisioningAPI.ObjectSpec::code).containsExactly("producto", "pedido");
        Map<String, Object> variantes = objCaptor.getAllValues().get(0).fields().get(2);
        assertThat(variantes.get("type")).isEqualTo("repeatable");
        assertThat((List<?>) variantes.get("fields")).hasSize(2);

        verify(objectProvisioning).ensureRelationship(instanceId,
                new ObjectProvisioningAPI.RelationshipSpec("pedido", "producto", "productos", "Productos", "MANY_TO_MANY"));

        ArgumentCaptor<WorkflowProvisioningAPI.WorkflowSpec> wfCaptor = ArgumentCaptor.forClass(WorkflowProvisioningAPI.WorkflowSpec.class);
        verify(workflowProvisioning).ensureWorkflow(eq(instanceId), eq(siteId), wfCaptor.capture());
        WorkflowProvisioningAPI.WorkflowSpec wf = wfCaptor.getValue();
        assertThat(wf.slug()).isEqualTo("hacer-pedido");
        assertThat(objectMapper.readTree(wf.settingsJson()).path("accessPolicy").asString()).isEqualTo("PUBLIC");
        assertThat(wf.steps()).hasSize(2);
        assertThat(objectMapper.readTree(wf.steps().get(0).transitionsJson()).path("onSuccess").asString()).isEqualTo("crear");
        // schemaData como texto JSON se pasa tal cual; como objeto se serializa
        assertThat(objectMapper.readTree(wf.steps().get(1).schemaData()).path("setValues").path("estado").asString()).isEqualTo("recibido");
        assertThat(wf.steps().get(1).stepType()).isEqualTo("ACTION_LOGIC");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Map<String, Object>>> entriesCaptor = ArgumentCaptor.forClass(List.class);
        // demoOnly se omite porque loadDemoData = false
        verify(objectProvisioning, times(1)).seedEntries(eq(instanceId), eq(siteId), eq("producto"), eq("sku"), entriesCaptor.capture());
        assertThat(entriesCaptor.getValue()).extracting(e -> e.get("sku")).containsExactly("P-1", "P-2");
        verify(objectProvisioning, never()).seedEntries(any(), any(), any(), isNull(), anyList());
    }

    @Test
    void rejectsObjectEntriesFileOutsideInitializerDirectory(@TempDir Path tempDir) throws Exception {
        UUID instanceId = UUID.randomUUID();
        Files.writeString(tempDir.resolve("site.json"), """
                { "code": "tienda", "name": "Tienda" }
                """);
        Files.writeString(tempDir.resolve("object-entries.json"), """
                [ { "objectCode": "producto", "file": "../secretos.json" } ]
                """);
        InitializerContext ctx = new InitializerContext(
                instanceId, "tienda.local", "Tienda", "es-CO", "America/Bogota", null, false, tempDir, Map.of());
        stubNewSite(instanceId, "tienda", UUID.randomUUID());

        assertThatThrownBy(() -> microAppHandler().initialize(ctx))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ruta relativa");
        verify(objectProvisioning, never()).seedEntries(any(), any(), any(), any(), anyList());
    }

    @Test
    void skipsMicroAppFilesWhenProvisioningApisAreUnavailable(@TempDir Path tempDir) throws Exception {
        UUID instanceId = UUID.randomUUID();
        Files.writeString(tempDir.resolve("site.json"), """
                { "code": "tienda", "name": "Tienda" }
                """);
        Files.writeString(tempDir.resolve("objects.json"), """
                [ { "code": "producto", "name": "Producto", "fields": [ { "name": "nombre", "label": "Nombre" } ] } ]
                """);
        InitializerContext ctx = new InitializerContext(
                instanceId, "tienda.local", "Tienda", "es-CO", "America/Bogota", null, false, tempDir, Map.of());
        stubNewSite(instanceId, "tienda", UUID.randomUUID());

        handler.initialize(ctx); // handler sin APIs de aprovisionamiento: no falla, solo omite

        verify(siteRepository).save(any(Site.class));
    }

    @Test
    void importsInitializerMediaAndResolvesMediaReferencesInSiteContentsAndPages(@TempDir Path tempDir) throws Exception {
        UUID instanceId = UUID.randomUUID();
        UUID siteId = UUID.randomUUID();
        Path mediaStorageDir = tempDir.resolve("media-storage");
        Path initDir = tempDir.resolve("init");
        Files.createDirectories(initDir.resolve("media"));

        // Crear un PNG válido y un PDF válido dentro de init/media/
        java.io.ByteArrayOutputStream pngOut = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", pngOut);
        Files.write(initDir.resolve("media/hero.png"), pngOut.toByteArray());
        Files.writeString(initDir.resolve("media/brochure.pdf"), "%PDF-1.7\n1 0 obj\n<<>>\nendobj\n");

        Files.writeString(initDir.resolve("media.json"), """
                [
                  { "code": "hero-main", "file": "media/hero.png", "altText": "Banner principal" }
                ]
                """);
        Files.writeString(initDir.resolve("site.json"), """
                {
                  "code": "acme",
                  "name": "Acme",
                  "theme": { "logoUrl": "media:hero-main" }
                }
                """);
        Files.writeString(initDir.resolve("contents.json"), """
                [
                  {
                    "slug": "portada",
                    "title": "Portada",
                    "featuredImageUrl": "media:hero.png",
                    "body": "<p><a href=\\"media:brochure.pdf\\">Descargar</a></p>",
                    "data": { "imagen_fondo": "media:hero-main" }
                  }
                ]
                """);
        Files.writeString(initDir.resolve("pages.json"), """
                [
                  {
                    "slug": "inicio",
                    "title": "Inicio",
                    "seo": { "image": "media:hero-main", "description": "Declarada" },
                    "translations": {
                      "en": { "title": "Home", "seo": { "image": "media:hero.png" } },
                      "fr": { "title": "Accueil" },
                      "pt": { "title": "Início", "seo": { "image": "media:no-existe.jpg" } }
                    },
                    "sections": [
                      {
                        "id": "sec-1",
                        "background": { "type": "image", "imageUrl": "media:hero.png" },
                        "slots": [[ { "type": "content", "contentSlug": "portada" } ]]
                      }
                    ]
                  }
                ]
                """);

        CmsMediaRepository mediaRepo = org.mockito.Mockito.mock(CmsMediaRepository.class);
        when(mediaRepo.findByInstanceIdAndSiteIdAndSourceKey(any(), any(), any())).thenReturn(Optional.empty());
        when(mediaRepo.save(any(CmsMedia.class))).thenAnswer(inv -> inv.getArgument(0));
        CmsMediaService mediaService = new CmsMediaService(mediaRepo, mediaStorageDir.toString());

        CmsDeclarativeSiteInitializerHandler handlerWithMedia = new CmsDeclarativeSiteInitializerHandler(
                siteRepository, displayTemplateRepository, contentRepository, pageRepository, pageTypeRepository,
                null, null, null, null, null, mediaService
        );

        stubNewSite(instanceId, "acme", siteId);
        when(contentRepository.findBySiteIdAndInstanceIdAndSlugAndArchivedFalse(any(), any(), any())).thenReturn(Optional.empty());
        when(contentRepository.save(any(Content.class))).thenAnswer(inv -> {
            Content c = inv.getArgument(0);
            ReflectionTestUtils.setField(c, "id", UUID.randomUUID());
            return c;
        });
        when(pageRepository.findBySiteIdAndInstanceIdAndSlug(any(), any(), any())).thenReturn(Optional.empty());
        when(pageRepository.save(any(Page.class))).thenAnswer(inv -> inv.getArgument(0));

        CmsI18nService i18n = org.mockito.Mockito.mock(CmsI18nService.class);
        ReflectionTestUtils.setField(handlerWithMedia, "i18nService", i18n);

        InitializerContext ctx = new InitializerContext(
                instanceId, "acme.local", "Acme", "es-CO", "America/Bogota", null, false, initDir, Map.of());

        handlerWithMedia.initialize(ctx);

        // Se importaron ambos archivos: hero.png (desde media.json) y brochure.pdf (auto-descubierto en media/)
        ArgumentCaptor<CmsMedia> mediaCaptor = ArgumentCaptor.forClass(CmsMedia.class);
        verify(mediaRepo, times(2)).save(mediaCaptor.capture());
        List<CmsMedia> savedMedia = mediaCaptor.getAllValues();
        CmsMedia hero = savedMedia.stream().filter(m -> m.getFileName().equals("hero.png")).findFirst().orElseThrow();
        CmsMedia pdf = savedMedia.stream().filter(m -> m.getFileName().equals("brochure.pdf")).findFirst().orElseThrow();
        assertThat(hero.getMediaType()).isEqualTo(CmsMedia.MediaType.IMAGE);
        assertThat(hero.getAltText()).isEqualTo("Banner principal");
        assertThat(pdf.getMediaType()).isEqualTo(CmsMedia.MediaType.DOCUMENT);

        // Site.config.theme.logoUrl resuelto a /cms/media/...
        ArgumentCaptor<Site> siteCaptor = ArgumentCaptor.forClass(Site.class);
        verify(siteRepository, times(2)).save(siteCaptor.capture());
        @SuppressWarnings("unchecked")
        Map<String, Object> theme = (Map<String, Object>) siteCaptor.getAllValues().get(1).getConfig().get("theme");
        assertThat(theme.get("logoUrl")).isEqualTo(hero.getUrl());

        // Content featuredImageUrl, data y body resueltos a /cms/media/...
        ArgumentCaptor<Content> contentCaptor = ArgumentCaptor.forClass(Content.class);
        verify(contentRepository).save(contentCaptor.capture());
        Content savedContent = contentCaptor.getValue();
        assertThat(savedContent.getFeaturedImageUrl()).isEqualTo(hero.getUrl());
        assertThat(savedContent.getData().get("imagen_fondo")).isEqualTo(hero.getUrl());
        assertThat(savedContent.getBody()).contains(pdf.getUrl());

        // Page section background imageUrl resuelto a /cms/media/...
        ArgumentCaptor<Page> pageCaptor = ArgumentCaptor.forClass(Page.class);
        verify(pageRepository).save(pageCaptor.capture());
        Page savedPage = pageCaptor.getValue();
        assertThat(savedPage.getLayoutData()).contains(hero.getUrl());

        // SEO de la página y de cada idioma, también resuelto
        assertThat(PageSeo.parse(savedPage.getSeoData())).isEqualTo(new PageSeo("", "Declarada", "", hero.getUrl()));
        verify(i18n).savePageTranslation(any(), any(), org.mockito.ArgumentMatchers.eq("en"), any(), any(), any(),
                org.mockito.ArgumentMatchers.eq("{\"image\":\"" + hero.getUrl() + "\"}"));
        verify(i18n).savePageTranslation(any(), any(), org.mockito.ArgumentMatchers.eq("fr"), any(), any(), any(),
                org.mockito.ArgumentMatchers.isNull());
        // Una imagen que no existe se omite: no se publica una dirección «media:»
        verify(i18n).savePageTranslation(any(), any(), org.mockito.ArgumentMatchers.eq("pt"), any(), any(), any(),
                org.mockito.ArgumentMatchers.isNull());

        // Al volver a aplicar, lo declarado manda y lo demás se conserva
        savedPage.setSeoData("{\"title\":\"Puesto en el panel\",\"description\":\"Anterior\"}");
        when(pageRepository.findBySiteIdAndInstanceIdAndSlug(any(), any(), any())).thenReturn(Optional.of(savedPage));
        handlerWithMedia.initialize(new InitializerContext(instanceId, "acme.local", "Acme", "es-CO", "America/Bogota",
                null, false, initDir, Map.of("refreshExisting", true)));
        PageSeo refreshed = PageSeo.parse(savedPage.getSeoData());
        assertThat(refreshed.title()).isEqualTo("Puesto en el panel");
        assertThat(refreshed.description()).isEqualTo("Declarada");
        assertThat(refreshed.image()).startsWith("/cms/media/");
    }
}
