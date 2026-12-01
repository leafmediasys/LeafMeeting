package com.app.leafmeeting.dtos;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record AdmitParticipantRequest(@NotNull UUID participantId) {}
