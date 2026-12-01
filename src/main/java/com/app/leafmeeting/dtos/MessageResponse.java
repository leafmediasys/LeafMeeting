package com.app.leafmeeting.dtos;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record MessageResponse(
        String id,
        String meetingId,
        String senderUserId,
        String senderName,
        String senderParticipantId,
        String messageType,
        Map<String, Object> content,
        List<Map<String, Object>> attachments,
        Instant createdAt,
        Instant editedAt) {
}
