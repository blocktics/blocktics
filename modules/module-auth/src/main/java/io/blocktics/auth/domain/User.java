package io.blocktics.auth.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "users")
public class User implements UserDetails {

    public User() {}

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private UUID id;
        private String username;
        private String email;
        private String passwordHash;
        private String firstName;
        private String lastName;
        private UserStatus status;
        private Instance instance;
        private List<Role> roles = new ArrayList<>();
        private LocalDateTime lastLoginAt;
        private LocalDateTime passwordChangedAt;
        private UUID organizationId;
        private String locale = "es";
        private String timezone;
        private Map<String, Object> profileData;
        private Map<String, Object> preferences;

        public Builder id(UUID id) { this.id = id; return this; }
        public Builder username(String username) { this.username = username; return this; }
        public Builder email(String email) { this.email = email; return this; }
        public Builder passwordHash(String passwordHash) { this.passwordHash = passwordHash; return this; }
        public Builder firstName(String firstName) { this.firstName = firstName; return this; }
        public Builder lastName(String lastName) { this.lastName = lastName; return this; }
        public Builder status(UserStatus status) { this.status = status; return this; }
        public Builder instance(Instance instance) { this.instance = instance; return this; }
        public Builder roles(List<Role> roles) { this.roles = roles != null ? new ArrayList<>(roles) : new ArrayList<>(); return this; }
        public Builder lastLoginAt(LocalDateTime lastLoginAt) { this.lastLoginAt = lastLoginAt; return this; }
        public Builder passwordChangedAt(LocalDateTime passwordChangedAt) { this.passwordChangedAt = passwordChangedAt; return this; }
        public Builder organizationId(UUID organizationId) { this.organizationId = organizationId; return this; }
        public Builder locale(String locale) { this.locale = locale; return this; }
        public Builder timezone(String timezone) { this.timezone = timezone; return this; }
        public Builder profileData(Map<String, Object> profileData) { this.profileData = profileData; return this; }
        public Builder preferences(Map<String, Object> preferences) { this.preferences = preferences; return this; }

        public User build() {
            User u = new User();
            u.id = this.id;
            u.username = this.username;
            u.email = this.email;
            u.passwordHash = this.passwordHash;
            u.firstName = this.firstName;
            u.lastName = this.lastName;
            u.status = this.status;
            u.instance = this.instance;
            u.roles = this.roles;
            u.lastLoginAt = this.lastLoginAt;
            u.passwordChangedAt = this.passwordChangedAt;
            u.organizationId = this.organizationId;
            u.locale = this.locale;
            u.timezone = this.timezone;
            u.profileData = this.profileData;
            u.preferences = this.preferences;
            return u;
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(unique = true, nullable = false)
    private String username;

    @Column(unique = true, nullable = false)
    private String email;

    @Column(nullable = false)
    private String passwordHash;

    @Column(nullable = false)
    private String firstName;

    @Column(nullable = false)
    private String lastName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private UserStatus status;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "instance_id")
    private Instance instance;

    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(
        name = "user_roles",
        joinColumns = @JoinColumn(name = "user_id"),
        inverseJoinColumns = @JoinColumn(name = "role_id")
    )
    private List<Role> roles = new ArrayList<>();

    /**
     * Permisos de los roles globales del usuario, cargados al autenticar (ADR-0057).
     * No se persisten: los calcula {@code UserAccessLoader}.
     */
    @Transient
    private java.util.HashSet<String> grantedPermissions = new java.util.HashSet<>();

    /** Versión de accesos con la que se calcularon {@link #grantedPermissions}; -1 = sin calcular. */
    @Transient
    private long accessVersion = -1;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "last_login_at")
    private LocalDateTime lastLoginAt;

    @Column(name = "password_changed_at")
    private LocalDateTime passwordChangedAt;

    @Column(name = "organization_id")
    private UUID organizationId;

    @Column(name = "locale", length = 10)
    private String locale = "es";

    @Column(name = "timezone", length = 50)
    private String timezone;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "profile_data", columnDefinition = "jsonb")
    private Map<String, Object> profileData;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "preferences", columnDefinition = "jsonb")
    private Map<String, Object> preferences;

    @PrePersist
    protected void prePersist() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void preUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public String getFirstName() { return firstName; }
    public void setFirstName(String firstName) { this.firstName = firstName; }
    public String getLastName() { return lastName; }
    public void setLastName(String lastName) { this.lastName = lastName; }
    public UserStatus getStatus() { return status; }
    public void setStatus(UserStatus status) { this.status = status; }
    public Instance getInstance() { return instance; }
    public void setInstance(Instance instance) { this.instance = instance; }
    public List<Role> getRoles() { return roles; }
    public java.util.Set<String> getGrantedPermissions() {
        return grantedPermissions != null ? java.util.Collections.unmodifiableSet(grantedPermissions) : java.util.Set.of();
    }
    public void setGrantedPermissions(java.util.Collection<String> permissions) {
        this.grantedPermissions = permissions != null ? new java.util.HashSet<>(permissions) : new java.util.HashSet<>();
    }
    public long getAccessVersion() { return accessVersion; }
    public void setAccessVersion(long accessVersion) { this.accessVersion = accessVersion; }
    public void setRoles(List<Role> roles) { this.roles = roles != null ? new ArrayList<>(roles) : new ArrayList<>(); }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public LocalDateTime getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(LocalDateTime lastLoginAt) { this.lastLoginAt = lastLoginAt; }
    public LocalDateTime getPasswordChangedAt() { return passwordChangedAt; }
    public void setPasswordChangedAt(LocalDateTime passwordChangedAt) { this.passwordChangedAt = passwordChangedAt; }
    public UUID getOrganizationId() { return organizationId; }
    public void setOrganizationId(UUID organizationId) { this.organizationId = organizationId; }
    public String getLocale() { return locale; }
    public void setLocale(String locale) { this.locale = locale; }
    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }
    public Map<String, Object> getProfileData() { return profileData; }
    public void setProfileData(Map<String, Object> profileData) { this.profileData = profileData; }
    public Map<String, Object> getPreferences() { return preferences; }
    public void setPreferences(Map<String, Object> preferences) { this.preferences = preferences; }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        List<GrantedAuthority> authorities = new ArrayList<>();
        for (Role role : roles) {
            authorities.add(new SimpleGrantedAuthority("ROLE_" + role.getName()));
        }
        if (grantedPermissions != null) {
            for (String permission : grantedPermissions) {
                authorities.add(new SimpleGrantedAuthority(permission));
            }
        }
        if (instance != null) {
            authorities.add(new SimpleGrantedAuthority("INSTANCE_" + instance.getId()));
        }
        return authorities;
    }

    @Override
    public String getPassword() { return passwordHash; }

    @Override
    public boolean isAccountNonExpired() { return true; }

    @Override
    public boolean isAccountNonLocked() { return status != UserStatus.LOCKED; }

    @Override
    public boolean isCredentialsNonExpired() { return true; }

    @Override
    public boolean isEnabled() { return status == UserStatus.ACTIVE; }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (obj == null || getClass() != obj.getClass()) return false;
        User that = (User) obj;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() { return Objects.hash(id); }

    @Override
    public String toString() {
        return "User{id=" + id + ", username='" + username + "', email='" + email + "', status=" + status + ", instance=" + (instance != null ? instance.getId() : null) + '}';
    }

    public enum UserStatus {
        ACTIVE, INACTIVE, LOCKED, PENDING_VERIFICATION
    }
}
