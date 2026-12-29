package io.blocktics.core.architecture;

import io.blocktics.core.BlockticsCoreApplication;
import io.blocktics.platform.plugin.PluginModuleType;
import jakarta.persistence.Entity;
import jakarta.validation.Valid;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Guardrails automáticos de arquitectura modular y seguridad (ADR-0049, ADR-0057, ADR-0061).
 */
class ModularArchitectureGuardrailsTest {

    @Test
    void onlySingleSpringBootApplicationExistsInPlatform() throws Exception {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(SpringBootApplication.class));

        List<String> apps = scanner.findCandidateComponents("io.blocktics").stream()
            .map(bd -> bd.getBeanClassName())
            .toList();

        assertEquals(List.of(BlockticsCoreApplication.class.getName()), apps,
            "Solo debe existir un @SpringBootApplication en todo BlockTics");
    }

    @Test
    void restControllersNeverReturnJpaEntitiesDirectly() throws Exception {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));

        List<String> violations = new ArrayList<>();
        for (var bd : scanner.findCandidateComponents("io.blocktics")) {
            Class<?> clazz = Class.forName(bd.getBeanClassName());
            for (Method method : clazz.getDeclaredMethods()) {
                if (AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class)
                        && returnsJpaEntity(method.getGenericReturnType())) {
                    violations.add(clazz.getName() + "#" + method.getName() + " retorna @Entity JPA");
                }
            }
        }

        assertTrue(violations.isEmpty(),
            "Ningún @RestController debe exponer entidades JPA directamente (ADR-0061):\n" +
            String.join("\n", violations));
    }

    @Test
    void allPluginModuleTypesHaveUniqueLowercaseCodes() {
        Set<String> seen = new HashSet<>();
        for (PluginModuleType type : PluginModuleType.values()) {
            assertNotNull(type.code());
            assertEquals(type.code().toLowerCase(), type.code());
            assertTrue(seen.add(type.code()), "Código duplicado en PluginModuleType: " + type.code());
        }
    }

    /**
     * Utilidad reutilizable para que cada nuevo módulo {@code -rest} o {@code *-web} valide
     * estrictamente sus fronteras y controles de seguridad (ADR-0061 §4) en sus propios tests.
     */
    public static void verifyStrictModularBoundary(String basePackage) throws Exception {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));

        List<String> violations = new ArrayList<>();
        for (var bd : scanner.findCandidateComponents(basePackage)) {
            Class<?> clazz = Class.forName(bd.getBeanClassName());
            // 1. Cero inyección directa de repositorios JPA
            for (var field : clazz.getDeclaredFields()) {
                if (field.getType().getName().contains(".repository.")) {
                    violations.add(clazz.getName() + " inyecta repositorio directamente (" + field.getType().getName() + ")");
                }
            }
            // 2. @Valid obligatorio en todo @RequestBody y @PreAuthorize en rutas /admin
            RequestMapping classMapping = clazz.getAnnotation(RequestMapping.class);
            boolean isAdminClass = classMapping != null && java.util.Arrays.stream(classMapping.value())
                .anyMatch(p -> p.contains("/admin"));
            for (Method method : clazz.getDeclaredMethods()) {
                for (Parameter param : method.getParameters()) {
                    if (param.isAnnotationPresent(RequestBody.class) && !param.isAnnotationPresent(Valid.class)) {
                        violations.add(clazz.getName() + "#" + method.getName() + " tiene @RequestBody sin @Valid");
                    }
                }
                if (isAdminClass && method.getModifiers() == java.lang.reflect.Modifier.PUBLIC
                        && !clazz.isAnnotationPresent(PreAuthorize.class)
                        && !method.isAnnotationPresent(PreAuthorize.class)) {
                    violations.add(clazz.getName() + "#" + method.getName() + " en ruta /admin carece de @PreAuthorize");
                }
            }
        }
        assertTrue(violations.isEmpty(), "Violaciones ADR-0061 en " + basePackage + ":\n" + String.join("\n", violations));
    }

    private boolean returnsJpaEntity(Type type) {
        if (type instanceof Class<?> clazz) {
            return clazz.isAnnotationPresent(Entity.class);
        }
        if (type instanceof ParameterizedType pt) {
            for (Type arg : pt.getActualTypeArguments()) {
                if (returnsJpaEntity(arg)) {
                    return true;
                }
            }
        }
        return false;
    }
}
