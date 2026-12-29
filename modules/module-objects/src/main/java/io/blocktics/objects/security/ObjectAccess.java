package io.blocktics.objects.security;

import io.blocktics.objects.domain.ObjectDefinition;
import io.blocktics.platform.security.AccessService;
import io.blocktics.platform.security.PermissionNames;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Verificaciones de acceso a los registros de un objeto (ADR-0057 §5-6). Si el objeto es «por sitio», el
 * permiso se mira en el sitio del registro (o del listado); si no, solo cuentan los roles globales.
 */
@Component
public class ObjectAccess {

    public static final String READ = "read";
    public static final String CREATE = "create";
    public static final String UPDATE = "update";
    public static final String DELETE = "delete";

    private final AccessService access;

    public ObjectAccess(AccessService access) {
        this.access = access;
    }

    public boolean can(ObjectDefinition def, String action, UUID siteId) {
        if (def == null || !PermissionNames.isValidSegment(def.getCode())) return false;
        return access.can(PermissionNames.object(def.getCode(), action), def.isSiteScoped() ? siteId : null);
    }

    /** Lanza 403 si no puede. */
    public void require(ObjectDefinition def, String action, UUID siteId) {
        if (!can(def, action, siteId)) {
            throw new AccessDeniedException("No tienes permiso para esta acción sobre " +
                (def != null ? def.getPluralName() : "este objeto") + ".");
        }
    }

    /** Sitio de un registro leído de la tabla del objeto ({@code site_id}), o {@code null}. */
    public static UUID siteOf(java.util.Map<String, Object> entry) {
        if (entry == null) return null;
        Object raw = entry.get("site_id");
        if (raw instanceof UUID id) return id;
        if (raw != null) {
            try {
                return UUID.fromString(raw.toString());
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        return null;
    }

    public AccessService access() {
        return access;
    }
}
