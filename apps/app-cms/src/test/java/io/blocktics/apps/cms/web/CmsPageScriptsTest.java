package io.blocktics.apps.cms.web;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** El repositorio no ejecuta JavaScript en sus pruebas: aquí se cuida que no vuelvan expresiones que ya fallaron. */
class CmsPageScriptsTest {

    @Test
    @DisplayName("Un campo sin required no es obligatorio: Alpine toma un valor ausente como verdadero")
    void missingRequiredIsNotMandatory() throws IOException {
        assertThat(read("/templates/cms/fragments/structure-fields.html"))
            .contains(":required=\"!!f.required\"", ":required=\"!!sf.required\"")
            .doesNotContainPattern(":required=\"(?!!!)");
    }

    @Test
    @DisplayName("La aparición al desplazar no exige un porcentaje visible: un bloque muy alto no lo alcanza")
    void tallBlocksAreRevealed() throws IOException {
        assertThat(read("/templates/cms/page-view.html"))
            .contains("{ threshold: 0, rootMargin:")
            .doesNotContainPattern("threshold: 0\\.");
    }

    @Test
    @DisplayName("Sin segundo factor, el editor lo dice en vez de culpar a la sesión")
    void missingMfaHasItsOwnMessage() throws IOException {
        String js = read("/static/cms/inline-content-editor.js");
        assertThat(js.indexOf("endsWith('/admin/mfa')"))
            .isPositive()
            .isLessThan(js.indexOf("Tu sesión terminó"));
    }

    private String read(String path) throws IOException {
        try (InputStream in = getClass().getResourceAsStream(path)) {
            assertThat(in).as(path).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
