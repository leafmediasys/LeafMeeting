package com.app.leafmeeting.dtos;

import com.app.leafmeeting.constants.enums.AuditAction;
import com.app.leafmeeting.constants.enums.AuditActorRole;
import com.app.leafmeeting.constants.enums.AuditEntityType;
import java.time.Instant;
import java.util.UUID;

public record AuditTrailResponse(
        Long id,
        UUID auditId,
        AuditEntityType entityType,
        String entityId,
        AuditAction action,
        UUID performedBy,
        AuditActorRole performedAs,
        UUID meetingId,
        UUID participantId,
        String ipAddress,
        Object oldValue,
        Object newValue,
        Object metadata,
        UUID correlationId,
        Instant createdAt) {
}
