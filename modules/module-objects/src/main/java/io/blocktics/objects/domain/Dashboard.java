package io.blocktics.objects.domain;

import io.blocktics.platform.persistence.BaseEntity;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Tablero configurable: una cuadrícula de bloques (cifras, gráficas, listas) sobre Objetos Dinámicos y Flujos.
 * {@code scope = site}: se filtra por el sitio activo del panel; {@code global}: siempre muestra todos los sitios.
 */
@Entity
@Table(name = "dashboards")
public class Dashboard extends BaseEntity {

    public static final String SCOPE_SITE = "site";
    public static final String SCOPE_GLOBAL = "global";

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @Column(name = "code", nullable = false, length = 100)
    private String code;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "description", columnDefinition = "text")
    private String description;

    @Column(name = "scope", nullable = false, length = 20)
    private String scope = SCOPE_SITE;

    @Column(name = "menu", nullable = false)
    private boolean menu = true;

    @Column(name = "position", nullable = false)
    private int position = 0;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "blocks", nullable = false, columnDefinition = "jsonb")
    private List<Map<String, Object>> blocks = new ArrayList<>();

    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = SCOPE_GLOBAL.equals(scope) ? SCOPE_GLOBAL : SCOPE_SITE; }
    public boolean isGlobal() { return SCOPE_GLOBAL.equals(scope); }
    public boolean isMenu() { return menu; }
    public void setMenu(boolean menu) { this.menu = menu; }
    public int getPosition() { return position; }
    public void setPosition(int position) { this.position = position; }
    public List<Map<String, Object>> getBlocks() { return blocks; }
    public void setBlocks(List<Map<String, Object>> blocks) { this.blocks = blocks != null ? new ArrayList<>(blocks) : new ArrayList<>(); }
}
