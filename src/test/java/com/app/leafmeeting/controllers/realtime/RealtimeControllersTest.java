package com.app.leafmeeting.controllers.realtime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.app.leafmeeting.constants.enums.AdmissionStatus;
import com.app.leafmeeting.constants.enums.InvitationStatus;
import com.app.leafmeeting.constants.enums.ParticipantRole;
import com.app.leafmeeting.constants.enums.RecordingStatus;
import com.app.leafmeeting.dtos.InvitationResponse;
import com.app.leafmeeting.dtos.MeetingResponse;
import com.app.leafmeeting.dtos.MeetingStartResponse;
import com.app.leafmeeting.dtos.ParticipantResponse;
import com.app.leafmeeting.dtos.RealtimeCommand;
import com.app.leafmeeting.dtos.RealtimeEvent;
import com.app.leafmeeting.dtos.RecordingResponse;
import com.app.leafmeeting.services.InvitationService;
import com.app.leafmeeting.services.MeetingService;
import com.app.leafmeeting.services.NotificationService;
import com.app.leafmeeting.services.ParticipantService;
import com.app.leafmeeting.services.RecordingService;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;

class RealtimeControllersTest {

    private SimpMessagingTemplate messagingTemplate;
    private Principal principal;
    private UUID testUserId;
    private UUID meetingId;

    @BeforeEach
    void setUp() {
        messagingTemplate = mock(SimpMessagingTemplate.class);
        testUserId = UUID.randomUUID();
        meetingId = UUID.randomUUID();
        principal = () -> testUserId.toString();
    }

    @Test
    void participantControllerJoinAndLeaveBroadcastsEvents() {
        ParticipantService participantService = mock(ParticipantService.class);
        ParticipantResponse dummyParticipant = new ParticipantResponse(
                UUID.randomUUID(), testUserId, "Test User",
                ParticipantRole.PARTICIPANT, InvitationStatus.ACCEPTED, AdmissionStatus.ADMITTED,
                Instant.now(), null);

        when(participantService.join(eq(meetingId), eq(testUserId), any())).thenReturn(dummyParticipant);
        when(participantService.leave(eq(meetingId), eq(testUserId))).thenReturn(dummyParticipant);

        ParticipantController controller = new ParticipantController(participantService, messagingTemplate);

        controller.join(meetingId, new RealtimeCommand("JOIN", Map.of("deviceType", "DESKTOP")), principal);
        controller.leave(meetingId, new RealtimeCommand("LEAVE", Map.of()), principal);
        verify(messagingTemplate, org.mockito.Mockito.times(2)).convertAndSend(
                eq("/topic/meetings/" + meetingId + "/participants"),
                any(RealtimeEvent.class));
    }

    @Test
    void meetingLifecycleControllerHandlesStartAndEnd() {
        MeetingService meetingService = mock(MeetingService.class);
        MeetingResponse liveMeeting = new MeetingResponse(
                meetingId, "abc-defg-hij", "Test Meeting", null, testUserId,
                null, null, Instant.now(), null,
                com.app.leafmeeting.constants.enums.MeetingStatus.LIVE,
                100, false, Instant.now(), Instant.now());

        MeetingResponse endedMeeting = new MeetingResponse(
                meetingId, "abc-defg-hij", "Test Meeting", null, testUserId,
                null, null, Instant.now(), Instant.now(),
                com.app.leafmeeting.constants.enums.MeetingStatus.COMPLETED,
                100, false, Instant.now(), Instant.now());

        MeetingStartResponse startResponse = new MeetingStartResponse(
                liveMeeting, UUID.randomUUID(), "dummy-token", Instant.now(), null, null);

        when(meetingService.start(meetingId)).thenReturn(startResponse);
        when(meetingService.end(meetingId)).thenReturn(endedMeeting);

        MeetingLifecycleController controller = new MeetingLifecycleController(meetingService, messagingTemplate);

        controller.lifecycle(meetingId, new RealtimeCommand("START", Map.of()), principal);
        controller.lifecycle(meetingId, new RealtimeCommand("END", Map.of()), principal);
        verify(messagingTemplate, org.mockito.Mockito.times(2)).convertAndSend(
                eq("/topic/meetings/" + meetingId + "/lifecycle"),
                any(RealtimeEvent.class));
    }

    @Test
    void moderationControllerBroadcastsActions() {
        ModerationController controller = new ModerationController(messagingTemplate);

        UUID targetUser = UUID.randomUUID();
        controller.moderation(
                meetingId,
                new RealtimeCommand("MUTE_PARTICIPANT", Map.of("targetUserId", targetUser.toString())),
                principal);

        verify(messagingTemplate).convertAndSendToUser(
                eq(targetUser.toString()),
                eq("/queue/meetings/" + meetingId + "/moderation"),
                any(RealtimeEvent.class));

        verify(messagingTemplate).convertAndSend(
                eq("/topic/meetings/" + meetingId + "/moderation"),
                any(RealtimeEvent.class));
    }

    @Test
    void presenceControllerSendsHeartbeats() {
        PresenceController controller = new PresenceController(messagingTemplate);

        controller.heartbeat(principal);
        verify(messagingTemplate).convertAndSendToUser(
                eq(testUserId.toString()),
                eq("/queue/presence"),
                any(RealtimeEvent.class));

        controller.meetingHeartbeat(meetingId, principal);
        verify(messagingTemplate).convertAndSend(
                eq("/topic/meetings/" + meetingId + "/presence"),
                any(RealtimeEvent.class));
    }

    @Test
    void recordingControllerStartsAndStops() {
        RecordingService recordingService = mock(RecordingService.class);
        UUID recordingId = UUID.randomUUID();
        RecordingResponse recordingResponse = new RecordingResponse(
                recordingId, meetingId, UUID.randomUUID(), RecordingStatus.RECORDING,
                Instant.now(), null, null, 0L, 0);

        when(recordingService.start(meetingId)).thenReturn(recordingResponse);
        when(recordingService.stop(meetingId, recordingId, null, 0, null)).thenReturn(recordingResponse);

        RecordingController controller = new RecordingController(recordingService, messagingTemplate);

        controller.recording(meetingId, new RealtimeCommand("START", Map.of()), principal);
        controller.recording(
                meetingId,
                new RealtimeCommand("STOP", Map.of("recordingId", recordingId.toString())),
                principal);
        verify(messagingTemplate, org.mockito.Mockito.times(2)).convertAndSend(
                eq("/topic/meetings/" + meetingId + "/recordings"),
                any(RealtimeEvent.class));
    }

    @Test
    void invitationControllerInvitesUsers() {
        InvitationService invitationService = mock(InvitationService.class);
        UUID invitedUserId = UUID.randomUUID();
        InvitationResponse invResponse = new InvitationResponse(
                UUID.randomUUID(), meetingId, testUserId, invitedUserId,
                "INV-1234", InvitationStatus.PENDING, Instant.now(), null);

        when(invitationService.inviteUsers(eq(meetingId), eq(testUserId), any())).thenReturn(List.of(invResponse));

        InvitationController controller = new InvitationController(invitationService, messagingTemplate);

        controller.invitation(
                meetingId,
                new RealtimeCommand("INVITE", Map.of("invitedUserIds", List.of(invitedUserId.toString()))),
                principal);

        verify(messagingTemplate).convertAndSend(
                eq("/topic/meetings/" + meetingId + "/invitations"),
                any(RealtimeEvent.class));

        verify(messagingTemplate).convertAndSendToUser(
                eq(invitedUserId.toString()),
                eq("/queue/invitations"),
                any(RealtimeEvent.class));
    }
}
