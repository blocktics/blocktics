package io.blocktics.apps.cms.service;

import io.blocktics.apps.cms.domain.Site;
import io.blocktics.apps.cms.dto.SiteThemeConfig;
import io.blocktics.apps.cms.repository.SiteRepository;
import io.blocktics.platform.api.LoginBrandingProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/** Login con la marca del sitio del host o, si no hay, la del principal (RULE-AUTH-011). */
@Component
public class CmsLoginBranding implements LoginBrandingProvider {

    private final SiteRepository siteRepository;

    public CmsLoginBranding(SiteRepository siteRepository) {
        this.siteRepository = siteRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Branding> forHost(String host) {
        List<Site> active = siteRepository.findAll().stream()
            .filter(s -> s.getStatus() == Site.SiteStatus.ACTIVE)
            .toList();
        Optional<Site> site = host == null || host.isBlank() ? Optional.empty()
            : active.stream().filter(s -> host.equalsIgnoreCase(s.getDomain())).findFirst();
        if (site.isEmpty()) site = active.stream().filter(CmsLoginBranding::isDefault).findFirst();
        return site.map(s -> {
            SiteThemeConfig t = SiteThemeConfig.fromSite(s);
            String background = t.bgType().startsWith("gradient") ? t.gradientCssImage() : "none";
            return new Branding(s.getName(), t.logoUrl(), t.primaryColor(), t.primaryDark(), t.primarySoft(),
                t.headingFont(), "/public/" + s.getCode(), t.privateApp(),
                new Theme(s.getCode(), t.showSiteNameWithLogo(), t.bodyFont(), t.surfaceColor(), t.textColor(), background,
                    t.radiusCssValue(), t.colorScheme(), t.darkModeEnabled(), t.darkSurfaceColor(), t.darkCardColor(),
                    t.darkTextColor(), t.darkLogoUrl()));
        });
    }

    private static boolean isDefault(Site s) {
        Object flag = s.getConfig() != null ? s.getConfig().get("isDefault") : null;
        return Boolean.TRUE.equals(flag) || "true".equalsIgnoreCase(String.valueOf(flag));
    }
}
