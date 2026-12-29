package io.blocktics.core.config;

import io.blocktics.auth.service.MfaService;
import io.blocktics.auth.web.MfaEnforcementInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final MfaService mfaService;

    /** Lee blocktics.security.mfa.force-admin-mfa del application.yml */
    @Value("${blocktics.security.mfa.force-admin-mfa:false}")
    private boolean forceAdminMfa;

    public WebConfig(MfaService mfaService) {
        this.mfaService = mfaService;
    }

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addRedirectViewController("/", "/admin/dashboard");
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/css/**")
                .addResourceLocations("classpath:/static/css/", "file:/app/static/css/");
        registry.addResourceHandler("/js/**")
                .addResourceLocations("classpath:/static/js/", "file:/app/static/js/");
        registry.addResourceHandler("/images/**")
                .addResourceLocations("classpath:/static/images/", "file:/app/static/images/");
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new MfaEnforcementInterceptor(mfaService, forceAdminMfa))
                .addPathPatterns("/admin/**")
                .excludePathPatterns(
                    "/admin/mfa/**",
                    "/admin/logout",
                    "/admin/profile/**",
                    "/css/**", "/js/**", "/images/**"
                );
    }
}
