package io.blocktics.objects.web;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ObjectAdminControllerBackTest {

    @Test
    void backOnlyReturnsToTheSameObjectList() {
        String list = "/admin/objects/pedido/entries";
        assertThat(ObjectAdminController.safeBack("pedido", list + "?fecha=hoy&filtro=recibido")).isEqualTo(list + "?fecha=hoy&filtro=recibido");
        assertThat(ObjectAdminController.safeBack("pedido", null)).isEqualTo(list);
        assertThat(ObjectAdminController.safeBack("pedido", "https://evil.example")).isEqualTo(list);
        assertThat(ObjectAdminController.safeBack("pedido", "//evil.example")).isEqualTo(list);
        assertThat(ObjectAdminController.safeBack("pedido", "/admin/objects/producto/entries")).isEqualTo(list);
        assertThat(ObjectAdminController.safeBack("pedido", list + "x")).isEqualTo(list);
        assertThat(ObjectAdminController.safeBack("pedido", list + "?a=1\r\nSet-Cookie: x")).isEqualTo(list);
    }
}
