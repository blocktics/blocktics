package io.blocktics.apps.cms.web;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PrivateAppIconTest {

    @Test
    void iconFollowsThePageSlug() {
        assertThat(CmsPageViewController.privateIcon("tablero")).isEqualTo("chart");
        assertThat(CmsPageViewController.privateIcon("pedidos")).isEqualTo("orders");
        assertThat(CmsPageViewController.privateIcon("productos")).isEqualTo("box");
        assertThat(CmsPageViewController.privateIcon("reportes-mensuales")).isEqualTo("report");
        assertThat(CmsPageViewController.privateIcon("ajustes")).isEqualTo("page");
        assertThat(CmsPageViewController.privateIcon(null)).isEqualTo("page");
    }
}
