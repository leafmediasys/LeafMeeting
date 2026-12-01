package com.app.leafmeeting.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.app.leafmeeting.constants.enums.AuditAction;
import com.app.leafmeeting.constants.enums.AuditEntityType;
import com.app.leafmeeting.dtos.AuditTrailResponse;
import com.app.leafmeeting.models.AuditTrail;
import com.app.leafmeeting.repositories.rdbms.AuditTrailRepository;
import com.app.leafmeeting.repositories.rdbms.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import tools.jackson.databind.json.JsonMapper;

class AuditServiceTest {

    @Test
    void searchAppliesFiltersAndMapsStoredJsonValues() {
        AuditTrailRepository auditRepository = mock(AuditTrailRepository.class);
        UUID actorId = UUID.randomUUID();
        AuditTrail audit = new AuditTrail();
        audit.id = 7L;
        audit.auditId = UUID.randomUUID();
        audit.entityType = AuditEntityType.MEETING;
        audit.entityId = "meeting-1";
        audit.action = AuditAction.CREATED;
        audit.oldValue = "{\"status\":\"SCHEDULED\"}";
        audit.newValue = "{\"status\":\"LIVE\"}";
        audit.createdAt = Instant.now();
        when(auditRepository.search(
                        eq(AuditEntityType.MEETING),
                        eq("meeting-1"),
                        eq(AuditAction.CREATED),
                        eq(actorId),
                        any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(audit)));
        AuditService service = new AuditService(
                auditRepository, mock(UserRepository.class), JsonMapper.builder().build());

        var response = service.search(
                AuditEntityType.MEETING, " meeting-1 ", AuditAction.CREATED, actorId, 0, 20);

        assertEquals(1, response.totalElements());
        AuditTrailResponse result = response.content().getFirst();
        assertEquals("SCHEDULED", ((java.util.Map<?, ?>) result.oldValue()).get("status"));
        assertEquals("LIVE", ((java.util.Map<?, ?>) result.newValue()).get("status"));
        verify(auditRepository).search(
                eq(AuditEntityType.MEETING),
                eq("meeting-1"),
                eq(AuditAction.CREATED),
                eq(actorId),
                any(PageRequest.class));
    }

    @Test
    void recordSerializesValuesAndSavesActorContext() {
        AuditTrailRepository auditRepository = mock(AuditTrailRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        UUID meetingId = UUID.randomUUID();
        when(auditRepository.save(any(AuditTrail.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        AuditService service = new AuditService(
                auditRepository, userRepository, JsonMapper.builder().build());

        AuditTrail saved = service.record(
                AuditEntityType.MEETING,
                meetingId.toString(),
                AuditAction.CREATED,
                null,
                null,
                meetingId,
                null,
                null,
                null,
                null,
                java.util.Map.of("status", "SCHEDULED"),
                null,
                null);

        assertEquals("{\"status\":\"SCHEDULED\"}", saved.newValue);
        assertEquals(meetingId, saved.meetingId);
        verify(auditRepository).save(any(AuditTrail.class));
    }
}
