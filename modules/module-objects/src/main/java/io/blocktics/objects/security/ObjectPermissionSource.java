package io.blocktics.objects.security;

import io.blocktics.objects.domain.Dashboard;
import io.blocktics.objects.domain.ObjectDefinition;
import io.blocktics.objects.repository.DashboardRepository;
import io.blocktics.objects.repository.ObjectDefinitionRepository;
import io.blocktics.platform.security.DynamicPermissionSource;
import io.blocktics.platform.security.PermissionDefinition;
import io.blocktics.platform.security.PermissionNames;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Permisos de cada objeto publicado ({@code objects:{código}:read|create|update|delete}) y de cada tablero
 * ({@code dashboards:{código}:view}) de una instancia (ADR-0057 §4).
 *
 * <p>Un objeto «por sitio» y un tablero de alcance sitio dan permisos que se pueden otorgar desde un rol de
 * sitio; los demás, solo desde un rol global.</p>
 */
@Component
public class ObjectPermissionSource implements DynamicPermissionSource {

    private final ObjectDefinitionRepository definitionRepository;
    private final DashboardRepository dashboardRepository;

    public ObjectPermissionSource(ObjectDefinitionRepository definitionRepository,
                                  DashboardRepository dashboardRepository) {
        this.definitionRepository = definitionRepository;
        this.dashboardRepository = dashboardRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public List<PermissionDefinition> permissionsFor(UUID instanceId) {
        List<PermissionDefinition> out = new ArrayList<>();
        for (ObjectDefinition def : definitionRepository.findByInstanceIdAndStatusOrderByNameAsc(
                instanceId, ObjectDefinition.ObjectStatus.PUBLISHED)) {
            if (!PermissionNames.isValidSegment(def.getCode())) continue;
            String group = nonBlank(def.getPluralName(), def.getName(), def.getCode());
            String one = nonBlank(def.getName(), def.getCode()).toLowerCase(java.util.Locale.ROOT);
            String many = group.toLowerCase(java.util.Locale.ROOT);
            boolean site = def.isSiteScoped();
            out.add(make(site, PermissionNames.object(def.getCode(), "read"), group, "Ver " + many, null));
            out.add(make(site, PermissionNames.object(def.getCode(), "create"), group, "Crear " + one, null));
            out.add(make(site, PermissionNames.object(def.getCode(), "update"), group, "Editar " + many,
                "Incluye cambiar el estado desde la lista o el tablero."));
            out.add(make(site, PermissionNames.object(def.getCode(), "delete"), group, "Eliminar " + many, null));
        }
        for (Dashboard d : dashboardRepository.findByInstanceIdOrderByPositionAscNameAsc(instanceId)) {
            if (!PermissionNames.isValidSegment(d.getCode())) continue;
            out.add(make(!d.isGlobal(), PermissionNames.dashboardView(d.getCode()), "Tableros",
                "Ver el tablero «" + d.getName() + "»",
                d.isGlobal() ? "Tablero de todas las marcas: solo desde un rol global." : null));
        }
        return out;
    }

    private static PermissionDefinition make(boolean site, String name, String group, String label, String description) {
        return site ? PermissionDefinition.site(name, group, label, description)
                    : PermissionDefinition.instance(name, group, label, description);
    }

    private static String nonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v.trim();
        return "";
    }
}
