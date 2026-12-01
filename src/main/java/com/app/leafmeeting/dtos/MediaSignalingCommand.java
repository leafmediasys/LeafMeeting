package com.app.leafmeeting.dtos;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Map;
import java.util.UUID;

public record MediaSignalingCommand(
        @NotBlank @Pattern(regexp = "[a-z][a-z0-9._-]{0,39}") String signalType,
        @NotNull UUID recipientUserId,
        @Size(max = 50) Map<String, Object> payload) {
}
