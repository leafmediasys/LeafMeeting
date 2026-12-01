package com.app.leafmeeting.dtos;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;

public record RealtimeCommand(
        @NotBlank @Size(max = 40) String eventType,
        @Size(max = 50) Map<String, Object> payload) {
}
