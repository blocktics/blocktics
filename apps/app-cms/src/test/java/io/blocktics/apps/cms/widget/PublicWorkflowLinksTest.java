package io.blocktics.apps.cms.widget;

import io.blocktics.apps.cms.widget.provider.WorkflowWidgetProvider;
import io.blocktics.platform.api.PublicSiteSession;
import io.blocktics.platform.widget.PageWidgetRenderContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PublicWorkflowLinksTest {

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    private MockHttpServletRequest bindRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/public/kiosco/pedido");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        return request;
    }

    @Test
    void withoutWebRequestLeavesUrlUntouched() {
        assertThat(PublicWorkflowLinks.withSiteInstance("/w/x/embed", UUID.randomUUID())).isEqualTo("/w/x/embed");
    }

    @Test
    void registersSiteInstanceInSessionAndAppendsHint() {
        MockHttpServletRequest request = bindRequest();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();

        assertThat(PublicWorkflowLinks.withSiteInstance("/w/x/embed", a)).isEqualTo("/w/x/embed?instance=" + a);
        assertThat(PublicWorkflowLinks.withSiteInstance("/w/x/embed?objectCode=p", b)).isEqualTo("/w/x/embed?objectCode=p&instance=" + b);
        PublicWorkflowLinks.remember(a);

        Object ids = request.getSession().getAttribute(PublicSiteSession.SESSION_PUBLIC_INSTANCE_IDS);
        assertThat(ids).isEqualTo(List.of(b.toString(), a.toString()));
    }

    @Test
    void keepsAtMostTheConfiguredNumberOfInstances() {
        MockHttpServletRequest request = bindRequest();
        for (int i = 0; i < PublicSiteSession.MAX_REMEMBERED_INSTANCES + 5; i++) {
            PublicWorkflowLinks.remember(UUID.randomUUID());
        }
        assertThat((List<?>) request.getSession().getAttribute(PublicSiteSession.SESSION_PUBLIC_INSTANCE_IDS))
                .hasSize(PublicSiteSession.MAX_REMEMBERED_INSTANCES);
    }

    @Test
    void workflowEmbedWidgetUsesRenderedSiteInstance() {
        MockHttpServletRequest request = bindRequest();
        UUID siteInstance = UUID.randomUUID();
        UUID siteId = UUID.randomUUID();
        PageWidgetRenderContext rc = new PageWidgetRenderContext(siteInstance, siteId, "kiosco",
                "Kiosco", "", UUID.randomUUID(), "pedido", "Pedido", "", "/public/kiosco", false,
                Map.of("workflowSlug", "hacer-pedido"), Map.of());

        Map<String, Object> ctx = new HashMap<>();
        new WorkflowWidgetProvider().enrichContext("workflow-embed", rc, ctx);

        // El sitio que se muestra viaja con el flujo para que el pedido quede en él
        assertThat(ctx.get("workflowEmbedUrl")).isEqualTo("/w/hacer-pedido/embed?instance=" + siteInstance + "&site=" + siteId);
        assertThat(request.getSession().getAttribute(PublicSiteSession.SESSION_PUBLIC_INSTANCE_IDS))
                .isEqualTo(List.of(siteInstance.toString()));
    }
}
