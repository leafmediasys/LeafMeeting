package com.app.leafmeeting.dtos;

import java.time.Instant;
import java.util.UUID;

public record ConfigurationResponse(
        String configKey,
        Object configValue,
        String description,
        UUID updatedBy,
        Instant updatedAt) {
}
