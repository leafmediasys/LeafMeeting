package com.app.leafmeeting.controllers.realtime;

import com.app.leafmeeting.dtos.MediaSignalingCommand;
import com.app.leafmeeting.dtos.RealtimeEvent;
import com.app.leafmeeting.services.AuthException;
import com.app.leafmeeting.services.MediaService;
import jakarta.validation.Valid;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

@Controller
public class MediaController {

    private final MediaService mediaService;
    private final SimpMessagingTemplate messagingTemplate;

    public MediaController(MediaService mediaService, SimpMessagingTemplate messagingTemplate) {
        this.mediaService = mediaService;
        this.messagingTemplate = messagingTemplate;
    }

    @MessageMapping("/meetings/{meetingId}/media/signaling")
    public void mediaSignaling(
            @DestinationVariable UUID meetingId,
            @Valid @Payload MediaSignalingCommand command,
            Principal principal) {
        UUID senderId = userId(principal);
        RealtimeEvent event = mediaService.relaySignaling(meetingId, senderId, command);
        messagingTemplate.convertAndSendToUser(
                command.recipientUserId().toString(),
                "/queue/meetings/" + meetingId + "/media",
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
