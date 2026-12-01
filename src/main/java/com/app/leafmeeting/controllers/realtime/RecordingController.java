package com.app.leafmeeting.controllers.realtime;

import com.app.leafmeeting.constants.enums.RecordingStatus;
import com.app.leafmeeting.dtos.RealtimeCommand;
import com.app.leafmeeting.dtos.RealtimeEvent;
import com.app.leafmeeting.dtos.RecordingResponse;
import com.app.leafmeeting.services.AuthException;
import com.app.leafmeeting.services.RecordingService;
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

@Controller("realtimeRecordingController")
public class RecordingController {

    private final RecordingService recordingService;
    private final SimpMessagingTemplate messagingTemplate;

    public RecordingController(
            RecordingService recordingService,
            SimpMessagingTemplate messagingTemplate) {
        this.recordingService = recordingService;
        this.messagingTemplate = messagingTemplate;
    }

    @MessageMapping("/meetings/{meetingId}/recordings")
    public void recording(
            @DestinationVariable UUID meetingId,
            @Valid @Payload RealtimeCommand command,
            Principal principal) {
        UUID userId = userId(principal);
        String eventType = command.eventType().toUpperCase();

        if ("START".equals(eventType) || "START_RECORDING".equals(eventType)) {
            RecordingResponse response = recordingService.start(meetingId);
            RealtimeEvent event = new RealtimeEvent(
                    "RECORDING_STARTED",
                    meetingId,
                    userId.toString(),
                    Map.of("recording", response),
                    Instant.now());
            messagingTemplate.convertAndSend("/topic/meetings/" + meetingId + "/recordings", event);
        } else if ("STOP".equals(eventType) || "STOP_RECORDING".equals(eventType)) {
            String recordingIdStr = command.payload() != null ? (String) command.payload().get("recordingId") : null;
            UUID recordingId = recordingIdStr != null ? UUID.fromString(recordingIdStr) : null;
            if (recordingId == null) {
                var active = recordingService.list(meetingId).stream()
                        .filter(r -> r.recordingStatus() == RecordingStatus.RECORDING)
                        .findFirst()
                        .orElseThrow(() -> new AuthException(
                                HttpStatus.NOT_FOUND, "NO_ACTIVE_RECORDING", "No active recording found to stop"));
                recordingId = active.id();
            }
            RecordingResponse response = recordingService.stop(meetingId, recordingId, null, 0, null);
            RealtimeEvent event = new RealtimeEvent(
                    "RECORDING_STOPPED",
                    meetingId,
                    userId.toString(),
                    Map.of("recording", response),
                    Instant.now());
            messagingTemplate.convertAndSend("/topic/meetings/" + meetingId + "/recordings", event);
        } else {
            Map<String, Object> payload = command.payload() == null ? Map.of() : command.payload();
            RealtimeEvent event = new RealtimeEvent(
                    command.eventType(),
                    meetingId,
                    userId.toString(),
                    payload,
                    Instant.now());
            messagingTemplate.convertAndSend("/topic/meetings/" + meetingId + "/recordings", event);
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
