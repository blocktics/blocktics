package io.blocktics.lifecycle.plugin;

import io.blocktics.platform.plugin.PluginModuleType;
import io.blocktics.platform.plugin.PluginRuntime;
import io.blocktics.platform.security.DynamicPermissionRegistrar;
import io.blocktics.platform.security.DynamicRouteRegistry;
import io.blocktics.platform.widget.DynamicWidgetRegistry;
import io.blocktics.platform.widget.PageWidgetDefinition;
import io.blocktics.platform.widget.PageWidgetProvider;
import io.blocktics.registry.AppRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.pf4j.PluginDescriptor;
import org.pf4j.PluginManager;
import org.pf4j.PluginState;
import org.pf4j.PluginWrapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class Pf4jPluginRuntimeTest {

    @TempDir
    Path tempDir;

    @Test
    void loadsAndUnloadsModularWidgetPluginWithChildSpringContext() throws Exception {
        Path jarPath = createTestPluginJar(tempDir.resolve("demo-widget-web.jar"), """
            {
              "id": "demo-widget-web",
              "name": "Demo Widget Web",
              "version": "1.0.0",
              "coreVersionRange": ">=1.0.0",
              "category": "demo",
              "moduleType": "widget-web",
              "configClass": "%s"
            }
            """.formatted(SampleWidgetConfig.class.getName()));

        GenericApplicationContext rootContext = new GenericApplicationContext();
        rootContext.refresh();

        AppRegistry appRegistry = new AppRegistry(List.of());
        RequestMappingHandlerMapping handlerMapping = new RequestMappingHandlerMapping();
        handlerMapping.setApplicationContext(rootContext);
        handlerMapping.afterPropertiesSet();

        List<String> registeredWidgets = new ArrayList<>();
        DynamicWidgetRegistry widgetRegistry = new DynamicWidgetRegistry() {
            @Override
            public void registerProvider(String ownerId, PageWidgetProvider provider) {
                registeredWidgets.add(ownerId + ":" + provider.definitions().getFirst().code());
            }

            @Override
            public void unregisterByOwner(String ownerId) {
                registeredWidgets.removeIf(entry -> entry.startsWith(ownerId + ":"));
            }
        };

        DynamicRouteRegistry routeRegistry = mock(DynamicRouteRegistry.class);
        DynamicPermissionRegistrar permissionRegistrar = mock(DynamicPermissionRegistrar.class);

        DynamicSpringPluginBridge bridge = new DynamicSpringPluginBridge(
            appRegistry,
            providerOf(handlerMapping),
            providerOf(widgetRegistry),
            providerOf(routeRegistry),
            providerOf(permissionRegistrar)
        );

        PluginManager pf4j = mock(PluginManager.class);
        PluginWrapper wrapper = mock(PluginWrapper.class);
        PluginDescriptor descriptor = mock(PluginDescriptor.class);
        when(descriptor.getVersion()).thenReturn("1.0.0");
        when(wrapper.getDescriptor()).thenReturn(descriptor);
        when(wrapper.getPluginClassLoader()).thenReturn(getClass().getClassLoader());
        when(pf4j.loadPlugin(jarPath)).thenReturn("demo-widget-web");
        when(pf4j.startPlugin("demo-widget-web")).thenReturn(PluginState.STARTED);
        when(pf4j.getPlugin("demo-widget-web")).thenReturn(wrapper);

        Pf4jPluginRuntime runtime = new Pf4jPluginRuntime(rootContext, appRegistry, bridge, "1.0.0", pf4j);

        PluginRuntime.LoadedPluginModule loaded = runtime.loadModule(jarPath, false);
        assertEquals("demo-widget-web", loaded.id());
        assertEquals(PluginModuleType.WIDGET_WEB, loaded.moduleType());
        assertTrue(runtime.isModuleLoaded("demo-widget-web"));
        assertEquals(List.of("demo-widget-web:demo-card"), registeredWidgets);
        assertTrue(handlerMapping.getHandlerMethods().keySet().stream()
            .anyMatch(info -> info.toString().contains("/api/v1/demo-hot/ping")));

        runtime.unloadModule("demo-widget-web");
        assertFalse(runtime.isModuleLoaded("demo-widget-web"));
        assertTrue(registeredWidgets.isEmpty());
        assertFalse(handlerMapping.getHandlerMethods().keySet().stream()
            .anyMatch(info -> info.toString().contains("/api/v1/demo-hot/ping")));
        verify(routeRegistry).unregisterByOwner("demo-widget-web");
        verify(permissionRegistrar).unregisterByOwner("demo-widget-web");
        verify(pf4j).stopPlugin("demo-widget-web");
        verify(pf4j).unloadPlugin("demo-widget-web");

        rootContext.close();
    }

    @Configuration
    public static class SampleWidgetConfig {
        @Bean
        public PageWidgetProvider sampleWidgetProvider() {
            return new PageWidgetProvider() {
                @Override
                public List<PageWidgetDefinition> definitions() {
                    return List.of(new PageWidgetDefinition(
                        "demo-card", "Demo Card", "Demo", "desc", "box",
                        List.of("main"), Map.of(), List.of(), List.of(), "<div>ok</div>"
                    ));
                }
            };
        }

        @Bean
        public SampleHotController sampleHotController() {
            return new SampleHotController();
        }
    }

    @RestController
    @RequestMapping("/api/v1/demo-hot")
    public static class SampleHotController {
        @GetMapping("/ping")
        public String ping() {
            return "pong";
        }
    }

    private static <T> ObjectProvider<T> providerOf(T instance) {
        @SuppressWarnings("unchecked")
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(instance);
        return provider;
    }

    private static Path createTestPluginJar(Path target, String pluginJson) throws IOException {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().putValue("Plugin-Id", "demo-widget-web");
        manifest.getMainAttributes().putValue("Plugin-Version", "1.0.0");
        manifest.getMainAttributes().putValue(PluginBuildCompatibility.SPRING_BOOT_VERSION_ATTRIBUTE, "4.2.1");

        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(target), manifest)) {
            jos.putNextEntry(new JarEntry("META-INF/blocktics/plugin.json"));
            jos.write(pluginJson.getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
        }
        return target;
    }
}
