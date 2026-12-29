package io.blocktics.lifecycle.plugin;

import io.blocktics.platform.app.PlatformApp;
import io.blocktics.platform.app.RouteDefinition;
import io.blocktics.platform.security.DynamicPermissionRegistrar;
import io.blocktics.platform.security.DynamicRouteRegistry;
import io.blocktics.platform.security.PermissionContribution;
import io.blocktics.platform.widget.DynamicWidgetRegistry;
import io.blocktics.platform.widget.PageWidgetProvider;
import io.blocktics.registry.AppRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.MethodIntrospector;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Puente dinámico entre el sub-contexto Spring hijo de un módulo hot-deploy y los registros
 * activos del núcleo ({@link RequestMappingHandlerMapping}, {@link DynamicWidgetRegistry},
 * {@link DynamicRouteRegistry}, {@link DynamicPermissionRegistrar} y {@link AppRegistry}).
 */
@Component
public class DynamicSpringPluginBridge {

    private static final Logger log = LoggerFactory.getLogger(DynamicSpringPluginBridge.class);

    private static final Set<String> DEFAULT_PUBLIC_METHODS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE");

    private final AppRegistry appRegistry;
    private final ObjectProvider<RequestMappingHandlerMapping> handlerMappingProvider;
    private final ObjectProvider<DynamicWidgetRegistry> widgetRegistryProvider;
    private final ObjectProvider<DynamicRouteRegistry> routeRegistryProvider;
    private final ObjectProvider<DynamicPermissionRegistrar> permissionRegistrarProvider;

    private final Map<String, List<RequestMappingInfo>> registeredMappingsByOwner = new ConcurrentHashMap<>();
    private final Map<String, List<String>> registeredAppNamesByOwner = new ConcurrentHashMap<>();

    public DynamicSpringPluginBridge(
            AppRegistry appRegistry,
            // Con Actuator existe también 'controllerEndpointHandlerMapping': se pide el de MVC por nombre.
            @Qualifier("requestMappingHandlerMapping") ObjectProvider<RequestMappingHandlerMapping> handlerMappingProvider,
            ObjectProvider<DynamicWidgetRegistry> widgetRegistryProvider,
            ObjectProvider<DynamicRouteRegistry> routeRegistryProvider,
            ObjectProvider<DynamicPermissionRegistrar> permissionRegistrarProvider) {
        this.appRegistry = appRegistry;
        this.handlerMappingProvider = handlerMappingProvider;
        this.widgetRegistryProvider = widgetRegistryProvider;
        this.routeRegistryProvider = routeRegistryProvider;
        this.permissionRegistrarProvider = permissionRegistrarProvider;
    }

    /**
     * Registra en el núcleo todos los puntos de extensión encontrados en el sub-contexto de un módulo.
     */
    public void registerFromContext(String ownerId, ConfigurableApplicationContext childContext) {
        if (ownerId == null || ownerId.isBlank() || childContext == null) {
            return;
        }

        // 1. PlatformApp beans → AppRegistry + rutas públicas declaradas
        List<String> appNames = new ArrayList<>();
        DynamicRouteRegistry routeRegistry = routeRegistryProvider.getIfAvailable();
        for (PlatformApp app : childContext.getBeansOfType(PlatformApp.class, false, false).values()) {
            appRegistry.registerApp(app);
            appNames.add(app.descriptor().name());
            if (routeRegistry != null && app.routes() != null) {
                for (RouteDefinition route : app.routes()) {
                    if (route != null && route.isPublic() && route.prefix() != null && !route.prefix().isBlank()) {
                        String pattern = route.prefix().endsWith("/**")
                            ? route.prefix()
                            : (route.prefix().endsWith("/") ? route.prefix() + "**" : route.prefix() + "/**");
                        routeRegistry.registerPublicRoute(ownerId, pattern, DEFAULT_PUBLIC_METHODS);
                    }
                }
            }
        }
        if (!appNames.isEmpty()) {
            registeredAppNamesByOwner.put(ownerId, appNames);
        }

        // 2. PageWidgetProvider beans → PageWidgetCatalog (Page Builder)
        DynamicWidgetRegistry widgetRegistry = widgetRegistryProvider.getIfAvailable();
        if (widgetRegistry != null) {
            for (PageWidgetProvider provider : childContext.getBeansOfType(PageWidgetProvider.class, false, false).values()) {
                widgetRegistry.registerProvider(ownerId, provider);
            }
        }

        // 3. PermissionContribution beans → PermissionRegistry
        DynamicPermissionRegistrar permissionRegistrar = permissionRegistrarProvider.getIfAvailable();
        if (permissionRegistrar != null) {
            for (PermissionContribution contribution : childContext.getBeansOfType(PermissionContribution.class, false, false).values()) {
                permissionRegistrar.registerContribution(ownerId, contribution);
            }
        }

        // 4. @RestController / @Controller beans → RequestMappingHandlerMapping
        RequestMappingHandlerMapping handlerMapping = handlerMappingProvider.getIfAvailable();
        if (handlerMapping != null) {
            List<RequestMappingInfo> mappings = registerControllers(ownerId, childContext, handlerMapping);
            if (!mappings.isEmpty()) {
                registeredMappingsByOwner.put(ownerId, mappings);
            }
        }
    }

    /**
     * Revoca en orden inverso todos los registros dinámicos asociados a un módulo propietario.
     */
    public void unregisterOwner(String ownerId) {
        if (ownerId == null || ownerId.isBlank()) {
            return;
        }

        // 1. Desregistrar endpoints MVC/REST
        List<RequestMappingInfo> mappings = registeredMappingsByOwner.remove(ownerId);
        RequestMappingHandlerMapping handlerMapping = handlerMappingProvider.getIfAvailable();
        if (mappings != null && handlerMapping != null) {
            for (RequestMappingInfo info : mappings) {
                try {
                    handlerMapping.unregisterMapping(info);
                } catch (Exception e) {
                    log.warn("Error desregistrando mapping {} del módulo '{}': {}", info, ownerId, e.getMessage());
                }
            }
            log.info("Desregistrados {} endpoints dinámicos del módulo '{}'", mappings.size(), ownerId);
        }

        // 2. Revocar rutas públicas en SecurityFilterChain dinámico
        DynamicRouteRegistry routeRegistry = routeRegistryProvider.getIfAvailable();
        if (routeRegistry != null) {
            routeRegistry.unregisterByOwner(ownerId);
        }

        // 3. Remover widgets del Page Builder
        DynamicWidgetRegistry widgetRegistry = widgetRegistryProvider.getIfAvailable();
        if (widgetRegistry != null) {
            widgetRegistry.unregisterByOwner(ownerId);
        }

        // 4. Desasociar contribuciones de permisos en memoria
        DynamicPermissionRegistrar permissionRegistrar = permissionRegistrarProvider.getIfAvailable();
        if (permissionRegistrar != null) {
            permissionRegistrar.unregisterByOwner(ownerId);
        }

        // 5. Desregistrar PlatformApps del AppRegistry
        List<String> appNames = registeredAppNamesByOwner.remove(ownerId);
        if (appNames != null) {
            for (String appName : appNames) {
                appRegistry.unregisterApp(appName);
            }
        }
    }

    private List<RequestMappingInfo> registerControllers(
            String ownerId,
            ConfigurableApplicationContext childContext,
            RequestMappingHandlerMapping handlerMapping) {
        List<RequestMappingInfo> registered = new ArrayList<>();
        Map<String, Object> controllers = new java.util.LinkedHashMap<>();
        controllers.putAll(childContext.getBeansWithAnnotation(RestController.class));
        controllers.putAll(childContext.getBeansWithAnnotation(Controller.class));

        RequestMappingInfo.BuilderConfiguration config = handlerMapping.getBuilderConfiguration();

        for (Object bean : controllers.values()) {
            Class<?> handlerType = org.springframework.aop.support.AopUtils.getTargetClass(bean);
            RequestMapping typeMapping = AnnotatedElementUtils.findMergedAnnotation(handlerType, RequestMapping.class);
            RequestMappingInfo typeInfo = typeMapping != null ? buildMappingInfo(typeMapping, config) : null;

            Map<Method, RequestMapping> methods = MethodIntrospector.selectMethods(
                handlerType,
                (MethodIntrospector.MetadataLookup<RequestMapping>) method ->
                    AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class)
            );

            for (Map.Entry<Method, RequestMapping> entry : methods.entrySet()) {
                RequestMappingInfo methodInfo = buildMappingInfo(entry.getValue(), config);
                RequestMappingInfo combined = typeInfo != null ? typeInfo.combine(methodInfo) : methodInfo;
                handlerMapping.registerMapping(combined, bean, entry.getKey());
                registered.add(combined);
            }
        }

        if (!registered.isEmpty()) {
            log.info("Registrados {} endpoints dinámicos para el módulo '{}'", registered.size(), ownerId);
        }
        return registered;
    }

    private RequestMappingInfo buildMappingInfo(RequestMapping annotation,
                                                RequestMappingInfo.BuilderConfiguration config) {
        RequestMappingInfo.Builder builder = RequestMappingInfo.paths(annotation.path())
            .methods(annotation.method())
            .params(annotation.params())
            .headers(annotation.headers())
            .consumes(annotation.consumes())
            .produces(annotation.produces())
            .options(config);
        return builder.build();
    }
}
