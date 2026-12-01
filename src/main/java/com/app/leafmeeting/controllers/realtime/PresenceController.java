package com.app.leafmeeting.controllers.realtime;

import com.app.leafmeeting.dtos.RealtimeEvent;
import com.app.leafmeeting.services.AuthException;
import java.security.Principal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

@Controller
public class PresenceController {

    private final SimpMessagingTemplate messagingTemplate;

    public PresenceController(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    @MessageMapping("/presence/heartbeat")
    public void heartbeat(Principal principal) {
        UUID userId = userId(principal);
        RealtimeEvent event = new RealtimeEvent(
                "HEARTBEAT_ACK",
                null,
                userId.toString(),
                Map.of("status", "ONLINE", "timestamp", Instant.now().toString()),
                Instant.now());
        messagingTemplate.convertAndSendToUser(userId.toString(), "/queue/presence", event);
    }

    @MessageMapping("/meetings/{meetingId}/presence/heartbeat")
    public void meetingHeartbeat(
            @DestinationVariable UUID meetingId,
            Principal principal) {
        UUID userId = userId(principal);
        RealtimeEvent event = new RealtimeEvent(
                "PARTICIPANT_HEARTBEAT",
                meetingId,
                userId.toString(),
                Map.of("status", "ACTIVE", "timestamp", Instant.now().toString()),
                Instant.now());
        messagingTemplate.convertAndSend("/topic/meetings/" + meetingId + "/presence", event);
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
