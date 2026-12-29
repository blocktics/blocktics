package io.blocktics.initializer.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(
    name = "site_initializer_executions",
    uniqueConstraints = @UniqueConstraint(
        name = "uq_site_init_exec_instance_handler",
        columnNames = {"instance_id", "handler_id"}
    )
)
public class SiteInitializerExecution {

    public enum Status {
        SUCCESS, FAILED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @Column(name = "handler_id", nullable = false, length = 150)
    private String handlerId;

    @Column(name = "handler_version", nullable = false, length = 50)
    private String handlerVersion;

    @Column(name = "blueprint_id", length = 100)
    private String blueprintId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private Status status = Status.SUCCESS;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "executed_at", nullable = false)
    private OffsetDateTime executedAt = OffsetDateTime.now();

    protected SiteInitializerExecution() {}

    public static SiteInitializerExecution success(UUID instanceId, String handlerId, String version, String blueprintId) {
        SiteInitializerExecution exec = new SiteInitializerExecution();
        exec.instanceId = instanceId;
        exec.handlerId = handlerId;
        exec.handlerVersion = version;
        exec.blueprintId = blueprintId;
        exec.status = Status.SUCCESS;
        exec.executedAt = OffsetDateTime.now();
        return exec;
    }

    public static SiteInitializerExecution failed(UUID instanceId, String handlerId, String version, String blueprintId, String error) {
        SiteInitializerExecution exec = new SiteInitializerExecution();
        exec.instanceId = instanceId;
        exec.handlerId = handlerId;
        exec.handlerVersion = version;
        exec.blueprintId = blueprintId;
        exec.status = Status.FAILED;
        exec.errorMessage = error;
        exec.executedAt = OffsetDateTime.now();
        return exec;
    }

    /** Vuelca el resultado de una nueva ejecución: hay un solo registro por instancia y handler. */
    public SiteInitializerExecution updateFrom(SiteInitializerExecution latest) {
        this.handlerVersion = latest.handlerVersion;
        this.blueprintId = latest.blueprintId;
        this.status = latest.status;
        this.errorMessage = latest.errorMessage;
        this.executedAt = latest.executedAt;
        return this;
    }

    public UUID getId() { return id; }
    public UUID getInstanceId() { return instanceId; }
    public String getHandlerId() { return handlerId; }
    public String getHandlerVersion() { return handlerVersion; }
    public String getBlueprintId() { return blueprintId; }
    public Status getStatus() { return status; }
    public String getErrorMessage() { return errorMessage; }
    public OffsetDateTime getExecutedAt() { return executedAt; }
}
