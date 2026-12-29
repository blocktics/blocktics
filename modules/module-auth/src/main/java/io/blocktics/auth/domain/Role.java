package io.blocktics.auth.domain;

import jakarta.persistence.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "roles")
public class Role {

    public Role() {}

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private UUID id;
        private String name;
        private String description;
        private Integer level;
        private RoleScope scope = RoleScope.GLOBAL;
        private List<User> users = new ArrayList<>();
        private List<Permission> permissions = new ArrayList<>();

        public Builder id(UUID id) { this.id = id; return this; }
        public Builder name(String name) { this.name = name; return this; }
        public Builder description(String description) { this.description = description; return this; }
        public Builder level(Integer level) { this.level = level; return this; }
        public Builder scope(RoleScope scope) { this.scope = scope != null ? scope : RoleScope.GLOBAL; return this; }
        public Builder users(List<User> users) { this.users = users != null ? new ArrayList<>(users) : new ArrayList<>(); return this; }
        public Builder permissions(List<Permission> permissions) { this.permissions = permissions != null ? new ArrayList<>(permissions) : new ArrayList<>(); return this; }

        public Role build() {
            Role r = new Role();
            r.id = this.id;
            r.name = this.name;
            r.description = this.description;
            r.level = this.level;
            r.scope = this.scope;
            r.users = this.users;
            r.permissions = this.permissions;
            return r;
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Único entre roles globales y dentro de cada instancia (ver V34). */
    @Column(nullable = false)
    private String name;

    /**
     * Instancia dueña del rol. {@code null} = rol global (roles del sistema), visible en todas las instancias.
     */
    @Column(name = "instance_id")
    private UUID instanceId;

    @Column(nullable = false)
    private String description;

    @Column(nullable = false)
    private Integer level;

    /**
     * Ámbito funcional del rol:
     *   - {@link RoleScope#GLOBAL}: aplica a toda la instancia/plataforma (asignado en {@code user_roles}).
     *   - {@link RoleScope#SITE}: rol de sitio reutilizable (asignado por sitio en {@code user_site_roles}).
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RoleScope scope = RoleScope.GLOBAL;

    @ManyToMany(mappedBy = "roles")
    private List<User> users = new ArrayList<>();

    @ManyToMany
    @JoinTable(
        name = "role_permissions",
        joinColumns = @JoinColumn(name = "role_id"),
        inverseJoinColumns = @JoinColumn(name = "permission_id")
    )
    private List<Permission> permissions = new ArrayList<>();

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }
    public boolean isGlobal() { return instanceId == null; }
    /** true si el rol es visible/asignable en la instancia dada (global o de esa instancia). */
    public boolean isVisibleIn(UUID instance) { return instanceId == null || instanceId.equals(instance); }
    public Integer getLevel() { return level; }
    public void setLevel(Integer level) { this.level = level; }
    public RoleScope getScope() { return scope != null ? scope : RoleScope.GLOBAL; }
    public void setScope(RoleScope scope) { this.scope = scope != null ? scope : RoleScope.GLOBAL; }
    public boolean isSiteRole() { return getScope() == RoleScope.SITE; }
    public boolean isGlobalScope() { return getScope() == RoleScope.GLOBAL; }
    public List<User> getUsers() { return users; }
    public void setUsers(List<User> users) { this.users = users != null ? new ArrayList<>(users) : new ArrayList<>(); }
    public List<Permission> getPermissions() { return permissions; }
    public void setPermissions(List<Permission> permissions) { this.permissions = permissions != null ? new ArrayList<>(permissions) : new ArrayList<>(); }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (obj == null || getClass() != obj.getClass()) return false;
        Role that = (Role) obj;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() { return Objects.hash(id); }

    @Override
    public String toString() {
        return "Role{id=" + id + ", name='" + name + "', level=" + level + ", permissions=" + (permissions != null ? permissions.size() : 0) + '}';
    }

    /** Prefijo que Spring Security agrega a las authorities. Los nombres en BD NO lo llevan. */
    public static final String AUTHORITY_PREFIX = "ROLE_";

    /**
     * Nombre canónico tal como se guarda en la tabla {@code roles}: sin prefijo {@code ROLE_},
     * sin espacios en los extremos y en mayúsculas. Acepta ambas formas ("SUPER_ADMIN" o "ROLE_SUPER_ADMIN").
     */
    public static String canonicalName(String name) {
        if (name == null) return null;
        String n = name.trim().toUpperCase(java.util.Locale.ROOT);
        while (n.startsWith(AUTHORITY_PREFIX)) {
            n = n.substring(AUTHORITY_PREFIX.length());
        }
        return n;
    }

    /** true si el nombre (con o sin prefijo) corresponde a SUPER_ADMIN. */
    public static boolean isSuperAdminName(String name) {
        return PredefinedRoles.SUPER_ADMIN.name().equals(canonicalName(name));
    }

    /** true si el nombre (con o sin prefijo) es uno de los roles predefinidos del sistema. */
    public static boolean isSystemRoleName(String name) {
        String canonical = canonicalName(name);
        if (canonical == null) return false;
        for (PredefinedRoles r : PredefinedRoles.values()) {
            if (r.name().equals(canonical)) return true;
        }
        return false;
    }

    public boolean isSuperAdmin() { return isSuperAdminName(name); }

    public boolean isSystemRole() { return isSystemRoleName(name); }

    public enum RoleScope {
        GLOBAL,
        SITE
    }

    public enum PredefinedRoles {
        SUPER_ADMIN("Super Administrador", 100, RoleScope.GLOBAL),
        ADMIN("Administrador", 80, RoleScope.GLOBAL),
        INSTANCE_MANAGER("Gestor de Instancia", 60, RoleScope.GLOBAL),
        USER_MANAGER("Gestor de Usuarios", 50, RoleScope.GLOBAL),
        EDITOR("Editor", 40, RoleScope.GLOBAL),
        VIEWER("Visualizador", 20, RoleScope.GLOBAL),
        GUEST("Invitado", 10, RoleScope.GLOBAL),
        SITE_ADMIN("Administrador de Sitio", 70, RoleScope.SITE),
        SITE_EDITOR("Editor de Sitio", 40, RoleScope.SITE),
        SITE_MEMBER("Miembro de Sitio", 20, RoleScope.SITE);

        private final String description;
        private final int level;
        private final RoleScope scope;

        PredefinedRoles(String description, int level, RoleScope scope) {
            this.description = description;
            this.level = level;
            this.scope = scope;
        }

        public String getDescription() { return description; }
        public int getLevel() { return level; }
        public RoleScope getScope() { return scope; }
    }
}
