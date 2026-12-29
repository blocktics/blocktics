package io.blocktics.core.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ADR-0057 §9: los módulos verifican con permisos ({@code @access.can(...)}); {@code hasRole}/{@code hasAnyRole}
 * solo en áreas de plataforma. Si este test falla, declara un permiso para la acción y úsalo, o (solo si es de
 * plataforma) agrega la clase o la plantilla a la lista con su motivo.
 */
class RoleChecksOnlyInPlatformAreasTest {

    private static final Pattern ROLE_CHECK = Pattern.compile("\\bhas(Any)?Role\\s*\\(");

    /** Controladores de plataforma: instancias, apps, migraciones del sistema y el gestor de roles. */
    private static final Set<String> PLATFORM_CONTROLLERS = Set.of(
        "io.blocktics.auth.web.InstanceAdminController",           // instancias
        "io.blocktics.auth.controller.AuthController",             // estadísticas de seguridad
        "io.blocktics.core.web.AdminController",                   // estado de la base de datos, Redis, etc.
        "io.blocktics.core.web.AdminContextController",            // cambiar de instancia (SUPER_ADMIN)
        "io.blocktics.permissions.web.PermissionsAdminController", // gestor de roles: del admin de BlockTics
        "io.blocktics.registry.web.AppRegistryAdminController",          // apps instaladas
        "io.blocktics.lifecycle.web.AppLifecycleAdminController",        // ciclo de vida de apps
        "io.blocktics.lifecycle.marketplace.MarketplaceAdminController", // marketplace de componentes (SUPER_ADMIN)
        "io.blocktics.monitoring.web.MonitoringController",              // monitoreo de toda la plataforma (SUPER_ADMIN)
        "io.blocktics.initializer.web.InitializerAdminController"        // re-sync de site initializer (SUPER_ADMIN)
    );

    /** Plantillas con enlaces o acciones de esas mismas áreas. */
    private static final Set<String> PLATFORM_TEMPLATES = Set.of(
        "layout/fragments/admin-sidebar.html", // enlaces a instancias, gestor de roles y apps
        "admin/dashboard.html",                // accesos rápidos a instancias y ciclo de vida de apps
        "lifecycle/list.html",                 // acciones de SUPER_ADMIN sobre apps
        "lifecycle/marketplace.html"           // catálogo del Marketplace de plataforma
    );

    @Test
    void controllersUsePermissionsOutsidePlatformAreas() throws ClassNotFoundException {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Controller.class));
        List<String> offenders = new ArrayList<>();
        int scanned = 0;
        for (BeanDefinition bd : scanner.findCandidateComponents("io.blocktics")) {
            String name = bd.getBeanClassName();
            Class<?> type = Class.forName(name);
            scanned++;
            if (PLATFORM_CONTROLLERS.contains(name)) continue;
            check(type.getAnnotation(PreAuthorize.class), name, offenders);
            for (Method m : type.getDeclaredMethods()) {
                check(m.getAnnotation(PreAuthorize.class), name + "#" + m.getName(), offenders);
            }
        }
        assertThat(scanned).as("controladores encontrados en el classpath").isGreaterThan(20);
        assertThat(offenders).as("hasRole/hasAnyRole fuera de áreas de plataforma (usa @access.can)").isEmpty();
    }

    @Test
    void templatesUsePermissionsOutsidePlatformAreas() throws IOException {
        Resource[] templates = new PathMatchingResourcePatternResolver().getResources("classpath*:templates/**/*.html");
        List<String> offenders = new ArrayList<>();
        for (Resource r : templates) {
            String path = r.getURL().toString();
            String rel = path.substring(path.lastIndexOf("templates/") + "templates/".length());
            if (PLATFORM_TEMPLATES.contains(rel)) continue;
            String html = new String(r.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (ROLE_CHECK.matcher(html).find()) offenders.add(rel);
        }
        assertThat(templates.length).as("plantillas encontradas").isGreaterThan(20);
        assertThat(offenders).as("hasRole/hasAnyRole en plantillas fuera de áreas de plataforma (usa ${@access.can(...)})").isEmpty();
    }

    private static void check(PreAuthorize pre, String where, List<String> offenders) {
        if (pre != null && ROLE_CHECK.matcher(pre.value()).find()) offenders.add(where + " → " + pre.value());
    }
}
