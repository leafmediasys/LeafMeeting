package com.app.leafmeeting.dtos;

import com.app.leafmeeting.constants.enums.AdmissionStatus;
import com.app.leafmeeting.constants.enums.InvitationStatus;
import com.app.leafmeeting.constants.enums.ParticipantRole;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

public record ParticipantResponse(
        UUID id,
        UUID userId,
        @JsonProperty("userName") String userName,
        ParticipantRole participantRole,
        InvitationStatus invitationStatus,
        AdmissionStatus admissionStatus,
        Instant joinedAt,
        Instant leftAt) {}
