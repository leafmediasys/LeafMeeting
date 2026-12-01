package com.app.leafmeeting.dtos;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CreateMeetingRequest(
        @NotBlank @Size(max = 255) String meetingName,
        String description,
        Instant scheduledStart,
        Instant scheduledEnd,
        @Min(1) @Max(10000) Integer maxParticipants,
        Boolean recordingEnabled,
        @Size(max = 100) List<@NotNull UUID> invitedUserIds,
        Boolean allowScreenSharing,
        Boolean allowChat,
        Boolean allowParticipantAutoJoin) {
}
