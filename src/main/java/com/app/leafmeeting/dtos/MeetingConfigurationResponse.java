package com.app.leafmeeting.dtos;

import java.time.Instant;
import java.util.UUID;

public record MeetingConfigurationResponse(
        UUID id,
        UUID meetingId,
        Integer maxDurationMinutes,
        Long storageLimitBytes,
        Integer recordingLimitMinutes,
        Long recordingMaxSizeBytes,
        Integer recordingRetentionDays,
        Boolean allowScreenSharing,
        Boolean allowChat,
        Boolean allowParticipantAutoJoin,
        Instant updatedAt) {
}
