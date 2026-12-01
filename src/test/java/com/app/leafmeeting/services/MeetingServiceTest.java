package com.app.leafmeeting.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.app.leafmeeting.adapters.sfu.SfuRoomClient;
import com.app.leafmeeting.adapters.sfu.SfuRoomClient.SfuRoomResponse;
import com.app.leafmeeting.constants.enums.MeetingSessionStatus;
import com.app.leafmeeting.constants.enums.MeetingStatus;
import com.app.leafmeeting.constants.enums.MediaProvider;
import com.app.leafmeeting.dtos.CreateMeetingRequest;
import com.app.leafmeeting.dtos.MeetingDefaultsResponse;
import com.app.leafmeeting.models.Meeting;
import com.app.leafmeeting.models.MeetingConfiguration;
import com.app.leafmeeting.models.MeetingSession;
import com.app.leafmeeting.models.User;
import com.app.leafmeeting.repositories.rdbms.MeetingParticipantRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingConfigurationRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingSessionRepository;
import com.app.leafmeeting.repositories.rdbms.ParticipantSessionRepository;
import com.app.leafmeeting.repositories.rdbms.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MeetingServiceTest {

    // -------------------------------------------------------------------------
    // Helper: build a wired-up MeetingService with optional SfuRoomClient mock
    // -------------------------------------------------------------------------

    private record Mocks(
            MeetingRepository meetings,
            MeetingSessionRepository sessions,
            MeetingParticipantRepository participants,
            ParticipantSessionRepository participantSessions,
            UserRepository users,
            OutboxService outbox,
            InvitationService invitations,
            ParticipantService participantService,
            OpaqueTokenService opaqueTokens,
            SfuRoomClient sfuRoomClient,
            MeetingConfigurationRepository configurations,
            ApplicationMeetingDefaultsService defaultsService) {}

    private Mocks mocks() {
        return new Mocks(
                mock(MeetingRepository.class),
                mock(MeetingSessionRepository.class),
                mock(MeetingParticipantRepository.class),
                mock(ParticipantSessionRepository.class),
                mock(UserRepository.class),
                mock(OutboxService.class),
                mock(InvitationService.class),
                mock(ParticipantService.class),
                new OpaqueTokenService(),
                mock(SfuRoomClient.class),
                mock(MeetingConfigurationRepository.class),
                mock(ApplicationMeetingDefaultsService.class));
    }

    private MeetingService service(Mocks m) {
        return new MeetingService(
                m.meetings(),
                m.sessions(),
                m.participants(),
                m.participantSessions(),
                m.users(),
                m.outbox(),
                m.invitations(),
                m.participantService(),
                m.opaqueTokens(),
                m.sfuRoomClient(),
                m.configurations(),
                m.defaultsService());
    }

    private Meeting scheduledMeeting(UUID meetingId) {
        Meeting meeting = new Meeting();
        meeting.id = meetingId;
        meeting.host = new User();
        meeting.host.id = UUID.randomUUID();
        meeting.status = MeetingStatus.SCHEDULED;
        meeting.meetingCode = "meeting-code";
        meeting.meetingName = "Planning";
        return meeting;
    }

    // -------------------------------------------------------------------------
    // Tests
    // -------------------------------------------------------------------------

    @Test
    void startCreatesLiveSessionAndMarksMeetingLive() {
        Mocks m = mocks();
        UUID meetingId = UUID.randomUUID();
        Meeting meeting = scheduledMeeting(meetingId);

        when(m.meetings().findById(meetingId)).thenReturn(Optional.of(meeting));
        when(m.sessions().findAllByMeeting_IdOrderBySessionNumberDesc(meetingId)).thenReturn(List.of());
        when(m.sessions().saveAndFlush(any(MeetingSession.class))).thenAnswer(inv -> {
            MeetingSession s = inv.getArgument(0);
            s.id = UUID.randomUUID();
            return s;
        });
        when(m.sessions().save(any(MeetingSession.class))).thenAnswer(inv -> inv.getArgument(0));
        when(m.meetings().save(any(Meeting.class))).thenAnswer(inv -> inv.getArgument(0));

        // SFU returns a valid room
        UUID sfuRoomId = UUID.randomUUID();
        when(m.sfuRoomClient().createRoom()).thenReturn(
                new SfuRoomResponse(sfuRoomId, Instant.now(), Set.of(), "node-1", "http://sfu:8080"));

        var response = service(m).start(meetingId);

        assertEquals(MeetingStatus.LIVE, response.meeting().status());
        assertEquals(MediaProvider.SFU, response.mediaProvider());
        assertNotNull(response.meetingSessionId());
        assertNotNull(response.sfuSession(), "SFU session info should be populated");
        assertEquals(sfuRoomId, response.sfuSession().sfuRoomId());
        assertEquals("http://sfu:8080", response.sfuSession().sfuEndpoint());
        verify(m.sessions()).saveAndFlush(any(MeetingSession.class));
        verify(m.outbox()).enqueue(
                org.mockito.ArgumentMatchers.eq("Meeting"),
                org.mockito.ArgumentMatchers.eq(meetingId.toString()),
                org.mockito.ArgumentMatchers.eq("MEETING_STARTED"),
                any(String.class));
    }

    @Test
    void createUsesAdminDefaultsForMeetingOptions() {
        Mocks m = mocks();
        UUID meetingId = UUID.randomUUID();
        UUID hostId = UUID.randomUUID();
        User host = new User();
        host.id = hostId;
        when(m.users().findById(hostId)).thenReturn(Optional.of(host));
        when(m.meetings().existsByMeetingCode(any())).thenReturn(false);
        when(m.meetings().saveAndFlush(any(Meeting.class))).thenAnswer(invocation -> {
            Meeting meeting = invocation.getArgument(0);
            meeting.id = meetingId;
            return meeting;
        });
        when(m.defaultsService().getDefaults()).thenReturn(new MeetingDefaultsResponse(
                false, false, false, false, 60, 10_000L, 30, 5_000_000L, 7));

        CreateMeetingRequest request = new CreateMeetingRequest(
                "Planning", null, null, null, null, null, null,
                null, null, null);
        service(m).create(hostId, request);

        var configurationCaptor = forClass(MeetingConfiguration.class);
        verify(m.configurations()).save(configurationCaptor.capture());
        MeetingConfiguration configuration = configurationCaptor.getValue();
        assertEquals(false, configuration.allowChat);
        assertEquals(false, configuration.allowScreenSharing);
        assertEquals(false, configuration.allowParticipantAutoJoin);
        assertEquals(60, configuration.maxDurationMinutes);
        assertEquals(10_000L, configuration.storageLimitBytes);
        assertEquals(30, configuration.recordingLimitMinutes);
        assertEquals(5_000_000L, configuration.recordingMaxSizeBytes);
        assertEquals(7, configuration.recordingRetentionDays);
    }

    @Test
    void startDegradesgracefullyWhenSfuIsUnreachable() {
        Mocks m = mocks();
        UUID meetingId = UUID.randomUUID();
        Meeting meeting = scheduledMeeting(meetingId);

        when(m.meetings().findById(meetingId)).thenReturn(Optional.of(meeting));
        when(m.sessions().findAllByMeeting_IdOrderBySessionNumberDesc(meetingId)).thenReturn(List.of());
        when(m.sessions().saveAndFlush(any(MeetingSession.class))).thenAnswer(inv -> {
            MeetingSession s = inv.getArgument(0);
            s.id = UUID.randomUUID();
            return s;
        });
        when(m.meetings().save(any(Meeting.class))).thenAnswer(inv -> inv.getArgument(0));

        // SFU throws — should NOT abort the meeting
        when(m.sfuRoomClient().createRoom()).thenThrow(
                new SfuRoomClient.SfuException("connection refused", new RuntimeException()));

        var response = service(m).start(meetingId);

        assertEquals(MeetingStatus.LIVE, response.meeting().status());
        assertNotNull(response.meetingSessionId());
        assertNull(response.sfuSession(), "sfuSession should be null when SFU is unreachable");
    }


    @Test
    void joiningScheduledMeetingStartsItBeforeScheduledTime() {
        Mocks m = mocks();
        UUID meetingId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Meeting meeting = scheduledMeeting(meetingId);
        meeting.scheduledStart = Instant.now().plusSeconds(3600);

        when(m.meetings().findById(meetingId)).thenReturn(Optional.of(meeting));
        when(m.sessions().findAllByMeeting_IdOrderBySessionNumberDesc(meetingId)).thenReturn(List.of());
        when(m.sessions().saveAndFlush(any(MeetingSession.class))).thenAnswer(inv -> {
            MeetingSession session = inv.getArgument(0);
            session.id = UUID.randomUUID();
            return session;
        });
        when(m.meetings().save(any(Meeting.class))).thenAnswer(inv -> inv.getArgument(0));

        service(m).join(meetingId, userId, null);

        assertEquals(MeetingStatus.LIVE, meeting.status);
        verify(m.sessions()).saveAndFlush(any(MeetingSession.class));
        verify(m.participantService()).join(meetingId, userId, null);
    }

    @Test
    void endDeletesSfuRoomWhenSessionHasSfuRoomId() {
        Mocks m = mocks();
        UUID meetingId = UUID.randomUUID();
        Meeting meeting = scheduledMeeting(meetingId);
        meeting.status = MeetingStatus.LIVE;

        UUID sfuRoomId = UUID.randomUUID();
        MeetingSession session = new MeetingSession();
        session.id = UUID.randomUUID();
        session.meeting = meeting;
        session.sessionNumber = 1;
        session.startedAt = Instant.now();
        session.status = MeetingSessionStatus.LIVE;
        session.sfuRoomId = sfuRoomId.toString();
        session.sfuEndpoint = "http://sfu:8080";

        when(m.meetings().findById(meetingId)).thenReturn(Optional.of(meeting));
        when(m.sessions().findFirstByMeeting_IdAndStatusOrderBySessionNumberDesc(meetingId, MeetingSessionStatus.LIVE))
                .thenReturn(Optional.of(session));
        when(m.sessions().save(any(MeetingSession.class))).thenAnswer(inv -> inv.getArgument(0));
        when(m.meetings().save(any(Meeting.class))).thenAnswer(inv -> inv.getArgument(0));
        when(m.participantSessions().findAllByMeetingSession_IdAndLeftAtIsNull(session.id)).thenReturn(List.of());

        service(m).end(meetingId);

        verify(m.sfuRoomClient()).deleteRoom(sfuRoomId);
    }
}
