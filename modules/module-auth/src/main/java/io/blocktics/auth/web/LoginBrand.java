package io.blocktics.auth.web;

import io.blocktics.platform.api.LoginBrandingProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;

/** Marca del sitio en las pantallas de acceso: contraseña y código de verificación (RULE-AUTH-011). */
@Component
public class LoginBrand {

    private static final Logger log = LoggerFactory.getLogger(LoginBrand.class);

    private final ObjectProvider<LoginBrandingProvider> provider;
    private final String brandUrl;

    public LoginBrand(ObjectProvider<LoginBrandingProvider> provider, @Value("${blocktics.brand.url:}") String brandUrl) {
        this.provider = provider;
        this.brandUrl = brandUrl;
    }

    /** Añade {@code brand}, que queda vacío sin sitio o si falla: el acceso no puede depender de la marca. */
    public void addTo(Model model, String host) {
        model.addAttribute("brandUrl", brandUrl);
        LoginBrandingProvider branding = provider.getIfAvailable();
        if (branding == null) return;
        try {
            branding.forHost(host).ifPresent(brand -> model.addAttribute("brand", brand));
        } catch (RuntimeException e) {
            log.warn("No se pudo leer la marca del sitio para el login: {}", e.getMessage());
        }
    }
}
