package com.app.leafmeeting.controllers.rest;

import com.app.leafmeeting.constants.enums.AdmissionStatus;
import com.app.leafmeeting.dtos.AdmitParticipantRequest;
import com.app.leafmeeting.dtos.CreateMeetingRequest;
import com.app.leafmeeting.dtos.InvitationRequest;
import com.app.leafmeeting.dtos.InvitationResponse;
import com.app.leafmeeting.dtos.JoinMeetingRequest;
import com.app.leafmeeting.dtos.MeetingResponse;
import com.app.leafmeeting.dtos.MeetingStartResponse;
import com.app.leafmeeting.dtos.PageResponse;
import com.app.leafmeeting.dtos.ParticipantResponse;
import com.app.leafmeeting.dtos.RealtimeEvent;
import com.app.leafmeeting.dtos.UpdateMeetingRequest;
import com.app.leafmeeting.services.MeetingService;
import com.app.leafmeeting.services.AuthException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.user.SimpUser;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/v1/meetings")
public class MeetingController {

    private static final Logger log = LoggerFactory.getLogger(MeetingController.class);

    private final MeetingService meetingService;
    private final SimpMessagingTemplate messagingTemplate;
    private final SimpUserRegistry simpUserRegistry;

    @Autowired
    public MeetingController(
            MeetingService meetingService,
            SimpMessagingTemplate messagingTemplate,
            SimpUserRegistry simpUserRegistry) {
        this.meetingService = meetingService;
        this.messagingTemplate = messagingTemplate;
        this.simpUserRegistry = simpUserRegistry;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MeetingResponse create(
            @Valid @RequestBody CreateMeetingRequest request,
            Principal principal) {
        return meetingService.create(userId(principal), request);
    }

    @GetMapping("/{id}")
    public MeetingResponse get(@PathVariable String id) {
        return meetingService.getByIdOrCode(id);
    }

    @PutMapping("/{id}")
    public MeetingResponse update(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateMeetingRequest request,
            Principal principal) {
        return meetingService.update(id, userId(principal), request);
    }

    @PostMapping("/instant")
    @ResponseStatus(HttpStatus.CREATED)
    public MeetingStartResponse createInstant(
            @Valid @RequestBody CreateMeetingRequest request,
            Principal principal) {
        return meetingService.createInstant(userId(principal), request);
    }

    @PostMapping("/{id}/start")
    public MeetingStartResponse start(@PathVariable UUID id, Principal principal) {
        return meetingService.start(id, userId(principal));
    }

    @PostMapping("/{id}/end")
    public MeetingResponse end(@PathVariable UUID id, Principal principal) {
        return meetingService.end(id, userId(principal));
    }

    @GetMapping("/history")
    public PageResponse<MeetingResponse> history(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            Principal principal) {
        return meetingService.history(userId(principal), page, size);
    }

    @PostMapping("/{id}/invite")
    @ResponseStatus(HttpStatus.CREATED)
    public List<InvitationResponse> invite(
            @PathVariable UUID id,
            @Valid @RequestBody InvitationRequest request,
            Principal principal) {
        return meetingService.invite(id, userId(principal), request);
    }

    @PostMapping("/{id}/join")
    public ParticipantResponse join(
            @PathVariable UUID id,
            @Valid @RequestBody JoinMeetingRequest request,
            Principal principal) {
        UUID joiningUserId = userId(principal);
        ParticipantResponse response = meetingService.join(id, joiningUserId, request);
        if (response.admissionStatus() == AdmissionStatus.WAITING) {
            // Notify the host that this participant is waiting for admission.
            // The host's userId is retrieved from the meeting so we can target only them.
            String hostUserId = meetingService.getHostUserId(id);
            SimpUser hostSimpUser = hostUserId != null ? simpUserRegistry.getUser(hostUserId) : null;
            String subs = hostSimpUser == null ? "none" : hostSimpUser.getSessions().stream()
                    .flatMap(s -> s.getSubscriptions().stream())
                    .map(sub -> sub.getDestination())
                    .toList().toString();
            log.info("Participant {} waiting in meeting {}; notifying host {} (connectedSessions={}, subs={})",
                    joiningUserId,
                    id,
                    hostUserId,
                    hostSimpUser != null ? hostSimpUser.getSessions().size() : 0,
                    subs);
            if (hostUserId != null) {
                RealtimeEvent waitingEvent = new RealtimeEvent(
                        "PARTICIPANT_WAITING",
                        id,
                        joiningUserId.toString(),
                        Map.of("participant", response),
                        Instant.now());
                messagingTemplate.convertAndSendToUser(
                        hostUserId,
                        "/queue/meetings/" + id + "/lobby",
                        waitingEvent);
            }
        } else {
            RealtimeEvent event = new RealtimeEvent(
                    "PARTICIPANT_JOINED",
                    id,
                    joiningUserId.toString(),
                    Map.of("participant", response),
                    Instant.now());
            messagingTemplate.convertAndSend("/topic/meetings/" + id + "/participants", event);
        }
        return response;
    }

    @PostMapping("/{id}/leave")
    public ParticipantResponse leave(@PathVariable UUID id, Principal principal) {
        ParticipantResponse response = meetingService.leave(id, userId(principal));
        try {
            messagingTemplate.convertAndSend(
                    "/topic/meetings/" + id + "/participants",
                    new RealtimeEvent(
                            "PARTICIPANT_LEFT",
                            id,
                            userId(principal).toString(),
                            Map.of("participant", response),
                            Instant.now()));
        } catch (Exception ignored) {
        }
        return response;
    }

    @GetMapping("/{id}/participants")
    public PageResponse<ParticipantResponse> listParticipants(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
        return meetingService.listParticipants(id, page, size);
    }

    @GetMapping("/{id}/invitations")
    public PageResponse<InvitationResponse> listInvitations(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return meetingService.listInvitations(id, page, size);
    }

    @PostMapping("/{id}/admit")
    public ParticipantResponse admit(
            @PathVariable UUID id,
            @Valid @RequestBody AdmitParticipantRequest request,
            Principal principal) {
        UUID hostUserId = userId(principal);
        ParticipantResponse admitted = meetingService.admit(id, hostUserId, request);
        // Notify the admitted participant that they can enter the room
        if (admitted.userId() != null) {
            RealtimeEvent admitEvent = new RealtimeEvent(
                    "PARTICIPANT_ADMITTED",
                    id,
                    hostUserId.toString(),
                    Map.of("participant", admitted),
                    Instant.now());
            messagingTemplate.convertAndSendToUser(
                    admitted.userId().toString(),
                    "/queue/meetings/" + id + "/admission",
                    admitEvent);
        }
        // Broadcast so the participants list updates for everyone
        messagingTemplate.convertAndSend(
                "/topic/meetings/" + id + "/participants",
                new RealtimeEvent(
                        "PARTICIPANT_ADMITTED",
                        id,
                        hostUserId.toString(),
                        Map.of("participant", admitted),
                        Instant.now()));
        return admitted;
    }

    @PostMapping("/{id}/deny")
    public ParticipantResponse deny(
            @PathVariable UUID id,
            @Valid @RequestBody AdmitParticipantRequest request,
            Principal principal) {
        UUID hostUserId = userId(principal);
        ParticipantResponse denied = meetingService.deny(id, hostUserId, request);
        // Notify the denied participant
        if (denied.userId() != null) {
            RealtimeEvent denyEvent = new RealtimeEvent(
                    "PARTICIPANT_DENIED",
                    id,
                    hostUserId.toString(),
                    Map.of("participant", denied),
                    Instant.now());
            messagingTemplate.convertAndSendToUser(
                    denied.userId().toString(),
                    "/queue/meetings/" + id + "/admission",
                    denyEvent);
        }
        return denied;
    }

    private UUID userId(Principal principal) {
        try {
            return UUID.fromString(principal.getName());
        } catch (NullPointerException | IllegalArgumentException exception) {
            throw new AuthException(
                    HttpStatus.UNAUTHORIZED, "INVALID_AUTHENTICATED_USER", "Authenticated user identity is invalid");
        }
    }
}
