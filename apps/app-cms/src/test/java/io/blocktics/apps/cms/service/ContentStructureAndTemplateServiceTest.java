package io.blocktics.apps.cms.service;

import io.blocktics.apps.cms.domain.Content;
import io.blocktics.apps.cms.domain.ContentStructure;
import io.blocktics.apps.cms.domain.ContentTemplate;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.repository.ContentStructureRepository;
import io.blocktics.apps.cms.repository.ContentTemplateRepository;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.apps.cms.widget.AdtTemplateEngine;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ContentStructureAndTemplateServiceTest {

    @Mock private ContentStructureRepository structureRepository;
    @Mock private ContentTemplateRepository templateRepository;
    @Mock private ContentRepository contentRepository;
    @Mock private SiteRepository siteRepository;
    @Mock private PlatformAPI platformAPI;

    private ContentStructureService structureService;
    private ContentTemplateService templateService;
    private ContentRenderService renderService;

    private final UUID instanceId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        lenient().when(platformAPI.currentTenant()).thenReturn(new TenantContext(instanceId, "default", null));
        structureService = new ContentStructureService(
            structureRepository, templateRepository, contentRepository, siteRepository, platformAPI
        );
        templateService = new ContentTemplateService(
            templateRepository, structureRepository, contentRepository, siteRepository, platformAPI
        );
        renderService = new ContentRenderService(templateService, structureService, new AdtTemplateEngine());
    }

    @Test
    void parseAndValidateFields_acceptsAllSupportedTypesIncludingRepeatable() {
        String json = """
            [
              {"name": "titulo", "label": "Título", "type": "text", "required": true},
              {"name": "resumen", "label": "Resumen", "type": "textarea", "required": false},
              {"name": "cuerpo", "label": "Cuerpo HTML", "type": "richtext", "required": false},
              {"name": "precio", "label": "Precio", "type": "number", "required": true},
              {"name": "fecha", "label": "Fecha", "type": "date", "required": false},
              {"name": "destacado", "label": "Destacado", "type": "boolean", "required": false},
              {"name": "categoria", "label": "Categoría", "type": "select", "required": true, "options": ["A", "B"]},
              {"name": "portada", "label": "Portada", "type": "image", "required": false},
              {"name": "items", "label": "Ítems", "type": "repeatable", "required": false,
               "fields": [
                 {"name": "nombre", "label": "Nombre", "type": "text", "required": true}
               ]}
            ]
            """;

        List<Map<String, Object>> fields = structureService.parseAndValidateFields(json);
        assertThat(fields).hasSize(9);
        assertThat(fields.get(8).get("type")).isEqualTo("repeatable");
    }

    @Test
    void parseAndValidateFields_rejectsNestedRepeatableAndDuplicateNames() {
        String nestedRepeatable = """
            [{"name": "g1", "label": "G1", "type": "repeatable",
              "fields": [{"name": "g2", "label": "G2", "type": "repeatable", "fields": [{"name": "a", "label": "A", "type": "text"}]}]}]
            """;
        assertThatThrownBy(() -> structureService.parseAndValidateFields(nestedRepeatable))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("anidados");

        String duplicateNames = """
            [{"name": "titulo", "label": "T1", "type": "text"}, {"name": "titulo", "label": "T2", "type": "text"}]
            """;
        assertThatThrownBy(() -> structureService.parseAndValidateFields(duplicateNames))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("duplicado");
    }

    @Test
    void deleteStructure_blockedWhenTemplatesExist() {
        UUID structureId = UUID.randomUUID();
        ContentStructure structure = new ContentStructure();
        ReflectionTestUtils.setField(structure, "id", structureId);
        structure.setInstanceId(instanceId);
        structure.setCode("noticia");

        when(structureRepository.findByIdAndInstanceId(structureId, instanceId)).thenReturn(Optional.of(structure));
        when(templateRepository.countByStructureIdAndInstanceId(structureId, instanceId)).thenReturn(2L);

        assertThatThrownBy(() -> structureService.delete(structureId))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("plantilla(s) asociada(s)");
    }

    @Test
    void createTemplate_requiresSingleValidStructure() {
        ContentTemplate missingStructure = new ContentTemplate();
        missingStructure.setName("Sin estructura");
        missingStructure.setTemplateBody("<div>{{titulo}}</div>");

        assertThatThrownBy(() -> templateService.create(missingStructure))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("asociada a una estructura");
    }

    @Test
    void multipleTemplatesCanBelongToSameStructure_andRenderSameContentDifferently() {
        UUID structureId = UUID.randomUUID();
        UUID tplCardId = UUID.randomUUID();
        UUID tplHeroId = UUID.randomUUID();

        ContentTemplate tplCard = new ContentTemplate();
        ReflectionTestUtils.setField(tplCard, "id", tplCardId);
        tplCard.setInstanceId(instanceId);
        tplCard.setStructureId(structureId);
        tplCard.setIsActive(true);
        tplCard.setTemplateBody("<div class=\"card\"><h3>{{titulo}}</h3>{{#each tags_list}}<span>{{etiqueta}}</span>{{/each}}</div>");

        ContentTemplate tplHero = new ContentTemplate();
        ReflectionTestUtils.setField(tplHero, "id", tplHeroId);
        tplHero.setInstanceId(instanceId);
        tplHero.setStructureId(structureId);
        tplHero.setIsActive(true);
        tplHero.setTemplateBody("<section class=\"hero\"><h1>{{titulo}}</h1><div>{{{cuerpo}}}</div></section>");

        when(templateRepository.findByIdAndInstanceId(tplCardId, instanceId)).thenReturn(Optional.of(tplCard));
        when(templateRepository.findByIdAndInstanceId(tplHeroId, instanceId)).thenReturn(Optional.of(tplHero));

        Map<String, Object> data = Map.of(
            "titulo", "Lanzamiento <BlockTics>",
            "cuerpo", "<p>Texto <strong>HTML</strong></p>",
            "tags_list", List.of(Map.of("etiqueta", "CMS"), Map.of("etiqueta", "JSON"))
        );

        Content content = new Content();
        content.setInstanceId(instanceId);
        content.setStructureId(structureId);
        content.setTemplateId(tplCardId);
        content.setTitle("Lanzamiento");
        content.setData(data);

        String cardHtml = renderService.renderContent(content);
        assertThat(cardHtml).contains("<h3>Lanzamiento &lt;BlockTics&gt;</h3>");
        assertThat(cardHtml).contains("<span>CMS</span><span>JSON</span>");

        content.setTemplateId(tplHeroId);
        String heroHtml = renderService.renderContent(content);
        assertThat(heroHtml).contains("<h1>Lanzamiento &lt;BlockTics&gt;</h1>");
        assertThat(heroHtml).contains("<p>Texto <strong>HTML</strong></p>");
    }

    @Test
    void defaultBasicFields_hasRequiredTitleOptionalDescriptionAndRequiredHtml() {
        List<Map<String, Object>> fields = ContentStructureService.defaultBasicFields();
        assertThat(fields).hasSize(3);
        assertThat(fields.get(0)).containsEntry("name", "titulo").containsEntry("type", "text").containsEntry("required", true);
        assertThat(fields.get(1)).containsEntry("name", "descripcion").containsEntry("type", "textarea").containsEntry("required", false);
        assertThat(fields.get(2)).containsEntry("name", "contenido_html").containsEntry("type", "richtext").containsEntry("required", true);
    }
}
