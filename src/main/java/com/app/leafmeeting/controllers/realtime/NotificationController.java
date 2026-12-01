package com.app.leafmeeting.controllers.realtime;

import com.app.leafmeeting.dtos.NotificationResponse;
import com.app.leafmeeting.dtos.RealtimeCommand;
import com.app.leafmeeting.dtos.RealtimeEvent;
import com.app.leafmeeting.services.AuthException;
import com.app.leafmeeting.services.NotificationService;
import jakarta.validation.Valid;
import java.security.Principal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

@Controller("realtimeNotificationController")
public class NotificationController {

    private final NotificationService notificationService;
    private final SimpMessagingTemplate messagingTemplate;

    public NotificationController(
            NotificationService notificationService,
            SimpMessagingTemplate messagingTemplate) {
        this.notificationService = notificationService;
        this.messagingTemplate = messagingTemplate;
    }

    @MessageMapping("/notifications/read")
    public void markRead(
            @Valid @Payload RealtimeCommand command,
            Principal principal) {
        UUID userId = userId(principal);
        String notificationId = command.payload() != null ? (String) command.payload().get("notificationId") : null;
        if (notificationId != null && !notificationId.isBlank()) {
            NotificationResponse response = notificationService.markRead(notificationId, userId);
            RealtimeEvent event = new RealtimeEvent(
                    "NOTIFICATION_READ",
                    null,
                    userId.toString(),
                    Map.of("notification", response),
                    Instant.now());
            messagingTemplate.convertAndSendToUser(
                    userId.toString(),
                    "/queue/notifications",
                    event);
        }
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
                    HttpStatus.UNAUTHORIZED,
                    "INVALID_AUTHENTICATED_USER",
                    "Authenticated user identity is invalid");
        }
    }
}
