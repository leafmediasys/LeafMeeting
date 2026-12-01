package com.app.leafmeeting.dtos;

public record MeetingDefaultsResponse(
        boolean recordingEnabled,
        boolean allowScreenSharing,
        boolean allowChat,
        boolean allowParticipantAutoJoin,
        Integer maxDurationMinutes,
        Long storageLimitBytes,
        Integer recordingLimitMinutes,
        Long recordingMaxSizeBytes,
        Integer recordingRetentionDays) {
}
