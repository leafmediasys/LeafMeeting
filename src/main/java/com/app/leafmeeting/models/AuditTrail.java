package com.app.leafmeeting.models;

import com.app.leafmeeting.constants.enums.AuditAction;
import com.app.leafmeeting.constants.enums.AuditActorRole;
import com.app.leafmeeting.constants.enums.AuditEntityType;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "audit_trail", indexes = {
        @Index(name = "idx_audit_entity", columnList = "entity_type, entity_id, created_at"),
        @Index(name = "idx_audit_user", columnList = "performed_by, created_at"),
        @Index(name = "idx_audit_meeting", columnList = "meeting_id, created_at"),
        @Index(name = "idx_audit_action", columnList = "action, created_at")
}, uniqueConstraints = @UniqueConstraint(name = "uq_audit_id", columnNames = "audit_id"))
public class AuditTrail {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    public Long id;

    @Column(name = "audit_id", nullable = false, updatable = false)
    public UUID auditId = UUID.randomUUID();

    @Column(name = "entity_type", nullable = false, length = 50)
    @Enumerated(EnumType.STRING)
    public AuditEntityType entityType;

    @Column(name = "entity_id", nullable = false, length = 100)
    public String entityId;

    @Column(name = "action", nullable = false, length = 100)
    @Enumerated(EnumType.STRING)
    public AuditAction action;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "performed_by")
    public User performedBy;

    @Column(name = "performed_as", length = 30)
    @Enumerated(EnumType.STRING)
    public AuditActorRole performedAs;

    @Column(name = "meeting_id")
    public UUID meetingId;

    @Column(name = "participant_id")
    public UUID participantId;

    @Column(name = "ip_address", length = 45)
    public String ipAddress;

    @Column(name = "user_agent", columnDefinition = "TEXT")
    public String userAgent;

    @Column(name = "old_value", columnDefinition = "json")
    public String oldValue;

    @Column(name = "new_value", columnDefinition = "json")
    public String newValue;

    @Column(name = "metadata", columnDefinition = "json")
    public String metadata;

    @Column(name = "correlation_id")
    public UUID correlationId;

    @Column(name = "created_at", nullable = false, updatable = false)
    public Instant createdAt;

    @PrePersist
    void onCreate() {
        if (auditId == null) {
            auditId = UUID.randomUUID();
        }
        createdAt = Instant.now();
    }
}
