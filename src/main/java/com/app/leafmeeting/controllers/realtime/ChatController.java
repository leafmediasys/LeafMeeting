package com.app.leafmeeting.controllers.realtime;

import com.app.leafmeeting.dtos.MessageRequest;
import com.app.leafmeeting.dtos.RealtimeCommand;
import com.app.leafmeeting.dtos.RealtimeEvent;
import com.app.leafmeeting.services.AuthException;
import com.app.leafmeeting.services.MessageService;
import jakarta.validation.Valid;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

@Controller
public class ChatController {

    private final MessageService messageService;
    private final SimpMessagingTemplate messagingTemplate;

    public ChatController(MessageService messageService, SimpMessagingTemplate messagingTemplate) {
        this.messageService = messageService;
        this.messagingTemplate = messagingTemplate;
    }

    @MessageMapping("/meetings/{meetingId}/messages")
    public void message(
            @DestinationVariable UUID meetingId,
            @Valid @Payload RealtimeCommand command,
            Principal principal) {
        UUID senderId = userId(principal);
        var savedMessage = messageService.send(
                meetingId,
                senderId,
                new MessageRequest(command.eventType(), command.payload(), List.of()));
        messagingTemplate.convertAndSend(
                "/topic/meetings/" + meetingId + "/messages",
                new RealtimeEvent(
                        "MESSAGE_CREATED",
                        meetingId,
                        senderId.toString(),
                        Map.of("message", savedMessage),
                        Instant.now()));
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
