package com.app.leafmeeting.dtos;

import com.app.leafmeeting.constants.enums.InvitationStatus;
import java.time.Instant;
import java.util.UUID;

public record InvitationResponse(
        UUID id,
        UUID meetingId,
        UUID invitedByUserId,
        UUID invitedUserId,
        String invitationCode,
        InvitationStatus responseStatus,
        Instant sentAt,
        Instant respondedAt) {
}
