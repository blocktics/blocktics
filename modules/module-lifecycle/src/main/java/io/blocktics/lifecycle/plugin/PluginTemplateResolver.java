package io.blocktics.lifecycle.plugin;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;
import org.thymeleaf.IEngineConfiguration;
import org.thymeleaf.cache.AlwaysValidCacheEntryValidity;
import org.thymeleaf.cache.ICacheEntryValidity;
import org.thymeleaf.cache.NonCacheableCacheEntryValidity;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.AbstractConfigurableTemplateResolver;
import org.thymeleaf.templateresource.ClassLoaderTemplateResource;
import org.thymeleaf.templateresource.ITemplateResource;

import java.net.URLClassLoader;
import java.util.Map;
import java.util.Optional;

/**
 * Vistas Thymeleaf que viajan dentro de un módulo en caliente ({@code templates/<id>/…}).
 *
 * <p>El motor del core solo ve su propio classpath. Con esto un módulo devuelve el nombre de su vista como
 * cualquier controlador y puede usar {@code layout/admin}. Las vistas del core tienen prioridad: un módulo no
 * puede reemplazarlas por usar el mismo nombre.</p>
 */
@Component
class PluginTemplateResolver extends AbstractConfigurableTemplateResolver {

    private final ObjectProvider<Pf4jPluginRuntime> runtime;
    private final boolean cache;

    PluginTemplateResolver(ObjectProvider<Pf4jPluginRuntime> runtime,
                           @Value("${spring.thymeleaf.cache:true}") boolean cache) {
        this.runtime = runtime;
        this.cache = cache;
        setPrefix("templates/");
        setSuffix(".html");
        setTemplateMode(TemplateMode.HTML);
        setCharacterEncoding("UTF-8");
        // Antes que el del core, que da por buena cualquier vista sin comprobar que exista.
        setOrder(0);
    }

    @Override
    protected ITemplateResource computeTemplateResource(IEngineConfiguration configuration, String ownerTemplate,
                                                        String template, String resourceName, String characterEncoding,
                                                        Map<String, Object> attributes) {
        return ownerOf(resourceName)
            .map(loader -> new ClassLoaderTemplateResource(loader, resourceName, characterEncoding))
            .orElse(null);
    }

    /** Lo guardado vale mientras siga cargado el mismo módulo: al actualizarlo cambia su cargador de clases. */
    @Override
    protected ICacheEntryValidity computeValidity(IEngineConfiguration configuration, String ownerTemplate,
                                                  String template, Map<String, Object> attributes) {
        if (!cache) {
            return NonCacheableCacheEntryValidity.INSTANCE;
        }
        String resourceName = getPrefix() + template + getSuffix();
        Optional<ClassLoader> owner = ownerOf(resourceName);
        if (owner.isEmpty()) {
            return AlwaysValidCacheEntryValidity.INSTANCE;
        }
        return new ICacheEntryValidity() {
            @Override
            public boolean isCacheable() {
                return true;
            }

            @Override
            public boolean isCacheStillValid() {
                return ownerOf(resourceName).equals(owner);
            }
        };
    }

    private Optional<ClassLoader> ownerOf(String resourceName) {
        ClassLoader core = ClassUtils.getDefaultClassLoader();
        if (core != null && core.getResource(resourceName) != null) {
            return Optional.empty();
        }
        Pf4jPluginRuntime modules = runtime.getIfAvailable();
        return modules == null ? Optional.empty() : modules.moduleClassLoaders().stream()
            .filter(loader -> loader instanceof URLClassLoader own && own.findResource(resourceName) != null)
            .findFirst();
    }
}
