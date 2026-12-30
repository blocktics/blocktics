package io.blocktics.apps.cms.web;

import io.blocktics.apps.cms.domain.Content;
import io.blocktics.apps.cms.domain.Page;
import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.repository.ContentRepository;
import io.blocktics.apps.cms.repository.PageRepository;
import io.blocktics.apps.cms.repository.SiteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.ui.Model;
import org.springframework.web.servlet.ModelAndView;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.assertj.core.api.InstanceOfAssertFactories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CmsPageViewControllerTest {

    @Mock
    private SiteRepository siteRepository;

    @Mock
    private PageRepository pageRepository;

    @Mock
    private ContentRepository contentRepository;

    private CmsPageViewController controller;

    private Site testSite;
    private Page testPage;
    private Content testContent;
    private UUID instanceId;
    private UUID siteId;
    private UUID pageId;

    @BeforeEach
    void setUp() {
        controller = new CmsPageViewController(siteRepository, pageRepository, contentRepository);

        instanceId = UUID.randomUUID();
        siteId = UUID.randomUUID();
        pageId = UUID.randomUUID();

        testSite = new Site();
        ReflectionTestUtils.setField(testSite, "id", siteId);
        testSite.setName("Test Site");
        testSite.setCode("testsite");
        testSite.setStatus(Site.SiteStatus.ACTIVE);
        testSite.setInstanceId(instanceId);

        testPage = new Page();
        ReflectionTestUtils.setField(testPage, "id", pageId);
        testPage.setTitle("Inicio");
        testPage.setSlug("inicio");
        testPage.setSiteId(siteId);
        testPage.setInstanceId(instanceId);
        testPage.setIsPublic(true);
        testPage.setIsPublished(true);
        testPage.setStatus(Page.PageStatus.PUBLISHED);

        testContent = new Content();
        ReflectionTestUtils.setField(testContent, "id", UUID.randomUUID());
        testContent.setTitle("Banner Principal");
        testContent.setSlug("banner-principal");
        testContent.setBody("<div class='hero'>Prueba</div>");
        testContent.setStatus(Content.ContentStatus.PUBLISHED);
        testContent.setInstanceId(instanceId);
        testContent.setSiteId(siteId);
        testContent.setPage(testPage);
    }

    @Test
    void siteHome_resolvesInicioSlug_andLoadsContents() {
        when(siteRepository.findByDomain("testsite")).thenReturn(Optional.empty());
        when(siteRepository.findByCodeAndStatus("testsite", Site.SiteStatus.ACTIVE)).thenReturn(List.of(testSite));
        when(pageRepository.findBySiteIdAndInstanceIdAndSlug(siteId, instanceId, "inicio")).thenReturn(Optional.of(testPage));
        when(contentRepository.findByPageIdAndStatusAndArchivedFalseOrderByOrderIndexAsc(pageId, Content.ContentStatus.PUBLISHED))
            .thenReturn(List.of(testContent));
        when(pageRepository.findBySiteIdAndInstanceIdAndIsPublishedAndIsPublic(siteId, instanceId, true, true)).thenReturn(List.of(testPage));

        Model model = new ExtendedModelMap();
        ModelAndView mav = controller.siteHome("testsite", model);

        assertThat(mav.getViewName()).isEqualTo("cms/page-view");
        assertThat(mav.getModel().get("page")).isEqualTo(testPage);
        assertThat(mav.getModel().get("contents")).asInstanceOf(InstanceOfAssertFactories.LIST).containsExactly(testContent);
        assertThat(mav.getModel().get("site")).isEqualTo(testSite);
        assertThat(mav.getModel().get("sitePages")).asInstanceOf(InstanceOfAssertFactories.LIST).containsExactly(testPage);
        assertThat(mav.getModel().get("hasLayoutZones")).isEqualTo(false);
    }

    @Test
    void viewPage_withPageSlug_rendersPageAndContents() {
        when(siteRepository.findByDomain("testsite")).thenReturn(Optional.empty());
        when(siteRepository.findByCodeAndStatus("testsite", Site.SiteStatus.ACTIVE)).thenReturn(List.of(testSite));
        when(pageRepository.findBySiteIdAndInstanceIdAndSlug(siteId, instanceId, "inicio")).thenReturn(Optional.of(testPage));
        when(contentRepository.findByPageIdAndStatusAndArchivedFalseOrderByOrderIndexAsc(pageId, Content.ContentStatus.PUBLISHED))
            .thenReturn(List.of(testContent));
        when(pageRepository.findBySiteIdAndInstanceIdAndIsPublishedAndIsPublic(siteId, instanceId, true, true)).thenReturn(List.of(testPage));

        Model model = new ExtendedModelMap();
        ModelAndView mav = controller.viewPage("testsite", "inicio", model);

        assertThat(mav.getViewName()).isEqualTo("cms/page-view");
        assertThat(mav.getModel().get("page")).isEqualTo(testPage);
        assertThat(mav.getModel().get("contents")).asInstanceOf(InstanceOfAssertFactories.LIST).containsExactly(testContent);
        assertThat(mav.getModel().get("hasLayoutZones")).isEqualTo(false);
    }

    @Test
    void viewPage_withZoneLayout_rendersZoneContents() {
        UUID heroId = testContent.getId();
        UUID mainId = UUID.randomUUID();

        Content mainContent = new Content();
        ReflectionTestUtils.setField(mainContent, "id", mainId);
        mainContent.setTitle("Artículo Principal");
        mainContent.setStatus(Content.ContentStatus.PUBLISHED);
        mainContent.setBody("<p>Cuerpo principal</p>");

        String layoutJson = "{\"template\":\"standard\",\"zones\":{\"hero\":[{\"id\":\"" + heroId + "\",\"type\":\"content\"}],\"main\":[{\"id\":\"" + mainId + "\",\"type\":\"content\"}],\"sidebar\":[],\"footer\":[]}}";
        testPage.setLayoutData(layoutJson);

        when(siteRepository.findByDomain("testsite")).thenReturn(Optional.empty());
        when(siteRepository.findByCodeAndStatus("testsite", Site.SiteStatus.ACTIVE)).thenReturn(List.of(testSite));
        when(pageRepository.findBySiteIdAndInstanceIdAndSlug(siteId, instanceId, "inicio")).thenReturn(Optional.of(testPage));
        when(contentRepository.findBySiteIdAndInstanceIdAndIdInAndArchivedFalse(eq(siteId), eq(instanceId), any())).thenReturn(List.of(testContent, mainContent));
        when(contentRepository.findByPageIdAndStatusAndArchivedFalseOrderByOrderIndexAsc(pageId, Content.ContentStatus.PUBLISHED))
            .thenReturn(List.of(testContent));
        when(pageRepository.findBySiteIdAndInstanceIdAndIsPublishedAndIsPublic(siteId, instanceId, true, true)).thenReturn(List.of(testPage));

        Model model = new ExtendedModelMap();
        ModelAndView mav = controller.viewPage("testsite", "inicio", model);

        assertThat(mav.getViewName()).isEqualTo("cms/page-view");
        assertThat(mav.getModel().get("hasLayoutZones")).isEqualTo(true);
        assertThat(mav.getModel().get("heroContents")).asInstanceOf(InstanceOfAssertFactories.LIST).containsExactly(testContent);
        assertThat(mav.getModel().get("mainContents")).asInstanceOf(InstanceOfAssertFactories.LIST).containsExactly(mainContent);
        assertThat(mav.getModel().get("sidebarContents")).asInstanceOf(InstanceOfAssertFactories.LIST).isEmpty();
    }

    @Test
    void viewPage_whenPageNotFound_checksStandaloneContent() {
        when(siteRepository.findByDomain("testsite")).thenReturn(Optional.empty());
        when(siteRepository.findByCodeAndStatus("testsite", Site.SiteStatus.ACTIVE)).thenReturn(List.of(testSite));
        when(pageRepository.findBySiteIdAndInstanceIdAndSlug(siteId, instanceId, "banner-standalone")).thenReturn(Optional.empty());

        Content standalone = new Content();
        ReflectionTestUtils.setField(standalone, "id", UUID.randomUUID());
        standalone.setTitle("Standalone Banner");
        standalone.setSlug("banner-standalone");
        standalone.setStatus(Content.ContentStatus.PUBLISHED);
        standalone.setBody("Standalone Body");

        when(contentRepository.findBySiteIdAndInstanceIdAndSlugAndArchivedFalse(siteId, instanceId, "banner-standalone"))
            .thenReturn(Optional.of(standalone));
        when(pageRepository.findBySiteIdAndInstanceIdAndIsPublishedAndIsPublic(siteId, instanceId, true, true)).thenReturn(List.of(testPage));

        Model model = new ExtendedModelMap();
        ModelAndView mav = controller.viewPage("testsite", "banner-standalone", model);

        assertThat(mav.getViewName()).isEqualTo("cms/page-view");
        Page virtualPage = (Page) mav.getModel().get("page");
        assertThat(virtualPage.getTitle()).isEqualTo("Standalone Banner");
        assertThat(mav.getModel().get("contents")).asInstanceOf(InstanceOfAssertFactories.LIST).containsExactly(standalone);
    }

    @Test
    void viewPage_notFound_returns404() {
        when(siteRepository.findByDomain("testsite")).thenReturn(Optional.empty());
        when(siteRepository.findByCodeAndStatus("testsite", Site.SiteStatus.ACTIVE)).thenReturn(List.of(testSite));
        when(pageRepository.findBySiteIdAndInstanceIdAndSlug(siteId, instanceId, "nonexistent")).thenReturn(Optional.empty());
        when(contentRepository.findBySiteIdAndInstanceIdAndSlugAndArchivedFalse(siteId, instanceId, "nonexistent")).thenReturn(Optional.empty());

        Model model = new ExtendedModelMap();
        ModelAndView mav = controller.viewPage("testsite", "nonexistent", model);

        assertThat(mav.getViewName()).isEqualTo("cms/page-not-found");
    }

    @Test
    void viewPage_whenAuthenticated_enablesEditModeAndLoadsAvailableContents() {
        org.springframework.security.core.Authentication auth =
            new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                "admin@test.com", "pass",
                java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN")));
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(auth);

        Content draftGlobalContent = new Content();
        ReflectionTestUtils.setField(draftGlobalContent, "id", UUID.randomUUID());
        draftGlobalContent.setTitle("Aviso Global Borrador");
        draftGlobalContent.setStatus(Content.ContentStatus.DRAFT);
        draftGlobalContent.setInstanceId(instanceId);
        draftGlobalContent.setSiteId(null);

        var platformAPI = org.mockito.Mockito.mock(io.blocktics.platform.api.PlatformAPI.class);
        when(platformAPI.currentTenant()).thenReturn(new io.blocktics.platform.api.TenantContext(instanceId, "test", null));
        controller.setPlatformAPI(platformAPI);

        try {
            when(siteRepository.findByDomain("testsite")).thenReturn(Optional.empty());
            when(siteRepository.findByCodeAndStatus("testsite", Site.SiteStatus.ACTIVE)).thenReturn(List.of(testSite));
            when(pageRepository.findBySiteIdAndInstanceIdAndSlug(siteId, instanceId, "inicio")).thenReturn(Optional.of(testPage));
            when(pageRepository.findBySiteIdAndInstanceIdAndIsPublished(siteId, instanceId, true)).thenReturn(List.of(testPage));
            when(contentRepository.findForSiteIncludingGlobal(siteId, instanceId))
                .thenReturn(List.of(testContent, draftGlobalContent));

            Model model = new ExtendedModelMap();
            ModelAndView mav = controller.viewPage("testsite", "inicio", true, model);

            assertThat(mav.getModel().get("canEdit")).isEqualTo(true);
            assertThat(mav.getModel().get("initialEditMode")).isEqualTo(true);
            assertThat(mav.getModel().get("availableContents")).asInstanceOf(InstanceOfAssertFactories.LIST).containsExactly(testContent, draftGlobalContent);
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    @Test
    void viewPage_whenAnonymous_disablesEditMode() {
        org.springframework.security.core.Authentication anon =
            new org.springframework.security.authentication.AnonymousAuthenticationToken("key", "anonymousUser",
                java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ANONYMOUS")));
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(anon);

        try {
            when(siteRepository.findByDomain("testsite")).thenReturn(Optional.empty());
            when(siteRepository.findByCodeAndStatus("testsite", Site.SiteStatus.ACTIVE)).thenReturn(List.of(testSite));
            when(pageRepository.findBySiteIdAndInstanceIdAndSlug(siteId, instanceId, "inicio")).thenReturn(Optional.of(testPage));
            when(pageRepository.findBySiteIdAndInstanceIdAndIsPublishedAndIsPublic(siteId, instanceId, true, true)).thenReturn(List.of(testPage));

            Model model = new ExtendedModelMap();
            ModelAndView mav = controller.viewPage("testsite", "inicio", true, model);

            assertThat(mav.getModel().get("canEdit")).isEqualTo(false);
            assertThat(mav.getModel().get("initialEditMode")).isEqualTo(false);
            assertThat(mav.getModel().get("availableContents")).asInstanceOf(InstanceOfAssertFactories.LIST).isEmpty();
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    @Test
    void viewPage_privatePage_whenAnonymous_redirectsToLogin() {
        testPage.setIsPublic(false);

        org.springframework.security.core.Authentication anon =
            new org.springframework.security.authentication.AnonymousAuthenticationToken("key", "anonymousUser",
                java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ANONYMOUS")));
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(anon);

        try {
            when(siteRepository.findByDomain("testsite")).thenReturn(Optional.empty());
            when(siteRepository.findByCodeAndStatus("testsite", Site.SiteStatus.ACTIVE)).thenReturn(List.of(testSite));
            when(pageRepository.findBySiteIdAndInstanceIdAndSlug(siteId, instanceId, "privada")).thenReturn(Optional.of(testPage));

            Model model = new ExtendedModelMap();
            ModelAndView mav = controller.viewPage("testsite", "privada", model);

            assertThat(mav.getViewName()).isEqualTo("redirect:/login");
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    @Test
    void viewPage_privatePage_whenAuthenticated_rendersPageWithPrivateBadge() {
        testPage.setIsPublic(false);

        org.springframework.security.core.Authentication auth =
            new org.springframework.security.authentication.UsernamePasswordAuthenticationToken("user@test.com", "pass", java.util.List.of());
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(auth);

        try {
            when(siteRepository.findByDomain("testsite")).thenReturn(Optional.empty());
            when(siteRepository.findByCodeAndStatus("testsite", Site.SiteStatus.ACTIVE)).thenReturn(List.of(testSite));
            when(pageRepository.findBySiteIdAndInstanceIdAndSlug(siteId, instanceId, "privada")).thenReturn(Optional.of(testPage));
            when(pageRepository.findBySiteIdAndInstanceIdAndIsPublished(siteId, instanceId, true)).thenReturn(List.of(testPage));

            Model model = new ExtendedModelMap();
            ModelAndView mav = controller.viewPage("testsite", "privada", model);

            assertThat(mav.getViewName()).isEqualTo("cms/page-view");
            assertThat(mav.getModel().get("isPrivatePage")).isEqualTo(true);
            assertThat(mav.getModel().get("isAuthenticated")).isEqualTo(true);
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    @Test
    void publicViewPage_publicPage_rendersWithPublicBasePath() {
        when(siteRepository.findByDomain("testsite")).thenReturn(Optional.empty());
        when(siteRepository.findByCodeAndStatus("testsite", Site.SiteStatus.ACTIVE)).thenReturn(List.of(testSite));
        when(pageRepository.findBySiteIdAndInstanceIdAndSlug(siteId, instanceId, "inicio")).thenReturn(Optional.of(testPage));
        when(contentRepository.findByPageIdAndStatusAndArchivedFalseOrderByOrderIndexAsc(pageId, Content.ContentStatus.PUBLISHED))
            .thenReturn(List.of(testContent));
        when(pageRepository.findBySiteIdAndInstanceIdAndIsPublishedAndIsPublic(siteId, instanceId, true, true))
            .thenReturn(List.of(testPage));

        Model model = new ExtendedModelMap();
        ModelAndView mav = controller.publicViewPage("testsite", "inicio", false, model);

        assertThat(mav.getViewName()).isEqualTo("cms/page-view");
        assertThat(mav.getModel().get("pageBasePath")).isEqualTo("/public/testsite");
        assertThat(mav.getModel().get("isPrivatePage")).isEqualTo(false);
    }

    @Test
    void publicViewPage_privatePage_returns404() {
        testPage.setIsPublic(false);
        when(siteRepository.findByDomain("testsite")).thenReturn(Optional.empty());
        when(siteRepository.findByCodeAndStatus("testsite", Site.SiteStatus.ACTIVE)).thenReturn(List.of(testSite));
        when(pageRepository.findBySiteIdAndInstanceIdAndSlug(siteId, instanceId, "privada")).thenReturn(Optional.of(testPage));

        Model model = new ExtendedModelMap();
        ModelAndView mav = controller.publicViewPage("testsite", "privada", false, model);

        assertThat(mav.getViewName()).isEqualTo("cms/page-not-found");
    }

    @Test
    void privateViewPage_whenAnonymous_redirectsToLogin() {
        Model model = new ExtendedModelMap();
        ModelAndView mav = controller.privateViewPage("testsite", "privada", false, model);

        assertThat(mav.getViewName()).isEqualTo("redirect:/login");
    }

    @Test
    void privateViewPage_whenAuthenticated_rendersPrivatePageWithPrivateBasePath() {
        testPage.setIsPublic(false);

        org.springframework.security.core.Authentication auth =
            new org.springframework.security.authentication.UsernamePasswordAuthenticationToken("user@test.com", "pass", java.util.List.of());
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(auth);

        try {
            when(siteRepository.findByDomain("testsite")).thenReturn(Optional.empty());
            when(siteRepository.findByCodeAndStatus("testsite", Site.SiteStatus.ACTIVE)).thenReturn(List.of(testSite));
            when(pageRepository.findBySiteIdAndInstanceIdAndSlug(siteId, instanceId, "privada")).thenReturn(Optional.of(testPage));
            when(pageRepository.findBySiteIdAndInstanceIdAndIsPublishedAndIsPublic(siteId, instanceId, true, false))
                .thenReturn(List.of(testPage));

            Model model = new ExtendedModelMap();
            ModelAndView mav = controller.privateViewPage("testsite", "privada", false, model);

            assertThat(mav.getViewName()).isEqualTo("cms/page-view");
            assertThat(mav.getModel().get("pageBasePath")).isEqualTo("/private/testsite");
            assertThat(mav.getModel().get("isPrivatePage")).isEqualTo(true);
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    @Test
    void privateViewPage_publicPage_returns404() {
        testPage.setIsPublic(true);

        org.springframework.security.core.Authentication auth =
            new org.springframework.security.authentication.UsernamePasswordAuthenticationToken("user@test.com", "pass", java.util.List.of());
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(auth);

        try {
            when(siteRepository.findByDomain("testsite")).thenReturn(Optional.empty());
            when(siteRepository.findByCodeAndStatus("testsite", Site.SiteStatus.ACTIVE)).thenReturn(List.of(testSite));
            when(pageRepository.findBySiteIdAndInstanceIdAndSlug(siteId, instanceId, "inicio")).thenReturn(Optional.of(testPage));

            Model model = new ExtendedModelMap();
            ModelAndView mav = controller.privateViewPage("testsite", "inicio", false, model);

            assertThat(mav.getViewName()).isEqualTo("cms/page-not-found");
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void viewPage_withSectionsV2Layout_rendersDynamicSections() {
        UUID heroId = testContent.getId();
        String sectionsJson = """
                {
                  "template": "sections-v2",
                  "sections": [
                    {
                      "id": "sec-1",
                      "name": "Banda Hero",
                      "width": "full",
                      "contentWidth": "boxed",
                      "columns": "100",
                      "cardChrome": "transparent",
                      "background": {
                        "type": "gradient",
                        "gradientFrom": "#4f46e5",
                        "gradientVia": "#7c3aed",
                        "gradientTo": "#06b6d4",
                        "textTone": "light"
                      },
                      "slots": [
                        [ { "id": "%s", "type": "content" } ]
                      ]
                    }
                  ]
                }
                """.formatted(heroId);
        testPage.setLayoutData(sectionsJson);

        when(siteRepository.findByDomain("testsite")).thenReturn(Optional.empty());
        when(siteRepository.findByCodeAndStatus("testsite", Site.SiteStatus.ACTIVE)).thenReturn(List.of(testSite));
        when(pageRepository.findBySiteIdAndInstanceIdAndSlug(siteId, instanceId, "inicio")).thenReturn(Optional.of(testPage));
        when(contentRepository.findBySiteIdAndInstanceIdAndIdInAndArchivedFalse(eq(siteId), eq(instanceId), any()))
                .thenReturn(List.of(testContent));
        when(contentRepository.findByPageIdAndStatusAndArchivedFalseOrderByOrderIndexAsc(pageId, Content.ContentStatus.PUBLISHED))
                .thenReturn(List.of(testContent));
        when(pageRepository.findBySiteIdAndInstanceIdAndIsPublishedAndIsPublic(siteId, instanceId, true, true))
                .thenReturn(List.of(testPage));

        Model model = new ExtendedModelMap();
        ModelAndView mav = controller.viewPage("testsite", "inicio", model);

        assertThat(mav.getViewName()).isEqualTo("cms/page-view");
        assertThat(mav.getModel().get("hasLayoutZones")).isEqualTo(true);
        assertThat(mav.getModel().get("hasAnySectionContent")).isEqualTo(true);

        List<CmsPageViewController.RenderedSection> sections =
                (List<CmsPageViewController.RenderedSection>) mav.getModel().get("renderedSections");
        assertThat(sections).hasSize(1);
        assertThat(sections.get(0).config().isFullWidth()).isTrue();
        assertThat(sections.get(0).config().getCardChrome()).isEqualTo("transparent");
        assertThat(sections.get(0).slots()).hasSize(1);
        assertThat(sections.get(0).slots().get(0).blocks()).hasSize(1);
        assertThat(sections.get(0).slots().get(0).blocks().get(0).content()).isEqualTo(testContent);
    }

    @Test
    void viewPage_withColumnRows_rendersEachRowWithItsColumns() {
        testPage.setLayoutData("""
                {"template":"sections-v2","sections":[{"id":"sec-1","columns":"50-50","slots":[[],[]],
                  "rows":[[],[{"columns":"100","slots":[[]]},{"columns":"50-50","slots":[[],[{"id":"%s","type":"content"}]]}]]}]}
                """.formatted(testContent.getId()));

        when(siteRepository.findByDomain("testsite")).thenReturn(Optional.empty());
        when(siteRepository.findByCodeAndStatus("testsite", Site.SiteStatus.ACTIVE)).thenReturn(List.of(testSite));
        when(pageRepository.findBySiteIdAndInstanceIdAndSlug(siteId, instanceId, "inicio")).thenReturn(Optional.of(testPage));
        when(contentRepository.findBySiteIdAndInstanceIdAndIdInAndArchivedFalse(eq(siteId), eq(instanceId), any()))
                .thenReturn(List.of(testContent));
        when(contentRepository.findByPageIdAndStatusAndArchivedFalseOrderByOrderIndexAsc(pageId, Content.ContentStatus.PUBLISHED))
                .thenReturn(List.of());
        when(pageRepository.findBySiteIdAndInstanceIdAndIsPublishedAndIsPublic(siteId, instanceId, true, true))
                .thenReturn(List.of(testPage));

        ModelAndView mav = controller.viewPage("testsite", "inicio", new ExtendedModelMap());

        List<CmsPageViewController.RenderedSection> sections =
                (List<CmsPageViewController.RenderedSection>) mav.getModel().get("renderedSections");
        assertThat(sections).hasSize(1);
        assertThat(sections.getFirst().isEmpty()).isFalse();
        assertThat(sections.getFirst().slots().get(0).rows()).isEmpty();
        List<CmsPageViewController.RenderedRow> rows = sections.getFirst().slots().get(1).rows();
        assertThat(rows).extracting(r -> r.slots().size()).containsExactly(1, 2);
        assertThat(rows.get(1).slots().get(1).blocks().getFirst().content()).isEqualTo(testContent);
    }

    @Test
    void publicRootRedirect_redirectsToHome() {
        ModelAndView mav = controller.publicRootRedirect();

        assertThat(mav.getViewName()).isEqualTo("redirect:/");
    }

    // ── RULE-CONTENT-007: fechas de visibilidad ─────────────────────────────

    private static final java.time.LocalDate TODAY = io.blocktics.apps.cms.domain.VisibilityWindow.today();

    private List<CmsPageViewController.RenderedSection> sectionsSeen(String layoutJson) {
        testPage.setLayoutData(layoutJson);
        when(siteRepository.findByCodeAndStatus("testsite", Site.SiteStatus.ACTIVE)).thenReturn(List.of(testSite));
        when(pageRepository.findBySiteIdAndInstanceIdAndSlug(siteId, instanceId, "inicio")).thenReturn(Optional.of(testPage));
        org.mockito.Mockito.lenient().when(contentRepository.findBySiteIdAndInstanceIdAndIdInAndArchivedFalse(eq(siteId), eq(instanceId), any()))
            .thenReturn(List.of(testContent));
        ModelAndView mav = controller.viewPage("testsite", "inicio", new ExtendedModelMap());
        @SuppressWarnings("unchecked")
        var sections = (List<CmsPageViewController.RenderedSection>) mav.getModel().get("renderedSections");
        return sections;
    }

    private String sectionWith(String window) {
        return "{\"sections\":[{\"id\":\"temporada\"" + window + ",\"slots\":[[{\"type\":\"content\",\"id\":\"" + testContent.getId() + "\"}]]}]}";
    }

    private void asEditor(Runnable check) {
        var platformAPI = org.mockito.Mockito.mock(io.blocktics.platform.api.PlatformAPI.class);
        when(platformAPI.currentTenant()).thenReturn(new io.blocktics.platform.api.TenantContext(instanceId, "test", null));
        controller.setPlatformAPI(platformAPI);
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
            new org.springframework.security.authentication.UsernamePasswordAuthenticationToken("admin", null,
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN"))));
        try {
            check.run();
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    @Test
    void visitor_seesContentOnlyInsideItsDates() {
        testContent.applyVisibility(new io.blocktics.apps.cms.domain.VisibilityWindow(TODAY, TODAY, false));
        assertThat(sectionsSeen(sectionWith(""))).hasSize(1);

        testContent.applyVisibility(new io.blocktics.apps.cms.domain.VisibilityWindow(null, TODAY.minusDays(1), false));
        assertThat(sectionsSeen(sectionWith(""))).as("sin franja vacía").isEmpty();
    }

    @Test
    void visitor_doesNotSeeSectionOutsideItsDates() {
        assertThat(sectionsSeen(sectionWith(",\"visibleFrom\":\"" + TODAY.plusDays(1) + "\""))).isEmpty();
        assertThat(sectionsSeen(sectionWith(",\"visibleFrom\":\"" + TODAY + "\""))).hasSize(1);
        assertThat(sectionsSeen(sectionWith(",\"visibleFrom\":\"mal\""))).as("un dato malo no vacía la página").hasSize(1);
    }

    @Test
    void visitor_stillSeesDecorativeSectionWithoutBlocks() {
        assertThat(sectionsSeen("{\"sections\":[{\"id\":\"banda\",\"slots\":[[]]}]}")).hasSize(1);
    }

    @Test
    void editor_receivesHiddenSectionsMarked_soSavingKeepsThem() {
        asEditor(() -> {
            var section = sectionsSeen(sectionWith(",\"visibleUntil\":\"" + TODAY.minusDays(1) + "\"")).getFirst();
            assertThat(section.outOfWindow()).isTrue();
            assertThat(section.isEmpty()).isFalse();

            testContent.applyVisibility(new io.blocktics.apps.cms.domain.VisibilityWindow(TODAY.plusDays(5), null, false));
            assertThat(sectionsSeen(sectionWith("")).getFirst().outOfWindow()).as("todo su contenido está oculto").isTrue();
        });
    }

    @Test
    void standaloneContent_outsideItsDates_returns404() {
        testContent.applyVisibility(new io.blocktics.apps.cms.domain.VisibilityWindow(TODAY.plusDays(1), null, false));
        when(siteRepository.findByCodeAndStatus("testsite", Site.SiteStatus.ACTIVE)).thenReturn(List.of(testSite));
        when(pageRepository.findBySiteIdAndInstanceIdAndSlug(siteId, instanceId, "banner-principal")).thenReturn(Optional.empty());
        when(contentRepository.findBySiteIdAndInstanceIdAndSlugAndArchivedFalse(siteId, instanceId, "banner-principal"))
            .thenReturn(Optional.of(testContent));

        ModelAndView mav = controller.viewPage("testsite", "banner-principal", new ExtendedModelMap());
        assertThat(mav.getStatus()).isEqualTo(org.springframework.http.HttpStatus.NOT_FOUND);
    }
}
