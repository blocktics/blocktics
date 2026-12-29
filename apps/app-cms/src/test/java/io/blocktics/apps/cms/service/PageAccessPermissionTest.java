package io.blocktics.apps.cms.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PageAccessPermissionTest {

    @Test
    void acceptsPermissionNamesAndClearsBlanks() {
        assertThat(PageService.validAccessPermission(" Objects:Pedido:Read ")).isEqualTo("objects:pedido:read");
        assertThat(PageService.validAccessPermission("cms:pages")).isEqualTo("cms:pages");
        assertThat(PageService.validAccessPermission("  ")).isNull();
        assertThat(PageService.validAccessPermission(null)).isNull();
    }

    @Test
    void rejectsAnythingElse() {
        assertThatThrownBy(() -> PageService.validAccessPermission("pedidos")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PageService.validAccessPermission("objects:pedido read")).isInstanceOf(IllegalArgumentException.class);
    }
}
