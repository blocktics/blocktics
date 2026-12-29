package io.blocktics.apps.cms.widget;

import io.blocktics.apps.cms.domain.Content;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.dto.PageLayoutDto;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.service.CmsDisplayTemplateService;
import io.blocktics.platform.api.ObjectDataAPI;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.AfterEach;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PageWidgetRenderServiceTest {

    @Mock private CmsDisplayTemplateService displayTemplateService;
    @Mock private ContentRepository contentRepository;

    private AdtTemplateEngine engine;
    private PageWidgetCatalog catalog;
    private PageWidgetRenderService renderService;

    private Site site;
    private Page homePage;
    private Page servicesPage;

    @BeforeEach
    void setUp() {
        engine = new AdtTemplateEngine();
        catalog = new PageWidgetCatalog();
        renderService = new PageWidgetRenderService(catalog, displayTemplateService, engine, contentRepository);

        site = new Site();
        ReflectionTestUtils.setField(site, "id", UUID.randomUUID());
        site.setInstanceId(UUID.randomUUID());
        site.setCode("clinica");
        site.setName("Clinica Dental Ejemplo");
        site.setDescription("Odontología especializada");

        homePage = new Page();
        homePage.setTitle("Inicio");
        homePage.setSlug("inicio");
        homePage.setDescription("Bienvenidos");

        servicesPage = new Page();
        servicesPage.setTitle("Servicios");
        servicesPage.setSlug("servicios");
    }

    @Test
    void adtEngineEscapesHtmlAndHandlesIfElseAndEach() {
        String tpl = """
                <h1>{{title}}</h1>
                {{#if showList}}<ul>{{#each items}}<li>{{name}}</li>{{/each}}</ul>{{else}}<p>Vacío</p>{{/if}}
                """;
        String rendered = engine.render(tpl, Map.of(
                "title", "<script>alert(1)</script>",
                "showList", true,
                "items", List.of(Map.of("name", "Ortodoncia"), Map.of("name", "Implantes"))
        ));

        assertThat(rendered).contains("&lt;script&gt;alert(1)&lt;/script&gt;");
        assertThat(rendered).doesNotContain("<script>");
        assertThat(rendered).contains("<li>Ortodoncia</li>", "<li>Implantes</li>");
    }

    @Test
    void rendersSiteNavWithActivePageAndVerticalMode() {
        when(displayTemplateService.resolveTemplateBody(any(), any(), eq("site-nav"), any()))
                .thenReturn(Optional.empty());

        PageLayoutDto.LayoutItemDto item = new PageLayoutDto.LayoutItemDto();
        item.setType("widget");
        item.setWidgetCode("site-nav");
        item.setConfig(Map.of("orientation", "vertical", "ctaLabel", "Agendar", "ctaUrl", "/public/clinica/contacto"));

        String html = renderService.renderWidget(item, site, servicesPage, List.of(homePage, servicesPage), "/public/clinica", false);

        assertThat(html).contains("Navegación lateral");
        assertThat(html).contains("Clinica Dental Ejemplo");
        assertThat(html).contains("/public/clinica/servicios");
        assertThat(html).contains("Agendar");
    }

    @Test
    void rendersCustomAdtOverrideWhenProvided() {
        UUID customAdtId = UUID.randomUUID();
        when(displayTemplateService.resolveTemplateBody(eq(site.getInstanceId()), eq(site.getId()), eq("hero-banner"), eq(customAdtId)))
                .thenReturn(Optional.of("<div class=\"custom-adt\">{{config.title}} - {{site.name}}</div>"));

        PageLayoutDto.LayoutItemDto item = new PageLayoutDto.LayoutItemDto();
        item.setType("widget");
        item.setWidgetCode("hero-banner");
        item.setDisplayTemplateId(customAdtId);
        item.setConfig(Map.of("title", "Sonrisa Perfecta"));

        String html = renderService.renderWidget(item, site, homePage, List.of(homePage), "/public/clinica", false);

        assertThat(html).isEqualTo("<div class=\"custom-adt\">Sonrisa Perfecta - Clinica Dental Ejemplo</div>");
    }

    @Test
    void rendersContentListFilteredByCategoryAndLimit() {
        when(displayTemplateService.resolveTemplateBody(any(), any(), eq("content-list"), any()))
                .thenReturn(Optional.empty());

        Content c1 = new Content();
        c1.setTitle("Blanqueamiento Dental");
        c1.setSlug("blanqueamiento");
        c1.setCategory("tratamientos");
        c1.setStatus(Content.ContentStatus.PUBLISHED);
        c1.setArchived(false);

        Content c2 = new Content();
        c2.setTitle("Noticia interna");
        c2.setSlug("noticia");
        c2.setCategory("noticias");
        c2.setStatus(Content.ContentStatus.PUBLISHED);
        c2.setArchived(false);

        when(contentRepository.findForSiteIncludingGlobal(site.getId(), site.getInstanceId()))
                .thenReturn(List.of(c1, c2));

        PageLayoutDto.LayoutItemDto item = new PageLayoutDto.LayoutItemDto();
        item.setType("widget");
        item.setWidgetCode("content-list");
        item.setConfig(Map.of("title", "Tratamientos", "category", "tratamientos", "limit", 3));

        String html = renderService.renderWidget(item, site, homePage, List.of(homePage), "/public/clinica", false);

        assertThat(html).contains("Blanqueamiento Dental");
        assertThat(html).doesNotContain("Noticia interna");
    }

    @Test
    void rendersSplitShowcasePricingAndFaqWidgets() {
        when(displayTemplateService.resolveTemplateBody(any(), any(), any(), any()))
                .thenReturn(Optional.empty());

        PageLayoutDto.LayoutItemDto split = new PageLayoutDto.LayoutItemDto();
        split.setType("widget");
        split.setWidgetCode("split-showcase");
        split.setConfig(Map.of("imagePosition", "right", "title", "Core + SDK", "imageUrl", "/cms/blocktics-site/architecture-sdk.png"));

        String splitHtml = renderService.renderWidget(split, site, homePage, List.of(homePage), "/public/clinica", false);
        assertThat(splitHtml).contains("Core + SDK").contains("lg:order-2");

        PageLayoutDto.LayoutItemDto pricing = new PageLayoutDto.LayoutItemDto();
        pricing.setType("widget");
        pricing.setWidgetCode("pricing-tiers");
        pricing.setConfig(Map.of("title", "Nuestros Planes"));
        String pricingHtml = renderService.renderWidget(pricing, site, homePage, List.of(homePage), "/public/clinica", false);
        assertThat(pricingHtml).contains("Nuestros Planes").contains("Business SDK");

        PageLayoutDto.LayoutItemDto faq = new PageLayoutDto.LayoutItemDto();
        faq.setType("widget");
        faq.setWidgetCode("faq-accordion");
        faq.setConfig(Map.of("title", "Preguntas Clave"));
        String faqHtml = renderService.renderWidget(faq, site, homePage, List.of(homePage), "/public/clinica", false);
        assertThat(faqHtml).contains("Preguntas Clave").contains("x-data=");
    }

    @Test
    void rendersValidClientExtensionAndRejectsUnsafeTagOrScriptUrl() {
        when(displayTemplateService.resolveTemplateBody(any(), any(), eq("client-extension"), any()))
                .thenReturn(Optional.empty());

        PageLayoutDto.LayoutItemDto valid = new PageLayoutDto.LayoutItemDto();
        valid.setType("widget");
        valid.setWidgetCode("client-extension");
        valid.setConfig(Map.of(
                "tagName", "bt-architecture-explorer",
                "scriptUrl", "/extensions/bt-architecture-explorer.js",
                "propsJson", "{\"defaultTab\":\"react\"}"
        ));

        String validHtml = renderService.renderWidget(valid, site, homePage, List.of(homePage), "/public/clinica", false);
        assertThat(validHtml).contains("<bt-architecture-explorer");
        assertThat(validHtml).contains("data-site=\"clinica\"");
        assertThat(validHtml).contains("data-page=\"inicio\"");
        assertThat(validHtml).contains("<script type=\"module\" src=\"/extensions/bt-architecture-explorer.js\"></script>");

        PageLayoutDto.LayoutItemDto invalidTag = new PageLayoutDto.LayoutItemDto();
        invalidTag.setType("widget");
        invalidTag.setWidgetCode("client-extension");
        invalidTag.setConfig(Map.of(
                "tagName", "script",
                "scriptUrl", "/extensions/bt-architecture-explorer.js"
        ));
        String invalidTagHtml = renderService.renderWidget(invalidTag, site, homePage, List.of(homePage), "/public/clinica", false);
        assertThat(invalidTagHtml).contains("tagName inválido");
        assertThat(invalidTagHtml).doesNotContain("<script type=\"module\"");

        PageLayoutDto.LayoutItemDto invalidUrl = new PageLayoutDto.LayoutItemDto();
        invalidUrl.setType("widget");
        invalidUrl.setWidgetCode("client-extension");
        invalidUrl.setConfig(Map.of(
                "tagName", "bt-widget",
                "scriptUrl", "javascript:alert(1)"
        ));
        String invalidUrlHtml = renderService.renderWidget(invalidUrl, site, homePage, List.of(homePage), "/public/clinica", false);
        assertThat(invalidUrlHtml).contains("scriptUrl inválido");
        assertThat(invalidUrlHtml).doesNotContain("javascript:alert(1)");
    }

    @Test
    void rendersObjectListInCardsTableAndFilteredCustomAdt() {
        ObjectDataAPI mockObjectApi = legacyObjectApiMock();
        PageWidgetRenderService serviceWithObjects = new PageWidgetRenderService(
                catalog, displayTemplateService, engine, contentRepository, new NavigationTreeService(null), mockObjectApi);

        ObjectDataAPI.ObjectSummary summary = new ObjectDataAPI.ObjectSummary(
                "servicio",
                "Servicio",
                "Servicios Médicos",
                "obj_12345678_servicio",
                List.of(
                        Map.of("name", "nombre", "label", "Nombre", "type", "text"),
                        Map.of("name", "estado", "label", "Estado", "type", "select"),
                        Map.of("name", "activo", "label", "Activo", "type", "boolean")
                )
        );
        when(mockObjectApi.findPublishedObject("servicio")).thenReturn(Optional.of(summary));
        when(mockObjectApi.listEntries("servicio")).thenReturn(List.of(
                Map.of("id", UUID.randomUUID(), "nombre", "Ortodoncia", "estado", "Activo", "activo", true),
                Map.of("id", UUID.randomUUID(), "nombre", "Implante", "estado", "Inactivo", "activo", false)
        ));
        when(displayTemplateService.resolveTemplateBody(any(), any(), eq("object-list"), any()))
                .thenReturn(Optional.empty());

        // 1. Cards + filter
        PageLayoutDto.LayoutItemDto cardsItem = new PageLayoutDto.LayoutItemDto();
        cardsItem.setType("widget");
        cardsItem.setWidgetCode("object-list");
        cardsItem.setConfig(Map.of("objectCode", "servicio", "layout", "cards", "filterField", "estado", "filterValue", "Activo"));

        String cardsHtml = serviceWithObjects.renderWidget(cardsItem, site, homePage, List.of(homePage), "/public/clinica", false);
        assertThat(cardsHtml).contains("Servicios Médicos").contains("Ortodoncia").contains("Sí");
        assertThat(cardsHtml).doesNotContain("Implante");

        // 2. Table layout (all rows)
        PageLayoutDto.LayoutItemDto tableItem = new PageLayoutDto.LayoutItemDto();
        tableItem.setType("widget");
        tableItem.setWidgetCode("object-list");
        tableItem.setConfig(Map.of("objectCode", "servicio", "layout", "table"));

        String tableHtml = serviceWithObjects.renderWidget(tableItem, site, homePage, List.of(homePage), "/public/clinica", false);
        assertThat(tableHtml).contains("<table").contains("Ortodoncia").contains("Implante");

        // 3. Custom ADT accessing {{nombre}} directly
        UUID customAdt = UUID.randomUUID();
        when(displayTemplateService.resolveTemplateBody(eq(site.getInstanceId()), eq(site.getId()), eq("object-list"), eq(customAdt)))
                .thenReturn(Optional.of("<ul>{{#each entries}}<li>{{nombre}} ({{estado}})</li>{{/each}}</ul>"));

        PageLayoutDto.LayoutItemDto customItem = new PageLayoutDto.LayoutItemDto();
        customItem.setType("widget");
        customItem.setWidgetCode("object-list");
        customItem.setDisplayTemplateId(customAdt);
        customItem.setConfig(Map.of("objectCode", "servicio"));

        String customHtml = serviceWithObjects.renderWidget(customItem, site, homePage, List.of(homePage), "/public/clinica", false);
        assertThat(customHtml).isEqualTo("<ul><li>Ortodoncia (Activo)</li><li>Implante (Inactivo)</li></ul>");
    }

    @Test
    void rendersObjectDetailAndWorkflowEmbedWidgets() {
        ObjectDataAPI mockObjectApi = legacyObjectApiMock();
        PageWidgetRenderService serviceWithObjects = new PageWidgetRenderService(
                catalog, displayTemplateService, engine, contentRepository, new NavigationTreeService(null), mockObjectApi);

        UUID entryId = UUID.randomUUID();
        ObjectDataAPI.ObjectSummary summary = new ObjectDataAPI.ObjectSummary(
                "servicio", "Servicio", "Servicios", "obj_12345678_servicio",
                List.of(Map.of("name", "nombre", "label", "Nombre", "type", "text"))
        );
        when(mockObjectApi.findPublishedObject("servicio")).thenReturn(Optional.of(summary));
        when(mockObjectApi.getEntry("servicio", entryId)).thenReturn(Optional.of(Map.of("id", entryId, "nombre", "Blanqueamiento")));
        when(displayTemplateService.resolveTemplateBody(any(), any(), any(), any())).thenReturn(Optional.empty());

        PageLayoutDto.LayoutItemDto detailItem = new PageLayoutDto.LayoutItemDto();
        detailItem.setType("widget");
        detailItem.setWidgetCode("object-detail");
        detailItem.setConfig(Map.of("objectCode", "servicio", "entryId", entryId.toString(), "backUrl", "/public/clinica/servicios"));

        String detailHtml = serviceWithObjects.renderWidget(detailItem, site, homePage, List.of(homePage), "/public/clinica", false);
        assertThat(detailHtml).contains("Blanqueamiento").contains("/public/clinica/servicios");

        PageLayoutDto.LayoutItemDto wfItem = new PageLayoutDto.LayoutItemDto();
        wfItem.setType("widget");
        wfItem.setWidgetCode("workflow-embed");
        wfItem.setConfig(Map.of("workflowSlug", "agendar-cita", "title", "Agenda tu cita", "height", "700px"));

        String wfHtml = serviceWithObjects.renderWidget(wfItem, site, homePage, List.of(homePage), "/public/clinica", false);
        assertThat(wfHtml).contains("/w/agendar-cita").contains("700px").contains("Agenda tu cita");

        // Unsafe slug rejected
        PageLayoutDto.LayoutItemDto badWf = new PageLayoutDto.LayoutItemDto();
        badWf.setType("widget");
        badWf.setWidgetCode("workflow-embed");
        badWf.setConfig(Map.of("workflowSlug", "../admin/users"));
        String badWfHtml = serviceWithObjects.renderWidget(badWf, site, homePage, List.of(homePage), "/public/clinica", false);
        assertThat(badWfHtml).doesNotContain("<iframe").doesNotContain("hx-get=");
    }

    @Test
    void rendersInlineHtmxWorkflowAndMicroAppObjectActionsAndExternalProvider() {
        ObjectDataAPI mockObjectApi = legacyObjectApiMock();
        PageWidgetRenderService serviceWithObjects = new PageWidgetRenderService(
                catalog, displayTemplateService, engine, contentRepository, new NavigationTreeService(null), mockObjectApi);

        UUID entryId = UUID.randomUUID();
        ObjectDataAPI.ObjectSummary summary = new ObjectDataAPI.ObjectSummary(
                "pqrs", "PQRS", "Solicitudes PQRS", "obj_12345678_pqrs",
                List.of(Map.of("name", "asunto", "label", "Asunto", "type", "text"))
        );
        when(mockObjectApi.findPublishedObject("pqrs")).thenReturn(Optional.of(summary));
        when(mockObjectApi.listEntries("pqrs")).thenReturn(List.of(Map.of("id", entryId, "asunto", "Soporte")));
        when(displayTemplateService.resolveTemplateBody(any(), any(), any(), any())).thenReturn(Optional.empty());

        // 1. object-list with Micro-App create & row actions
        PageLayoutDto.LayoutItemDto listItem = new PageLayoutDto.LayoutItemDto();
        listItem.setType("widget");
        listItem.setWidgetCode("object-list");
        listItem.setConfig(Map.of(
                "objectCode", "pqrs",
                "createWorkflowSlug", "radicar-pqrs",
                "createButtonLabel", "+ Radicar",
                "rowActionWorkflowSlug", "gestionar-pqrs",
                "rowActionLabel", "Responder"
        ));
        String listHtml = serviceWithObjects.renderWidget(listItem, site, homePage, List.of(homePage), "/public/clinica", false);
        assertThat(listHtml)
                .contains("/w/radicar-pqrs/embed?objectCode=pqrs")
                .contains("+ Radicar")
                .contains("/w/gestionar-pqrs/embed?objectCode=pqrs&amp;entryId=" + entryId)
                .contains("Responder")
                .contains("@object-updated.window");

        // 1b. En una página privada, sin permiso de crear ni editar no queda ni el botón ni el enlace al flujo
        //     (ADR-0057 fase 3); con permiso de editar, solo la acción por registro.
        io.blocktics.apps.cms.domain.Page privatePage = new io.blocktics.apps.cms.domain.Page();
        privatePage.setSlug("pqrs-privadas");
        privatePage.setIsPublic(false);
        privatePage.setSiteId(site.getId());
        io.blocktics.platform.security.AccessService readOnly = org.mockito.Mockito.mock(io.blocktics.platform.security.AccessService.class);
        when(readOnly.can("objects:pqrs:read", site.getId())).thenReturn(true);
        when(readOnly.can("objects:pqrs:create", site.getId())).thenReturn(false);
        when(readOnly.can("objects:pqrs:update", site.getId())).thenReturn(false);
        serviceWithObjects.setAccess(readOnly);
        String readOnlyHtml = serviceWithObjects.renderWidget(listItem, site, privatePage, List.of(privatePage), "/private/clinica", true);
        assertThat(readOnlyHtml).contains("Soporte").doesNotContain("/w/gestionar-pqrs").doesNotContain("/w/radicar-pqrs");
        when(readOnly.can("objects:pqrs:update", site.getId())).thenReturn(true);
        String editorHtml = serviceWithObjects.renderWidget(listItem, site, privatePage, List.of(privatePage), "/private/clinica", true);
        assertThat(editorHtml).contains("/w/gestionar-pqrs/embed").doesNotContain("/w/radicar-pqrs");
        serviceWithObjects.setAccess(null);

        // 2. workflow-embed inline HTMX mode (default) with preloaded entryId
        PageLayoutDto.LayoutItemDto wfInline = new PageLayoutDto.LayoutItemDto();
        wfInline.setType("widget");
        wfInline.setWidgetCode("workflow-embed");
        wfInline.setConfig(Map.of("workflowSlug", "gestionar-pqrs", "objectCode", "pqrs", "entryId", entryId.toString()));
        String inlineHtml = serviceWithObjects.renderWidget(wfInline, site, homePage, List.of(homePage), "/public/clinica", false);
        assertThat(inlineHtml)
                .contains("hx-get=\"/w/gestionar-pqrs/embed?entryId=" + entryId + "&amp;objectCode=pqrs\"")
                .doesNotContain("<iframe");

        // 3. External SPI PageWidgetProvider discovered dynamically by PageWidgetCatalog
        io.blocktics.platform.widget.PageWidgetProvider customProvider = new io.blocktics.platform.widget.PageWidgetProvider() {
            @Override
            public List<io.blocktics.platform.widget.PageWidgetDefinition> definitions() {
                return List.of(new io.blocktics.platform.widget.PageWidgetDefinition(
                        "custom-kpi", "KPI Externo", "Analítica", "Widget de plugin", "chart-bar",
                        List.of("main"), Map.of(), List.of(), List.of("kpiValue"),
                        "<div class=\"kpi\">{{kpiValue}}</div>"
                ));
            }
            @Override
            public void enrichContext(String widgetCode, io.blocktics.platform.widget.PageWidgetRenderContext rc, Map<String, Object> ctx) {
                ctx.put("kpiValue", "99.9%");
            }
        };
        PageWidgetCatalog extCatalog = new PageWidgetCatalog(List.of(customProvider));
        PageWidgetRenderService extRender = new PageWidgetRenderService(extCatalog, displayTemplateService, engine, contentRepository);
        PageLayoutDto.LayoutItemDto extItem = new PageLayoutDto.LayoutItemDto();
        extItem.setType("widget");
        extItem.setWidgetCode("custom-kpi");
        assertThat(extRender.renderWidget(extItem, site, homePage, List.of(homePage), "/public/clinica", false))
                .isEqualTo("<div class=\"kpi\">99.9%</div>");
    }

    /**
     * Mock que ejecuta los métodos {@code default} de {@link ObjectDataAPI}: simula una
     * implementación que solo provee los métodos originales (compatibilidad hacia atrás).
     */
    private static ObjectDataAPI legacyObjectApiMock() {
        return Mockito.mock(ObjectDataAPI.class, Mockito.withSettings()
                .defaultAnswer(Mockito.CALLS_REAL_METHODS)
                // los default methods invocan sobrecargas con el mismo nombre que las stubbeadas
                .strictness(org.mockito.quality.Strictness.LENIENT));
    }

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    private static PageLayoutDto.LayoutItemDto objectWidget(String code, Map<String, Object> config) {
        PageLayoutDto.LayoutItemDto item = new PageLayoutDto.LayoutItemDto();
        item.setType("widget");
        item.setWidgetCode(code);
        item.setConfig(config);
        return item;
    }

    private static final List<Map<String, Object>> PRODUCT_FIELDS = List.of(
            Map.of("name", "nombre", "label", "Nombre", "type", "text"),
            Map.of("name", "marca", "label", "Marca", "type", "select", "options", List.of("kiosco", "jardin")),
            Map.of("name", "categoria", "label", "Categoría", "type", "select"),
            Map.of("name", "orden", "label", "Orden", "type", "number"),
            Map.of("name", "activo", "label", "Activo", "type", "boolean"),
            Map.of("name", "galeria", "label", "Galería", "type", "repeatable"),
            Map.of("name", "variantes", "label", "Variantes", "type", "repeatable")
    );

    @Test
    void exposesRepeatableFieldsAsListsInObjectListAndDetail() {
        ObjectDataAPI api = Mockito.mock(ObjectDataAPI.class);
        PageWidgetRenderService service = new PageWidgetRenderService(
                catalog, displayTemplateService, engine, contentRepository, new NavigationTreeService(null), api);
        UUID entryId = UUID.randomUUID();
        ObjectDataAPI.ObjectSummary summary = new ObjectDataAPI.ObjectSummary(
                "producto", "Producto", "Productos", "obj_12345678_producto", PRODUCT_FIELDS);
        Map<String, Object> row = new java.util.HashMap<>();
        row.put("id", entryId);
        row.put("nombre", "Torta");
        // JSONB llega como texto JSON (PGobject.toString()); galería como lista de escalares
        row.put("galeria", "[\"/img/a.jpg\", \"/img/b.jpg\"]");
        row.put("variantes", "[{\"nombre\":\"Pequeña\",\"precio\":45000},{\"nombre\":\"Grande\",\"precio\":80000}]");
        when(api.findPublishedObject(site.getInstanceId(), "producto")).thenReturn(Optional.of(summary));
        when(api.queryEntries(eq(site.getInstanceId()), eq(site.getId()), eq("producto"), any()))
                .thenReturn(new ObjectDataAPI.EntryPage(List.of(row), 1, 0, 12, 1));
        when(api.getEntry(site.getInstanceId(), site.getId(), "producto", entryId)).thenReturn(Optional.of(row));

        UUID listAdt = UUID.randomUUID();
        UUID detailAdt = UUID.randomUUID();
        when(displayTemplateService.resolveTemplateBody(any(), any(), eq("object-list"), eq(listAdt)))
                .thenReturn(Optional.of("{{#each entries}}{{nombre}}:{{#each galeria}}[{{value}}]{{/each}}"
                        + "{{#each variantes}}({{nombre}}={{precio}}){{/each}}{{/each}}"));
        when(displayTemplateService.resolveTemplateBody(any(), any(), eq("object-detail"), eq(detailAdt)))
                .thenReturn(Optional.of("{{#if entry.variantes}}{{#each entry.variantes}}<li>{{nombre}}</li>{{/each}}{{/if}}"));
        when(displayTemplateService.resolveTemplateBody(any(), any(), eq("object-list"), isNull()))
                .thenReturn(Optional.empty());

        PageLayoutDto.LayoutItemDto list = objectWidget("object-list", Map.of("objectCode", "producto"));
        list.setDisplayTemplateId(listAdt);
        assertThat(service.renderWidget(list, site, homePage, List.of(homePage), "/public/clinica", false))
                .isEqualTo("Torta:[/img/a.jpg][/img/b.jpg](Pequeña=45000)(Grande=80000)");

        PageLayoutDto.LayoutItemDto detail = objectWidget("object-detail", Map.of("objectCode", "producto", "entryId", entryId.toString()));
        detail.setDisplayTemplateId(detailAdt);
        assertThat(service.renderWidget(detail, site, homePage, List.of(homePage), "/public/clinica", false))
                .isEqualTo("<li>Pequeña</li><li>Grande</li>");

        // La plantilla por defecto (tabla) muestra un resumen legible, no el JSON crudo
        String table = service.renderWidget(objectWidget("object-list", Map.of("objectCode", "producto", "layout", "table")),
                site, homePage, List.of(homePage), "/public/clinica", false);
        assertThat(table).contains("Pequeña · 45000, Grande · 80000").doesNotContain("[{");
    }

    @Test
    void objectListAppliesConfiguredAndUrlFiltersSortAndPagination() {
        ObjectDataAPI api = Mockito.mock(ObjectDataAPI.class);
        PageWidgetRenderService service = new PageWidgetRenderService(
                catalog, displayTemplateService, engine, contentRepository, new NavigationTreeService(null), api);
        ObjectDataAPI.ObjectSummary summary = new ObjectDataAPI.ObjectSummary(
                "producto", "Producto", "Productos", "obj_12345678_producto", PRODUCT_FIELDS);
        when(api.findPublishedObject(site.getInstanceId(), "producto")).thenReturn(Optional.of(summary));
        List<Map<String, Object>> rows = List.of(Map.of("id", UUID.randomUUID(), "nombre", "Torta de chocolate"));
        when(api.queryEntries(eq(site.getInstanceId()), eq(site.getId()), eq("producto"), any()))
                .thenReturn(new ObjectDataAPI.EntryPage(rows, 25, 1, 10, 3));
        when(displayTemplateService.resolveTemplateBody(any(), any(), any(), any())).thenReturn(Optional.empty());

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addParameter("categoria", "tortas");
        request.addParameter("marca", "jardin");   // no declarado como parámetro de URL: se ignora
        request.addParameter("secreto", "x");         // campo inexistente: se ignora
        request.addParameter("page", "2");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        Map<String, Object> config = new java.util.HashMap<>();
        config.put("objectCode", "producto");
        config.put("filterField", "activo");          // filtro heredado
        config.put("filterValue", "true");
        config.put("filters", List.of(
                Map.of("field", "marca", "value", "kiosco"),
                Map.of("field", "categoria", "param", "categoria"),
                Map.of("field", "secreto", "param", "secreto"),
                Map.of("field", "galeria", "value", "x")));   // repetible: no filtrable
        config.put("sortField", "orden");
        config.put("sortDirection", "asc");
        config.put("limit", 10);
        config.put("paginate", true);

        String html = service.renderWidget(objectWidget("object-list", config), site, homePage, List.of(homePage), "/public/clinica", false);

        ArgumentCaptor<ObjectDataAPI.EntryQuery> captor = ArgumentCaptor.forClass(ObjectDataAPI.EntryQuery.class);
        Mockito.verify(api).queryEntries(eq(site.getInstanceId()), eq(site.getId()), eq("producto"), captor.capture());
        ObjectDataAPI.EntryQuery query = captor.getValue();
        assertThat(query.filters()).containsExactly(
                new ObjectDataAPI.EntryFilter("activo", "true"),
                new ObjectDataAPI.EntryFilter("marca", "kiosco"),
                new ObjectDataAPI.EntryFilter("categoria", "tortas"));
        assertThat(query.sortField()).isEqualTo("orden");
        assertThat(query.sortAscending()).isTrue();
        assertThat(query.page()).isEqualTo(1);
        assertThat(query.size()).isEqualTo(10);

        assertThat(html)
                .contains("Torta de chocolate")
                .contains("25 registro(s)")
                .contains("aria-label=\"Paginación\"")
                .contains("Siguiente")
                .contains("page=3")
                .contains("categoria=tortas")
                .contains("aria-current=\"page\" class=\"px-3 py-1.5 rounded-lg bg-slate-900 text-white text-xs font-semibold\">2</span>");
    }

    @Test
    void legacyObjectApiImplementationsStillSortAndPageInMemory() {
        ObjectDataAPI api = legacyObjectApiMock();
        PageWidgetRenderService service = new PageWidgetRenderService(
                catalog, displayTemplateService, engine, contentRepository, new NavigationTreeService(null), api);
        ObjectDataAPI.ObjectSummary summary = new ObjectDataAPI.ObjectSummary(
                "producto", "Producto", "Productos", "obj_12345678_producto", PRODUCT_FIELDS);
        when(api.findPublishedObject("producto")).thenReturn(Optional.of(summary));
        when(api.listEntries("producto")).thenReturn(List.of(
                Map.of("id", UUID.randomUUID(), "nombre", "C", "orden", 3),
                Map.of("id", UUID.randomUUID(), "nombre", "A", "orden", 1),
                Map.of("id", UUID.randomUUID(), "nombre", "B", "orden", 2)));
        UUID adt = UUID.randomUUID();
        when(displayTemplateService.resolveTemplateBody(any(), any(), eq("object-list"), eq(adt)))
                .thenReturn(Optional.of("{{#each entries}}{{nombre}}{{/each}}|{{entryCount}}"));

        PageLayoutDto.LayoutItemDto item = objectWidget("object-list",
                Map.of("objectCode", "producto", "sortField", "orden", "sortDirection", "asc", "limit", 2));
        item.setDisplayTemplateId(adt);
        assertThat(service.renderWidget(item, site, homePage, List.of(homePage), "/public/clinica", false))
                .isEqualTo("AB|3");
    }

    @Test
    void objectListAndDetailSupportFriendlyLookupBySlugField() {
        ObjectDataAPI api = legacyObjectApiMock();
        PageWidgetRenderService service = new PageWidgetRenderService(
                catalog, displayTemplateService, engine, contentRepository, new NavigationTreeService(null), api);
        UUID entryId = UUID.randomUUID();
        List<Map<String, Object>> fields = List.of(
                Map.of("name", "nombre", "label", "Nombre", "type", "text"),
                Map.of("name", "slug", "label", "Slug", "type", "text"),
                Map.of("name", "precio", "label", "Precio", "type", "number"));
        ObjectDataAPI.ObjectSummary summary = new ObjectDataAPI.ObjectSummary(
                "producto", "Producto", "Productos", "obj_12345678_producto", fields);
        Map<String, Object> row = Map.of("id", entryId, "nombre", "Torta Red Velvet", "slug", "torta-red-velvet", "precio", 85000);
        when(api.findPublishedObject("producto")).thenReturn(Optional.of(summary));
        when(api.listEntries("producto")).thenReturn(List.of(row));
        when(api.findFirstByField("producto", "slug", "torta-red-velvet")).thenReturn(Optional.of(row));
        when(displayTemplateService.resolveTemplateBody(any(), any(), any(), any())).thenReturn(Optional.empty());

        // 1. object-list builds ?slug=torta-red-velvet instead of ?entryId=
        PageLayoutDto.LayoutItemDto listItem = objectWidget("object-list", Map.of(
                "objectCode", "producto",
                "detailPageUrl", "/public/clinica/producto",
                "detailLookupField", "slug"));
        String listHtml = service.renderWidget(listItem, site, homePage, List.of(homePage), "/public/clinica", false);
        assertThat(listHtml).contains("/public/clinica/producto?slug=torta-red-velvet");

        // 2. object-detail resolves by ?slug=torta-red-velvet and wires actionWorkflowEmbedUrl with resolved entry UUID
        org.springframework.mock.web.MockHttpServletRequest req = new org.springframework.mock.web.MockHttpServletRequest();
        req.setParameter("slug", "torta-red-velvet");
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
                new org.springframework.web.context.request.ServletRequestAttributes(req));
        try {
            PageLayoutDto.LayoutItemDto detailItem = objectWidget("object-detail", Map.of(
                    "objectCode", "producto",
                    "lookupField", "slug",
                    "actionWorkflowSlug", "editar-producto"));
            String detailHtml = service.renderWidget(detailItem, site, homePage, List.of(homePage), "/public/clinica", false);
            assertThat(detailHtml)
                    .contains("Torta Red Velvet")
                    .contains("/w/editar-producto/embed?objectCode=producto&amp;entryId=" + entryId);
        } finally {
            org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    void adtTemplateEngineFormatsNumbersAndCurrency() {
        Map<String, Object> ctx = Map.of(
                "site", Map.of("locale", "es-CO"),
                "precio", 45000,
                "peso", new java.math.BigDecimal("1250.5"),
                "texto", "Cotizar"
        );
        assertThat(engine.render("{{formatNumber precio}} | {{formatNumber peso 2}} | {{formatCurrency precio}} | {{formatCurrency peso \"USD\" 2}} | {{formatCurrency texto}}", ctx))
                .isEqualTo("45.000 | 1.250,50 | $45.000 | USD 1.250,50 | Cotizar");
    }

    @Test
    void workflowEmbedForwardsConfiguredPrefillParamsOnly() {
        org.springframework.mock.web.MockHttpServletRequest req = new org.springframework.mock.web.MockHttpServletRequest();
        req.setParameter("marca", "kiosco");
        req.setParameter("estado", "aprobado");
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
                new org.springframework.web.context.request.ServletRequestAttributes(req));
        try {
            when(displayTemplateService.resolveTemplateBody(any(), any(), any(), any())).thenReturn(Optional.empty());
            PageLayoutDto.LayoutItemDto wfItem = new PageLayoutDto.LayoutItemDto();
            wfItem.setType("widget");
            wfItem.setWidgetCode("workflow-embed");
            wfItem.setConfig(Map.of("workflowSlug", "hacer-pedido", "prefillParams", "marca"));
            String html = renderService.renderWidget(wfItem, site, homePage, List.of(homePage), "/public/clinica", false);
            assertThat(html)
                    .contains("/w/hacer-pedido/embed?marca=kiosco")
                    .doesNotContain("estado=aprobado");
        } finally {
            org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
        }
    }
}
