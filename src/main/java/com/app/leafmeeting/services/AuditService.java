package com.app.leafmeeting.services;

import com.app.leafmeeting.constants.enums.AuditAction;
import com.app.leafmeeting.constants.enums.AuditActorRole;
import com.app.leafmeeting.constants.enums.AuditEntityType;
import com.app.leafmeeting.dtos.AuditTrailResponse;
import com.app.leafmeeting.dtos.PageResponse;
import com.app.leafmeeting.models.AuditTrail;
import com.app.leafmeeting.repositories.rdbms.AuditTrailRepository;
import com.app.leafmeeting.repositories.rdbms.UserRepository;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
public class AuditService {

    private final AuditTrailRepository auditRepository;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;

    public AuditService(
            AuditTrailRepository auditRepository,
            UserRepository userRepository,
            ObjectMapper objectMapper) {
        this.auditRepository = auditRepository;
        this.userRepository = userRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public PageResponse<AuditTrailResponse> search(
            AuditEntityType entityType,
            String entityId,
            AuditAction action,
            UUID performedBy,
            int page,
            int size) {
        String normalizedEntityId = entityId == null || entityId.isBlank() ? null : entityId.trim();
        Page<AuditTrail> audits = auditRepository.search(
                entityType,
                normalizedEntityId,
                action,
                performedBy,
                PageRequest.of(
                        page,
                        size,
                        Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))));
        return new PageResponse<>(
                audits.getContent().stream().map(this::toResponse).toList(),
                audits.getNumber(),
                audits.getSize(),
                audits.getTotalElements(),
                audits.getTotalPages());
    }

    @Transactional
    public AuditTrail record(
            AuditEntityType entityType,
            String entityId,
            AuditAction action,
            UUID performedBy,
            AuditActorRole performedAs,
            UUID meetingId,
            UUID participantId,
            String ipAddress,
            String userAgent,
            Object oldValue,
            Object newValue,
            Object metadata,
            UUID correlationId) {
        if (entityType == null || entityId == null || entityId.isBlank() || action == null) {
            throw new AuthException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_AUDIT_RECORD",
                    "Audit entity type, entity ID, and action are required");
        }
        AuditTrail audit = new AuditTrail();
        audit.entityType = entityType;
        audit.entityId = entityId.trim();
        audit.action = action;
        audit.performedBy = performedBy == null
                ? null
                : userRepository.findById(performedBy)
                        .orElseThrow(() -> new AuthException(
                                HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "Audit actor was not found"));
        audit.performedAs = performedAs;
        audit.meetingId = meetingId;
        audit.participantId = participantId;
        audit.ipAddress = ipAddress;
        audit.userAgent = userAgent;
        audit.oldValue = serialize(oldValue);
        audit.newValue = serialize(newValue);
        audit.metadata = serialize(metadata);
        audit.correlationId = correlationId;
        return auditRepository.save(audit);
    }

    private AuditTrailResponse toResponse(AuditTrail audit) {
        return new AuditTrailResponse(
                audit.id,
                audit.auditId,
                audit.entityType,
                audit.entityId,
                audit.action,
                audit.performedBy == null ? null : audit.performedBy.id,
                audit.performedAs,
                audit.meetingId,
                audit.participantId,
                audit.ipAddress,
                deserialize(audit.oldValue),
                deserialize(audit.newValue),
                deserialize(audit.metadata),
                audit.correlationId,
                audit.createdAt);
    }

    private String serialize(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JacksonException exception) {
            throw new IllegalArgumentException("Audit value could not be serialized as JSON", exception);
        }
    }

    private Object deserialize(String value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.readValue(value, Object.class);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Stored audit value is not valid JSON", exception);
        }
    }
}
