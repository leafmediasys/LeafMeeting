package com.app.leafmeeting.repositories.rdbms;

import com.app.leafmeeting.constants.enums.AuditAction;
import com.app.leafmeeting.constants.enums.AuditEntityType;
import com.app.leafmeeting.models.AuditTrail;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.repository.Repository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuditTrailRepository extends Repository<AuditTrail, Long> {

    AuditTrail save(AuditTrail auditTrail);

    Page<AuditTrail> findAllByEntityTypeAndEntityIdOrderByCreatedAtDesc(
            AuditEntityType entityType, String entityId, Pageable pageable);

    Page<AuditTrail> findAllByPerformedBy_IdOrderByCreatedAtDesc(UUID userId, Pageable pageable);

    Page<AuditTrail> findAllByMeetingIdOrderByCreatedAtDesc(UUID meetingId, Pageable pageable);

    Page<AuditTrail> findAllByActionOrderByCreatedAtDesc(AuditAction action, Pageable pageable);

    @EntityGraph(attributePaths = "performedBy")
    @Query("""
            select audit from AuditTrail audit
            where (:entityType is null or audit.entityType = :entityType)
              and (:entityId is null or audit.entityId = :entityId)
              and (:action is null or audit.action = :action)
              and (:performedBy is null or audit.performedBy.id = :performedBy)
            """)
    Page<AuditTrail> search(
            @Param("entityType") AuditEntityType entityType,
            @Param("entityId") String entityId,
            @Param("action") AuditAction action,
            @Param("performedBy") UUID performedBy,
            Pageable pageable);
}
