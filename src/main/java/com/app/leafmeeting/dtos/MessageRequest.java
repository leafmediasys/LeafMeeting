package com.app.leafmeeting.dtos;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;

public record MessageRequest(
        @NotBlank @Size(max = 30) String messageType,
        Map<String, Object> content,
        List<Map<String, Object>> attachments) {
}
