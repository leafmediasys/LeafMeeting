package com.app.leafmeeting.controllers.realtime;

import com.app.leafmeeting.dtos.RealtimeCommand;
import com.app.leafmeeting.dtos.RealtimeEvent;
import com.app.leafmeeting.services.AuthException;
import jakarta.validation.Valid;
import java.security.Principal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

@Controller
public class ModerationController {

    private final SimpMessagingTemplate messagingTemplate;

    public ModerationController(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    @MessageMapping("/meetings/{meetingId}/moderation")
    public void moderation(
            @DestinationVariable UUID meetingId,
            @Valid @Payload RealtimeCommand command,
            Principal principal) {
        UUID actorId = userId(principal);
        Map<String, Object> payload = command.payload() == null ? Map.of() : command.payload();
        String targetUserId = (String) payload.get("targetUserId");

        RealtimeEvent event = new RealtimeEvent(
                command.eventType(),
                meetingId,
                actorId.toString(),
                payload,
                Instant.now());

        // Send targeted moderation event directly to user if targetUserId is present
        if (targetUserId != null && !targetUserId.isBlank()) {
            messagingTemplate.convertAndSendToUser(
                    targetUserId,
                    "/queue/meetings/" + meetingId + "/moderation",
                    event);
        }

        // Also broadcast to the meeting moderation channel so hosts/co-hosts see it
        messagingTemplate.convertAndSend(
                "/topic/meetings/" + meetingId + "/moderation",
                event);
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
