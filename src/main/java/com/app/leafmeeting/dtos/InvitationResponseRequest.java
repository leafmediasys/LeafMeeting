package com.app.leafmeeting.dtos;

import com.app.leafmeeting.constants.enums.InvitationDecision;
import jakarta.validation.constraints.NotNull;

public record InvitationResponseRequest(
        @NotNull InvitationDecision responseStatus) {
}
