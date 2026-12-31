package io.blocktics.apps.cms.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.i18n.AcceptHeaderLocaleResolver;

import java.util.Locale;

/**
 * En las páginas públicas usa el idioma que eligió el visitante, para que {@code Content-Language} coincida con el
 * texto. En el resto de la plataforma se comporta como el predeterminado de Spring ({@code Accept-Language}).
 */
@Component("localeResolver")
public class CmsLocaleResolver extends AcceptHeaderLocaleResolver {

    static final String ACTIVE_LOCALE = CmsLocaleResolver.class.getName() + ".ACTIVE_LOCALE";

    @Override
    public Locale resolveLocale(HttpServletRequest request) {
        return request.getAttribute(ACTIVE_LOCALE) instanceof Locale active ? active : super.resolveLocale(request);
    }
}
