package com.app.leafmeeting.controllers.realtime;

import com.app.leafmeeting.constants.enums.AdmissionStatus;
import com.app.leafmeeting.dtos.AdmitParticipantRequest;
import com.app.leafmeeting.dtos.JoinMeetingRequest;
import com.app.leafmeeting.dtos.ParticipantResponse;
import com.app.leafmeeting.dtos.RealtimeCommand;
import com.app.leafmeeting.dtos.RealtimeEvent;
import com.app.leafmeeting.services.AuthException;
import com.app.leafmeeting.services.ParticipantService;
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
import org.springframework.beans.factory.annotation.Autowired;

@Controller
public class ParticipantController {

    private final ParticipantService participantService;
    private final SimpMessagingTemplate messagingTemplate;

    @Autowired
    public ParticipantController(
            ParticipantService participantService,
            SimpMessagingTemplate messagingTemplate) {
        this.participantService = participantService;
        this.messagingTemplate = messagingTemplate;
    }

    @MessageMapping("/meetings/{meetingId}/join")
    public void join(
            @DestinationVariable UUID meetingId,
            @Valid @Payload RealtimeCommand command,
            Principal principal) {
        UUID userId = userId(principal);
        String deviceType = command.payload() != null ? (String) command.payload().get("deviceType") : null;
        ParticipantResponse response = participantService.join(
                meetingId, userId, new JoinMeetingRequest(deviceType));

        if (response.admissionStatus() != AdmissionStatus.WAITING) {
            messagingTemplate.convertAndSend(
                    "/topic/meetings/" + meetingId + "/participants",
                    new RealtimeEvent(
                            "PARTICIPANT_JOINED",
                            meetingId,
                            userId.toString(),
                            Map.of("participant", response),
                            Instant.now()));
        }
    }

    @MessageMapping("/meetings/{meetingId}/leave")
    public void leave(
            @DestinationVariable UUID meetingId,
            @Valid @Payload RealtimeCommand command,
            Principal principal) {
        UUID userId = userId(principal);
        ParticipantResponse response = participantService.leave(meetingId, userId);

        RealtimeEvent event = new RealtimeEvent(
                "PARTICIPANT_LEFT",
                meetingId,
                userId.toString(),
                Map.of("participant", response),
                Instant.now());
        messagingTemplate.convertAndSend("/topic/meetings/" + meetingId + "/participants", event);
    }

    @MessageMapping("/meetings/{meetingId}/participants/raise-hand")
    public void raiseHand(
            @DestinationVariable UUID meetingId,
            @Valid @Payload RealtimeCommand command,
            Principal principal) {
        UUID userId = userId(principal);
        boolean raised = command.payload() != null && Boolean.TRUE.equals(command.payload().get("raised"));
        Map<String, Object> payload = command.payload() == null ? Map.of("raised", raised) : command.payload();

        RealtimeEvent event = new RealtimeEvent(
                raised ? "HAND_RAISED" : "HAND_LOWERED",
                meetingId,
                userId.toString(),
                payload,
                Instant.now());
        messagingTemplate.convertAndSend("/topic/meetings/" + meetingId + "/participants", event);
    }

    @MessageMapping("/meetings/{meetingId}/participants/state")
    public void participantState(
            @DestinationVariable UUID meetingId,
            @Valid @Payload RealtimeCommand command,
            Principal principal) {
        UUID userId = userId(principal);
        Map<String, Object> payload = command.payload() == null ? Map.of() : command.payload();
        boolean stateRequest = "PARTICIPANT_MEDIA_STATE_REQUEST".equals(command.eventType());

        RealtimeEvent event = new RealtimeEvent(
                stateRequest ? "PARTICIPANT_MEDIA_STATE_REQUEST" : "PARTICIPANT_STATE_CHANGED",
                meetingId,
                userId.toString(),
                stateRequest ? Map.of() : payload,
                Instant.now());
        messagingTemplate.convertAndSend("/topic/meetings/" + meetingId + "/participants", event);
    }

    @MessageMapping("/meetings/{meetingId}/participants/admission")
    public void admission(
            @DestinationVariable UUID meetingId,
            @Valid @Payload RealtimeCommand command,
            Principal principal) {
        UUID userId = userId(principal);
        String participantIdStr = command.payload() != null ? (String) command.payload().get("participantId") : null;
        if (participantIdStr == null || participantIdStr.isBlank()) {
            throw new AuthException(HttpStatus.BAD_REQUEST, "INVALID_PARTICIPANT_ID", "participantId is required");
        }

        UUID participantId = UUID.fromString(participantIdStr);
        participantService.admit(meetingId, userId, new AdmitParticipantRequest(participantId));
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
