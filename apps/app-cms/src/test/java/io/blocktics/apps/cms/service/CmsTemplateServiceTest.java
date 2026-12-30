package io.blocktics.apps.cms.service;

import io.blocktics.apps.cms.domain.CmsTemplate;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.dto.PageLayoutDto;
import io.blocktics.apps.cms.repository.CmsTemplateRepository;
import io.blocktics.apps.cms.repository.PageRepository;
import io.blocktics.apps.cms.repository.PageTypeRepository;
import io.blocktics.platform.api.PlatformAPI;
import io.blocktics.platform.api.TenantContext;
import io.blocktics.platform.api.UserContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CmsTemplateServiceTest {

    @Mock
    private CmsTemplateRepository templateRepository;

    @Mock
    private PageRepository pageRepository;

    @Mock
    private PageTypeRepository pageTypeRepository;

    @Mock
    private PlatformAPI platformAPI;

    private CmsTemplateService service;
    private UUID instanceId;
    private UUID userId;

    @BeforeEach
    void setUp() {
        service = new CmsTemplateService(templateRepository, pageRepository, pageTypeRepository, platformAPI);
        instanceId = UUID.randomUUID();
        userId = UUID.randomUUID();
        lenient().when(platformAPI.currentTenant()).thenReturn(new TenantContext(instanceId, "demo.local", instanceId));
        lenient().when(platformAPI.currentUser()).thenReturn(
            new UserContext(userId, "admin", "admin@demo.local", Set.of("SUPER_ADMIN"), instanceId, instanceId)
        );
    }

    @Test
    void validateAndFormatJson_convertsOldPageTemplateCodesToColumns() {
        String formatted = service.validateAndFormatJson(
            "{\"publicPages\":[{\"title\":\"Inicio\",\"pageTemplate\":\"portal-fluid\"},{\"title\":\"Otra\",\"pageTemplate\":\"propia\"}]}");

        assertThat(formatted).contains("\"columns\" : \"75-25\"", "\"contentWidth\" : \"full\"").doesNotContain("pageTemplate");
    }

    @Test
    void validateAndFormatJson_rejectsEmptySiteTemplate() {
        assertThatThrownBy(() -> service.validateAndFormatJson(
            "{\"locale\":\"es\",\"publicPages\":[],\"privatePages\":[]}"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("al menos una página");
    }

    @Test
    void validateAndFormatJson_rejectsMalformedJson() {
        assertThatThrownBy(() -> service.validateAndFormatJson("{bad-json"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("JSON inválido");
    }

    @Test
    void applySiteTemplate_createsPublicPrivateAndNestedChildPagesWithTheirColumns() {
        UUID siteId = UUID.randomUUID();
        UUID siteTplId = UUID.randomUUID();

        Site site = new Site();
        ReflectionTestUtils.setField(site, "id", siteId);
        site.setInstanceId(instanceId);
        site.setCode("mi-portal");

        CmsTemplate siteTpl = new CmsTemplate();
        ReflectionTestUtils.setField(siteTpl, "id", siteTplId);
        siteTpl.setInstanceId(instanceId);
        siteTpl.setType(CmsTemplate.TemplateType.SITE);
        siteTpl.setCode("corporate");
        siteTpl.setContent("""
            {
              "locale": "es",
              "publicPages": [
                {
                  "title": "Inicio",
                  "slug": "inicio",
                  "columns": "67-33",
                  "contentWidth": "wide",
                  "published": true,
                  "children": [
                    { "title": "Equipo", "slug": "equipo", "published": true }
                  ]
                }
              ],
              "privatePages": [
                { "title": "Intranet", "slug": "intranet", "published": false }
              ]
            }
            """);

        when(templateRepository.findByIdAndInstanceId(siteTplId, instanceId)).thenReturn(Optional.of(siteTpl));
        when(pageTypeRepository.findAvailableForInstance(instanceId)).thenReturn(List.of());
        when(pageRepository.save(any(Page.class))).thenAnswer(inv -> {
            Page p = inv.getArgument(0);
            if (p.getId() == null) ReflectionTestUtils.setField(p, "id", UUID.randomUUID());
            return p;
        });

        int created = service.applySiteTemplate(site, siteTplId);

        assertThat(created).isEqualTo(3);

        ArgumentCaptor<Page> captor = ArgumentCaptor.forClass(Page.class);
        verify(pageRepository, times(3)).save(captor.capture());
        List<Page> saved = captor.getAllValues();

        Page inicio = saved.get(0);
        assertThat(inicio.getSlug()).isEqualTo("inicio");
        assertThat(inicio.getIsPublic()).isTrue();
        assertThat(inicio.getStatus()).isEqualTo(Page.PageStatus.PUBLISHED);
        PageLayoutDto.LayoutSectionDto section = service.parsePageLayout(inicio.getLayoutData()).getSections().getFirst();
        assertThat(section.getColumns()).isEqualTo("67-33");
        assertThat(section.getContentWidth()).isEqualTo("wide");
        assertThat(section.getSlots()).hasSize(2);

        Page equipo = saved.get(1);
        assertThat(equipo.getSlug()).isEqualTo("equipo");
        assertThat(equipo.getIsPublic()).isTrue();
        assertThat(equipo.getParentPage()).isSameAs(inicio);

        Page intranet = saved.get(2);
        assertThat(intranet.getSlug()).isEqualTo("intranet");
        assertThat(intranet.getIsPublic()).isFalse();
        assertThat(intranet.getStatus()).isEqualTo(Page.PageStatus.DRAFT);
    }

    @Test
    void seedDefaultTemplates_createsTheThreeSiteTemplates() {
        when(templateRepository.existsByInstanceIdAndCode(eq(instanceId), any())).thenReturn(false);
        when(templateRepository.save(any(CmsTemplate.class))).thenAnswer(inv -> inv.getArgument(0));

        int created = service.seedDefaultTemplates();

        assertThat(created).isEqualTo(3);
        verify(templateRepository, times(3)).save(any(CmsTemplate.class));
    }
}
