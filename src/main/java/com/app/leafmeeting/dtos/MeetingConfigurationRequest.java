package com.app.leafmeeting.dtos;

import jakarta.validation.constraints.Positive;

public record MeetingConfigurationRequest(
        @Positive Integer maxDurationMinutes,
        @Positive Long storageLimitBytes,
        @Positive Integer recordingLimitMinutes,
        @Positive Long recordingMaxSizeBytes,
        @Positive Integer recordingRetentionDays,
        Boolean allowScreenSharing,
        Boolean allowChat,
        Boolean allowParticipantAutoJoin) {
}
