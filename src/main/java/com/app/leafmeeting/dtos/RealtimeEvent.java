package com.app.leafmeeting.dtos;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record RealtimeEvent(
        String eventType,
        UUID meetingId,
        String actorUserId,
        Map<String, Object> payload,
        Instant occurredAt) {
}
