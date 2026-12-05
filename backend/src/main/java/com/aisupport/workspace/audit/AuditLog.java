package com.aisupport.workspace.audit;

import com.aisupport.workspace.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.Objects;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One append-only audit entry (FR-AUD-1..3). Hibernate never issues UPDATEs for it, and {@link AuditLogRepository}
 * offers no delete. The actor is a plain user ID rather than a relation, so writing an entry never loads a user.
 */
@Entity
@Table(name = "audit_logs")
@Immutable
public class AuditLog extends BaseEntity {

    @Column(name = "actor_user_id")
    private Long actorUserId;

    @Enumerated(EnumType.STRING)
    @Column(name = "actor_type", nullable = false, length = 10)
    private ActorType actorType;

    @Column(nullable = false, length = 50)
    private String action;

    @Column(name = "entity_type", nullable = false, length = 30)
    private String entityType;

    @Column(name = "entity_id")
    private Long entityId;

    /** A JSON object. Must never contain secrets or passwords (FR-AUD-2). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private String details;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    protected AuditLog() {
        // for JPA
    }

    public AuditLog(ActorType actorType, Long actorUserId, String action, String entityType, Long entityId,
                    String details, String ipAddress) {
        this.actorType = Objects.requireNonNull(actorType, "actorType");
        this.actorUserId = actorUserId;
        this.action = Objects.requireNonNull(action, "action");
        this.entityType = Objects.requireNonNull(entityType, "entityType");
        this.entityId = entityId;
        this.details = details;
        this.ipAddress = ipAddress;
    }

    public Long getActorUserId() {
        return actorUserId;
    }

    public ActorType getActorType() {
        return actorType;
    }

    public String getAction() {
        return action;
    }

    public String getEntityType() {
        return entityType;
    }

    public Long getEntityId() {
        return entityId;
    }

    public String getDetails() {
        return details;
    }

    public String getIpAddress() {
        return ipAddress;
    }
}
