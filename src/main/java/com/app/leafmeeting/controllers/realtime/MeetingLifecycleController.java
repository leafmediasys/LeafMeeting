package com.app.leafmeeting.controllers.realtime;

import com.app.leafmeeting.dtos.MeetingResponse;
import com.app.leafmeeting.dtos.MeetingStartResponse;
import com.app.leafmeeting.dtos.RealtimeCommand;
import com.app.leafmeeting.dtos.RealtimeEvent;
import com.app.leafmeeting.services.AuthException;
import com.app.leafmeeting.services.MeetingService;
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
public class MeetingLifecycleController {

    private final MeetingService meetingService;
    private final SimpMessagingTemplate messagingTemplate;

    public MeetingLifecycleController(
            MeetingService meetingService,
            SimpMessagingTemplate messagingTemplate) {
        this.meetingService = meetingService;
        this.messagingTemplate = messagingTemplate;
    }

    @MessageMapping("/meetings/{meetingId}/lifecycle")
    public void lifecycle(
            @DestinationVariable UUID meetingId,
            @Valid @Payload RealtimeCommand command,
            Principal principal) {
        UUID userId = userId(principal);
        String eventType = command.eventType().toUpperCase();

        if ("START".equals(eventType) || "START_MEETING".equals(eventType)) {
            MeetingStartResponse response = meetingService.start(meetingId);
            RealtimeEvent event = new RealtimeEvent(
                    "MEETING_STARTED",
                    meetingId,
                    userId.toString(),
                    Map.of("session", response),
                    Instant.now());
            messagingTemplate.convertAndSend("/topic/meetings/" + meetingId + "/lifecycle", event);
        } else if ("END".equals(eventType) || "END_MEETING".equals(eventType)) {
            MeetingResponse response = meetingService.end(meetingId);
            RealtimeEvent event = new RealtimeEvent(
                    "MEETING_ENDED",
                    meetingId,
                    userId.toString(),
                    Map.of("meeting", response),
                    Instant.now());
            messagingTemplate.convertAndSend("/topic/meetings/" + meetingId + "/lifecycle", event);
        } else {
            Map<String, Object> payload = command.payload() == null ? Map.of() : command.payload();
            RealtimeEvent event = new RealtimeEvent(
                    command.eventType(),
                    meetingId,
                    userId.toString(),
                    payload,
                    Instant.now());
            messagingTemplate.convertAndSend("/topic/meetings/" + meetingId + "/lifecycle", event);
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
