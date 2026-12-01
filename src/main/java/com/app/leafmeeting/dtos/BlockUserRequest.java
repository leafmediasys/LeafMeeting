package com.app.leafmeeting.dtos;

import com.app.leafmeeting.constants.enums.BlockType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public record BlockUserRequest(
        @Size(max = 2000) String reason,
        @NotNull BlockType blockType,
        Instant expiresAt) {
}
