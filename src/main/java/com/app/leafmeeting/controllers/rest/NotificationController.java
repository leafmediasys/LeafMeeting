package com.app.leafmeeting.controllers.rest;

import com.app.leafmeeting.dtos.NotificationResponse;
import com.app.leafmeeting.dtos.PageResponse;
import com.app.leafmeeting.services.AuthException;
import com.app.leafmeeting.services.NotificationService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public PageResponse<NotificationResponse> list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            Principal principal) {
        return notificationService.list(userId(principal), page, size);
    }

    @PutMapping("/{id}/read")
    public NotificationResponse markRead(@PathVariable String id, Principal principal) {
        return notificationService.markRead(id, userId(principal));
    }

    private UUID userId(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new AuthException(
                    HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "Authentication is required");
        }
        try {
            return UUID.fromString(principal.getName());
        } catch (IllegalArgumentException exception) {
            throw new AuthException(
                    HttpStatus.UNAUTHORIZED, "INVALID_AUTHENTICATED_USER", "Authenticated user identity is invalid");
        }
    }
}
