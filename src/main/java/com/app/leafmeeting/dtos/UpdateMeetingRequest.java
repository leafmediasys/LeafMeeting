package com.app.leafmeeting.dtos;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public record UpdateMeetingRequest(
        @Size(max = 255) String meetingName,
        String description,
        Instant scheduledStart,
        Instant scheduledEnd,
        @Min(1) @Max(10000) Integer maxParticipants,
        Boolean recordingEnabled) {
}
