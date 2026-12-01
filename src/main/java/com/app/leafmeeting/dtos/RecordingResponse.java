package com.app.leafmeeting.dtos;

import com.app.leafmeeting.constants.enums.RecordingStatus;
import java.time.Instant;
import java.util.UUID;

public record RecordingResponse(
        UUID id,
        UUID meetingId,
        UUID meetingSessionId,
        RecordingStatus recordingStatus,
        Instant startedAt,
        Instant completedAt,
        Instant expiresAt,
        long fileSize,
        int durationSeconds) {
}
