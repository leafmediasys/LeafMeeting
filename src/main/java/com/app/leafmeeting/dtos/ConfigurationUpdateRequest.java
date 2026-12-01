package com.app.leafmeeting.dtos;

import jakarta.validation.constraints.NotEmpty;
import java.util.Map;

public record ConfigurationUpdateRequest(@NotEmpty Map<String, Object> configurations) {
}
