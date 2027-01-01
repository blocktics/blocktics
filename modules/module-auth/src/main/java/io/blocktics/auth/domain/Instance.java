package io.blocktics.auth.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "instances")
public class Instance {

    private static final String DEFAULT_NAME = "Instancia por Defecto";

    public Instance() {}

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private UUID id;
        private String domain;
        private String name;
        private String description;
        private InstanceStatus status;
        private User owner;
        private List<User> users = new ArrayList<>();
        private LocalDateTime deactivatedAt;
        private String config;

        public Builder id(UUID id) { this.id = id; return this; }
        public Builder domain(String domain) { this.domain = domain; return this; }
        public Builder name(String name) { this.name = name; return this; }
        public Builder description(String description) { this.description = description; return this; }
        public Builder status(InstanceStatus status) { this.status = status; return this; }
        public Builder owner(User owner) { this.owner = owner; return this; }
        public Builder users(List<User> users) { this.users = users != null ? new ArrayList<>(users) : new ArrayList<>(); return this; }
        public Builder deactivatedAt(LocalDateTime deactivatedAt) { this.deactivatedAt = deactivatedAt; return this; }
        public Builder config(String config) { this.config = config; return this; }

        public Instance build() {
            Instance i = new Instance();
            i.id = this.id;
            i.domain = this.domain;
            i.name = this.name;
            i.description = this.description;
            i.status = this.status;
            i.owner = this.owner;
            i.users = this.users;
            i.deactivatedAt = this.deactivatedAt;
            i.config = this.config;
            return i;
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(unique = true, nullable = false)
    private String domain;

    @Column(nullable = false)
    private String name;

    @Column(length = 1000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private InstanceStatus status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id")
    private User owner;

    @OneToMany(mappedBy = "instance", cascade = CascadeType.ALL)
    private List<User> users = new ArrayList<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "deactivated_at")
    private LocalDateTime deactivatedAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private String config;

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
    public String getDomain() { return domain; }
    public void setDomain(String domain) { this.domain = domain; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    /** Conserva el nombre genérico de las migraciones o del arranque: nadie le ha puesto el de su proyecto. */
    public boolean hasSeededName() {
        return name == null || name.isBlank() || "Default Instance".equals(name) || DEFAULT_NAME.equals(name);
    }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public InstanceStatus getStatus() { return status; }
    public void setStatus(InstanceStatus status) { this.status = status; }
    public User getOwner() { return owner; }
    public void setOwner(User owner) { this.owner = owner; }
    public List<User> getUsers() { return users; }
    public void setUsers(List<User> users) { this.users = users != null ? new ArrayList<>(users) : new ArrayList<>(); }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public LocalDateTime getDeactivatedAt() { return deactivatedAt; }
    public void setDeactivatedAt(LocalDateTime deactivatedAt) { this.deactivatedAt = deactivatedAt; }
    public String getConfig() { return config; }
    public void setConfig(String config) { this.config = config; }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (obj == null || getClass() != obj.getClass()) return false;
        Instance that = (Instance) obj;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() { return Objects.hash(id); }

    @Override
    public String toString() {
        return "Instance{id=" + id + ", domain='" + domain + "', name='" + name + "', status=" + status + ", owner=" + (owner != null ? owner.getId() : null) + '}';
    }

    public enum InstanceStatus {
        ACTIVE, INACTIVE, SUSPENDED, PENDING
    }

    public static Instance createDefaultInstance() {
        return Instance.builder()
            .domain("default")
            .name(DEFAULT_NAME)
            .description("Instancia de desarrollo por defecto")
            .status(InstanceStatus.ACTIVE)
            .build();
    }
}
