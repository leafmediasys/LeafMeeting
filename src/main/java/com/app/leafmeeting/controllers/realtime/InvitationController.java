package com.app.leafmeeting.controllers.realtime;

import com.app.leafmeeting.dtos.InvitationResponse;
import com.app.leafmeeting.dtos.RealtimeCommand;
import com.app.leafmeeting.dtos.RealtimeEvent;
import com.app.leafmeeting.services.AuthException;
import com.app.leafmeeting.services.InvitationService;
import jakarta.validation.Valid;
import java.security.Principal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

@Controller("realtimeInvitationController")
public class InvitationController {

    private final InvitationService invitationService;
    private final SimpMessagingTemplate messagingTemplate;

    public InvitationController(
            InvitationService invitationService,
            SimpMessagingTemplate messagingTemplate) {
        this.invitationService = invitationService;
        this.messagingTemplate = messagingTemplate;
    }

    @MessageMapping("/meetings/{meetingId}/invitations")
    public void invitation(
            @DestinationVariable UUID meetingId,
            @Valid @Payload RealtimeCommand command,
            Principal principal) {
        UUID senderId = userId(principal);
        Object userIdsObj = command.payload() != null ? command.payload().get("invitedUserIds") : null;
        List<UUID> invitedIds = new ArrayList<>();
        if (userIdsObj instanceof List<?> list) {
            for (Object item : list) {
                if (item != null) {
                    invitedIds.add(UUID.fromString(item.toString()));
                }
            }
        }

        if (!invitedIds.isEmpty()) {
            List<InvitationResponse> responses =
                    invitationService.inviteUsers(meetingId, senderId, invitedIds);

            RealtimeEvent broadcastEvent = new RealtimeEvent(
                    "INVITATIONS_SENT",
                    meetingId,
                    senderId.toString(),
                    Map.of("invitations", responses),
                    Instant.now());
            messagingTemplate.convertAndSend(
                    "/topic/meetings/" + meetingId + "/invitations",
                    broadcastEvent);

            for (InvitationResponse resp : responses) {
                if (resp.invitedUserId() != null) {
                    RealtimeEvent userEvent = new RealtimeEvent(
                            "INVITATION_RECEIVED",
                            meetingId,
                            senderId.toString(),
                            Map.of("invitation", resp),
                            Instant.now());
                    messagingTemplate.convertAndSendToUser(
                            resp.invitedUserId().toString(),
                            "/queue/invitations",
                            userEvent);
                }
            }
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
