package com.app.leafmeeting.dtos;

import com.app.leafmeeting.constants.enums.MeetingStatus;
import java.time.Instant;
import java.util.UUID;

public record MeetingResponse(
        UUID id,
        String meetingCode,
        String meetingName,
        String description,
        UUID hostUserId,
        Instant scheduledStart,
        Instant scheduledEnd,
        Instant actualStart,
        Instant actualEnd,
        MeetingStatus status,
        int maxParticipants,
        boolean recordingEnabled,
        Instant createdAt,
        Instant updatedAt) {
}
