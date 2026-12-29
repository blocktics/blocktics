package io.blocktics.apps.cms.widget;

import io.blocktics.apps.cms.widget.provider.ClientExtensionWidgetProvider;
import io.blocktics.apps.cms.widget.provider.CmsContentWidgetProvider;
import io.blocktics.apps.cms.widget.provider.CmsNavigationWidgetProvider;
import io.blocktics.apps.cms.widget.provider.LegacyEditorialWidgetProvider;
import io.blocktics.apps.cms.widget.provider.ObjectWidgetProvider;
import io.blocktics.apps.cms.widget.provider.WorkflowWidgetProvider;
import io.blocktics.platform.widget.DynamicWidgetRegistry;
import io.blocktics.platform.widget.PageWidgetDefinition;
import io.blocktics.platform.widget.PageWidgetProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Catálogo extensible de widgets de página CMS.
 * Descubre automáticamente todos los beans {@link PageWidgetProvider} registrados por
 * módulos, apps y plugins (ADR-0055), y soporta registro/desregistro dinámico en caliente
 * mediante {@link DynamicWidgetRegistry} (ADR-0061).
 */
@Component
public class PageWidgetCatalog implements DynamicWidgetRegistry {

    private static final Logger log = LoggerFactory.getLogger(PageWidgetCatalog.class);

    private final Map<String, PageWidgetDefinition> definitions = new LinkedHashMap<>();
    private final Map<String, PageWidgetDefinition> legacyDefinitions = new LinkedHashMap<>();
    private final Map<String, PageWidgetProvider> providersByCode = new LinkedHashMap<>();
    private final Map<String, Set<String>> dynamicCodesByOwner = new ConcurrentHashMap<>();

    /**
     * Constructor sin argumentos pensado para tests unitarios sin contexto Spring.
     */
    public PageWidgetCatalog() {
        this(List.of(
                new CmsNavigationWidgetProvider(),
                new CmsContentWidgetProvider(),
                new ObjectWidgetProvider(),
                new WorkflowWidgetProvider(),
                new ClientExtensionWidgetProvider(),
                new LegacyEditorialWidgetProvider()
        ));
    }

    @Autowired
    public PageWidgetCatalog(List<PageWidgetProvider> providers) {
        if (providers == null) {
            return;
        }
        List<PageWidgetProvider> sorted = new ArrayList<>(providers);
        sorted.sort(Comparator.comparingInt(PageWidgetProvider::order));

        for (PageWidgetProvider provider : sorted) {
            registerInternal(null, provider);
        }
    }

    @Override
    public synchronized void registerProvider(String ownerId, PageWidgetProvider provider) {
        if (ownerId == null || ownerId.isBlank() || provider == null) {
            return;
        }
        int registered = registerInternal(ownerId.trim(), provider);
        log.info("Registrados {} widgets dinámicos del módulo '{}' ({})",
            registered, ownerId, provider.getClass().getSimpleName());
    }

    @Override
    public synchronized void unregisterByOwner(String ownerId) {
        if (ownerId == null || ownerId.isBlank()) {
            return;
        }
        Set<String> codes = dynamicCodesByOwner.remove(ownerId.trim());
        if (codes == null || codes.isEmpty()) {
            return;
        }
        for (String code : codes) {
            definitions.remove(code);
            legacyDefinitions.remove(code);
            providersByCode.remove(code);
        }
        log.info("Desregistrados {} widgets dinámicos del módulo '{}'", codes.size(), ownerId);
    }

    private int registerInternal(String ownerId, PageWidgetProvider provider) {
        if (provider == null || provider.definitions() == null) {
            return 0;
        }
        int count = 0;
        Set<String> ownerCodes = ownerId != null
            ? dynamicCodesByOwner.computeIfAbsent(ownerId, k -> ConcurrentHashMap.newKeySet())
            : null;
        for (PageWidgetDefinition def : provider.definitions()) {
            if (def == null || def.code() == null || def.code().isBlank()) {
                continue;
            }
            String key = def.code().trim().toLowerCase(Locale.ROOT);
            if (provider.isLegacy()) {
                legacyDefinitions.put(key, def);
            } else {
                definitions.put(key, def);
            }
            providersByCode.put(key, provider);
            if (ownerCodes != null) {
                ownerCodes.add(key);
            }
            count++;
        }
        return count;
    }

    public synchronized List<PageWidgetDefinition> findAll() {
        return List.copyOf(definitions.values());
    }

    /**
     * Retorna todos los widgets activos agrupados por categoría manteniendo el orden de registro.
     */
    public synchronized Map<String, List<PageWidgetDefinition>> findAllGroupedByCategory() {
        Map<String, List<PageWidgetDefinition>> grouped = new LinkedHashMap<>();
        for (PageWidgetDefinition def : definitions.values()) {
            String cat = (def.category() != null && !def.category().isBlank()) ? def.category() : "Otros";
            grouped.computeIfAbsent(cat, k -> new ArrayList<>()).add(def);
        }
        return grouped;
    }

    /**
     * Incluye los widgets legacy además de los activos (útil para serializar metadatos de configuración
     * en páginas antiguas que aún referencian códigos migrados a Contenidos Web).
     */
    public synchronized List<PageWidgetDefinition> findAllWithLegacy() {
        List<PageWidgetDefinition> all = new ArrayList<>(definitions.values());
        all.addAll(legacyDefinitions.values());
        return List.copyOf(all);
    }

    public synchronized Optional<PageWidgetDefinition> findByCode(String code) {
        if (code == null) return Optional.empty();
        String key = code.trim().toLowerCase(Locale.ROOT);
        PageWidgetDefinition active = definitions.get(key);
        if (active != null) {
            return Optional.of(active);
        }
        return Optional.ofNullable(legacyDefinitions.get(key));
    }

    public synchronized Optional<PageWidgetProvider> findProviderByCode(String code) {
        if (code == null) return Optional.empty();
        return Optional.ofNullable(providersByCode.get(code.trim().toLowerCase(Locale.ROOT)));
    }

    public synchronized boolean isLegacy(String code) {
        if (code == null) return false;
        return legacyDefinitions.containsKey(code.trim().toLowerCase(Locale.ROOT));
    }
}
