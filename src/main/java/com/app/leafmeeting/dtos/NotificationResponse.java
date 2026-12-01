package com.app.leafmeeting.dtos;

import java.time.Instant;
import java.util.Map;

public record NotificationResponse(
        String id,
        String userId,
        String type,
        String title,
        String message,
        Map<String, Object> reference,
        boolean read,
        Instant createdAt,
        Instant readAt) {
}
