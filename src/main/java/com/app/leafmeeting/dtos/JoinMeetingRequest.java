package com.app.leafmeeting.dtos;

import jakarta.validation.constraints.Size;

public record JoinMeetingRequest(
        @Size(max = 50) String deviceType) {
}
