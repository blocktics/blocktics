package io.blocktics.auth.domain;

import jakarta.persistence.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "permissions")
public class Permission {

    public Permission() {}

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private UUID id;
        private String name;
        private String resource;
        private String action;
        private String description;
        private List<Role> roles = new ArrayList<>();

        public Builder id(UUID id) { this.id = id; return this; }
        public Builder name(String name) { this.name = name; return this; }
        public Builder resource(String resource) { this.resource = resource; return this; }
        public Builder action(String action) { this.action = action; return this; }
        public Builder description(String description) { this.description = description; return this; }
        public Builder roles(List<Role> roles) { this.roles = roles != null ? new ArrayList<>(roles) : new ArrayList<>(); return this; }

        public Permission build() {
            Permission p = new Permission();
            p.id = this.id;
            p.name = this.name;
            p.resource = this.resource;
            p.action = this.action;
            p.description = this.description;
            p.roles = this.roles;
            return p;
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(unique = true, nullable = false)
    private String name;

    @Column(nullable = false)
    private String resource;

    @Column(nullable = false)
    private String action;

    @Column(length = 500)
    private String description;

    /** Módulo que declara el permiso (primer segmento del nombre). ADR-0057. */
    @Column(length = 100)
    private String module;

    /** Nombre legible de la acción, para el gestor de roles. */
    @Column(length = 200)
    private String label;

    /** Grupo legible donde se muestra en el gestor. */
    @Column(name = "group_name", length = 100)
    private String groupName;

    /** {@code INSTANCE} o {@code INSTANCE,SITE}: SITE permite darlo desde un rol de sitio. */
    @Column(nullable = false, length = 50)
    private String scopes = "INSTANCE";

    /** {@code declared}, {@code dynamic} o {@code legacy}. */
    @Column(nullable = false, length = 20)
    private String origin = ORIGIN_LEGACY;

    /** Ya no se ofrece en el gestor; los roles que lo tienen lo conservan. */
    @Column(nullable = false)
    private boolean deprecated;

    /** Instancia dueña de un permiso dinámico; {@code null} = permiso de plataforma. */
    @Column(name = "instance_id")
    private UUID instanceId;

    public static final String ORIGIN_DECLARED = "declared";
    public static final String ORIGIN_DYNAMIC = "dynamic";
    public static final String ORIGIN_LEGACY = "legacy";
    public static final String SCOPE_SITE = "SITE";

    @ManyToMany(mappedBy = "permissions")
    private List<Role> roles = new ArrayList<>();

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getResource() { return resource; }
    public void setResource(String resource) { this.resource = resource; }
    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getModule() { return module; }
    public void setModule(String module) { this.module = module; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public String getGroupName() { return groupName; }
    public void setGroupName(String groupName) { this.groupName = groupName; }
    public String getScopes() { return scopes; }
    public void setScopes(String scopes) { this.scopes = scopes != null && !scopes.isBlank() ? scopes : "INSTANCE"; }
    public String getOrigin() { return origin; }
    public void setOrigin(String origin) { this.origin = origin != null ? origin : ORIGIN_LEGACY; }
    public boolean isDeprecated() { return deprecated; }
    public void setDeprecated(boolean deprecated) { this.deprecated = deprecated; }
    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }

    /** true si un rol de sitio puede dar este permiso. */
    public boolean isGrantableBySite() {
        return scopes != null && java.util.Arrays.stream(scopes.split(","))
            .anyMatch(s -> SCOPE_SITE.equalsIgnoreCase(s.trim()));
    }

    /** Etiqueta legible, o el nombre técnico si el permiso no la tiene. */
    public String getDisplayLabel() {
        return label != null && !label.isBlank() ? label : (description != null && !description.isBlank() ? description : name);
    }

    public List<Role> getRoles() { return roles; }
    public void setRoles(List<Role> roles) { this.roles = roles != null ? new ArrayList<>(roles) : new ArrayList<>(); }

    public String getFullPermission() {
        return resource + ":" + action;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (obj == null || getClass() != obj.getClass()) return false;
        Permission that = (Permission) obj;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() { return Objects.hash(id); }

    @Override
    public String toString() {
        return "Permission{id=" + id + ", name='" + name + "', resource='" + resource + "', action='" + action + "'}";
    }

    public enum PredefinedPermissions {
        USER_CREATE("user", "create", "Crear usuarios"),
        USER_READ("user", "read", "Ver usuarios"),
        USER_UPDATE("user", "update", "Editar usuarios"),
        USER_DELETE("user", "delete", "Eliminar usuarios"),
        INSTANCE_CREATE("instance", "create", "Crear instancias"),
        INSTANCE_READ("instance", "read", "Ver instancias"),
        INSTANCE_UPDATE("instance", "update", "Editar instancias"),
        INSTANCE_DELETE("instance", "delete", "Eliminar instancias"),
        CONTENT_CREATE("content", "create", "Crear contenido"),
        CONTENT_READ("content", "read", "Ver contenido"),
        CONTENT_UPDATE("content", "update", "Editar contenido"),
        CONTENT_DELETE("content", "delete", "Eliminar contenido"),
        SYSTEM_ADMIN("system", "admin", "Administración del sistema");

        private final String resource;
        private final String action;
        private final String description;

        PredefinedPermissions(String resource, String action, String description) {
            this.resource = resource;
            this.action = action;
            this.description = description;
        }

        public String getResource() { return resource; }
        public String getAction() { return action; }
        public String getDescription() { return description; }
    }
}
