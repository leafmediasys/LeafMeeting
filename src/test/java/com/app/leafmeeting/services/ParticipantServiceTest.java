package com.app.leafmeeting.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.app.leafmeeting.adapters.sfu.SfuRoomClient;
import com.app.leafmeeting.constants.enums.AdmissionStatus;
import com.app.leafmeeting.constants.enums.ConnectionStatus;
import com.app.leafmeeting.constants.enums.MeetingSessionStatus;
import com.app.leafmeeting.constants.enums.MeetingStatus;
import com.app.leafmeeting.models.Meeting;
import com.app.leafmeeting.models.MeetingConfiguration;
import com.app.leafmeeting.models.MeetingParticipant;
import com.app.leafmeeting.models.MeetingSession;
import com.app.leafmeeting.models.ParticipantSession;
import com.app.leafmeeting.models.User;
import com.app.leafmeeting.repositories.rdbms.MeetingParticipantRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingConfigurationRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingSessionRepository;
import com.app.leafmeeting.repositories.rdbms.ParticipantSessionRepository;
import com.app.leafmeeting.repositories.rdbms.UserRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class ParticipantServiceTest {

    @Test
    void participantWaitsWhenAutomaticJoinIsDisabled() {
        MeetingRepository meetings = mock(MeetingRepository.class);
        MeetingConfigurationRepository configurations = mock(MeetingConfigurationRepository.class);
        MeetingSessionRepository meetingSessions = mock(MeetingSessionRepository.class);
        MeetingParticipantRepository participants = mock(MeetingParticipantRepository.class);
        ParticipantSessionRepository participantSessions = mock(ParticipantSessionRepository.class);
        UserRepository users = mock(UserRepository.class);
        InvitationService invitations = mock(InvitationService.class);
        SfuRoomClient sfuRoomClient = mock(SfuRoomClient.class);

        UUID meetingId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Meeting meeting = new Meeting();
        meeting.id = meetingId;
        meeting.status = MeetingStatus.LIVE;
        meeting.maxParticipants = 5;
        User user = new User();
        user.id = userId;
        MeetingConfiguration configuration = new MeetingConfiguration();
        configuration.allowParticipantAutoJoin = false;
        MeetingSession meetingSession = new MeetingSession();
        meetingSession.id = UUID.randomUUID();
        meetingSession.status = MeetingSessionStatus.LIVE;

        when(meetings.findById(meetingId)).thenReturn(Optional.of(meeting));
        when(configurations.findByMeeting_Id(meetingId)).thenReturn(Optional.of(configuration));
        when(meetingSessions.findFirstByMeeting_IdAndStatusOrderBySessionNumberDesc(
                meetingId, MeetingSessionStatus.LIVE)).thenReturn(Optional.of(meetingSession));
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(participants.findByMeeting_IdAndUser_Id(meetingId, userId)).thenReturn(Optional.empty());
        when(participants.save(any(MeetingParticipant.class))).thenAnswer(invocation -> {
            MeetingParticipant saved = invocation.getArgument(0);
            saved.id = UUID.randomUUID();
            return saved;
        });
        when(participantSessions.findAllByParticipant_IdOrderByJoinedAtDesc(any())).thenReturn(List.of());

        ParticipantService service = new ParticipantService(
                meetings, configurations, meetingSessions, participants, participantSessions,
                users, invitations, sfuRoomClient, mock(org.springframework.beans.factory.ObjectProvider.class));

        var response = service.join(meetingId, userId, null);

        assertEquals(AdmissionStatus.WAITING, response.admissionStatus());
        verify(participantSessions).save(any(ParticipantSession.class));
    }

    @Test
    void leavingWhileWaitingRecordsLeftAtForParticipantRoster() {
        MeetingRepository meetings = mock(MeetingRepository.class);
        MeetingConfigurationRepository configurations = mock(MeetingConfigurationRepository.class);
        MeetingSessionRepository meetingSessions = mock(MeetingSessionRepository.class);
        MeetingParticipantRepository participants = mock(MeetingParticipantRepository.class);
        ParticipantSessionRepository participantSessions = mock(ParticipantSessionRepository.class);
        UserRepository users = mock(UserRepository.class);

        UUID meetingId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Meeting meeting = new Meeting();
        meeting.id = meetingId;
        meeting.status = MeetingStatus.LIVE;
        User user = new User();
        user.id = userId;
        MeetingParticipant participant = new MeetingParticipant();
        participant.id = UUID.randomUUID();
        participant.meeting = meeting;
        participant.user = user;
        participant.admissionStatus = AdmissionStatus.WAITING;
        MeetingSession meetingSession = new MeetingSession();
        meetingSession.id = UUID.randomUUID();
        meetingSession.meeting = meeting;
        meetingSession.status = MeetingSessionStatus.LIVE;
        ParticipantSession participantSession = new ParticipantSession();
        participantSession.id = UUID.randomUUID();
        participantSession.meetingSession = meetingSession;
        participantSession.participant = participant;

        when(participants.findByMeeting_IdAndUser_Id(meetingId, userId)).thenReturn(Optional.of(participant));
        when(participantSessions.findAllByParticipant_IdOrderByJoinedAtDesc(participant.id))
                .thenReturn(List.of(participantSession));
        when(participantSessions.findAllByMeetingSession_IdAndLeftAtIsNull(meetingSession.id))
                .thenReturn(List.of());
        when(participantSessions.save(any(ParticipantSession.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ParticipantService service = new ParticipantService(
                meetings, configurations, meetingSessions, participants, participantSessions,
                users, mock(InvitationService.class), mock(SfuRoomClient.class),
                mock(org.springframework.beans.factory.ObjectProvider.class));

        var response = service.leave(meetingId, userId);

        assertEquals(AdmissionStatus.WAITING, response.admissionStatus());
        org.junit.jupiter.api.Assertions.assertNotNull(response.leftAt());
        org.junit.jupiter.api.Assertions.assertNotNull(participantSession.leftAt);
    }

    @Test
    void hostCanJoinWhenAutomaticJoinIsDisabled() {
        MeetingRepository meetings = mock(MeetingRepository.class);
        MeetingConfigurationRepository configurations = mock(MeetingConfigurationRepository.class);
        MeetingSessionRepository meetingSessions = mock(MeetingSessionRepository.class);
        MeetingParticipantRepository participants = mock(MeetingParticipantRepository.class);
        ParticipantSessionRepository participantSessions = mock(ParticipantSessionRepository.class);
        UserRepository users = mock(UserRepository.class);

        UUID meetingId = UUID.randomUUID();
        UUID hostId = UUID.randomUUID();
        Meeting meeting = new Meeting();
        meeting.id = meetingId;
        meeting.status = MeetingStatus.LIVE;
        meeting.host = new User();
        meeting.host.id = hostId;
        User host = meeting.host;
        MeetingConfiguration configuration = new MeetingConfiguration();
        configuration.allowParticipantAutoJoin = false;
        MeetingParticipant hostParticipant = new MeetingParticipant();
        hostParticipant.id = UUID.randomUUID();
        hostParticipant.meeting = meeting;
        hostParticipant.user = host;
        hostParticipant.participantRole = com.app.leafmeeting.constants.enums.ParticipantRole.HOST;
        hostParticipant.admissionStatus = AdmissionStatus.WAITING;
        meeting.maxParticipants = 1;
        MeetingSession session = new MeetingSession();
        session.id = UUID.randomUUID();
        session.status = MeetingSessionStatus.LIVE;

        when(meetings.findById(meetingId)).thenReturn(Optional.of(meeting));
        when(configurations.findByMeeting_Id(meetingId)).thenReturn(Optional.of(configuration));
        when(users.findById(hostId)).thenReturn(Optional.of(host));
        when(participants.findByMeeting_IdAndUser_Id(meetingId, hostId)).thenReturn(Optional.of(hostParticipant));
        when(meetingSessions.findFirstByMeeting_IdAndStatusOrderBySessionNumberDesc(
                        meetingId, MeetingSessionStatus.LIVE))
                .thenReturn(Optional.of(session));
        when(participantSessions.findAllByParticipant_IdOrderByJoinedAtDesc(hostParticipant.id))
                .thenReturn(List.of());

        ParticipantService service = new ParticipantService(
                meetings, configurations, meetingSessions, participants, participantSessions,
                users, mock(InvitationService.class), mock(SfuRoomClient.class),
                mock(org.springframework.beans.factory.ObjectProvider.class));

        var response = service.join(meetingId, hostId, null);

        assertEquals(AdmissionStatus.ADMITTED, response.admissionStatus());
        verify(participantSessions).save(any());
        assertEquals(com.app.leafmeeting.constants.enums.ParticipantRole.HOST, hostParticipant.participantRole);
        verify(participants).save(hostParticipant);
        org.mockito.Mockito.verify(participants, org.mockito.Mockito.never())
                .countByMeeting_IdAndAdmissionStatus(meetingId, AdmissionStatus.ADMITTED);
    }

    @Test
    void onlyHostCanAdmitWaitingParticipant() {
        MeetingRepository meetings = mock(MeetingRepository.class);
        MeetingConfigurationRepository configurations = mock(MeetingConfigurationRepository.class);
        MeetingSessionRepository meetingSessions = mock(MeetingSessionRepository.class);
        MeetingParticipantRepository participants = mock(MeetingParticipantRepository.class);
        ParticipantSessionRepository participantSessions = mock(ParticipantSessionRepository.class);
        UserRepository users = mock(UserRepository.class);
        InvitationService invitations = mock(InvitationService.class);
        SfuRoomClient sfuRoomClient = mock(SfuRoomClient.class);
        UUID meetingId = UUID.randomUUID();
        UUID hostId = UUID.randomUUID();
        Meeting meeting = new Meeting();
        meeting.id = meetingId;
        meeting.host = new User();
        meeting.host.id = hostId;
        meeting.maxParticipants = 5;
        MeetingParticipant participant = new MeetingParticipant();
        participant.id = UUID.randomUUID();
        participant.meeting = meeting;
        participant.user = new User();
        participant.user.id = UUID.randomUUID();
        participant.participantRole = com.app.leafmeeting.constants.enums.ParticipantRole.PARTICIPANT;
        participant.admissionStatus = AdmissionStatus.WAITING;
        when(participants.findWithUserById(participant.id)).thenReturn(Optional.of(participant));
        when(participants.countByMeeting_IdAndAdmissionStatus(meetingId, AdmissionStatus.ADMITTED)).thenReturn(0L);
        when(participants.save(any(MeetingParticipant.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(participantSessions.findAllByParticipant_IdOrderByJoinedAtDesc(participant.id)).thenReturn(List.of());

        ParticipantService service = new ParticipantService(
                meetings, configurations, meetingSessions, participants, participantSessions,
                users, invitations, sfuRoomClient, mock(org.springframework.beans.factory.ObjectProvider.class));
        var request = new com.app.leafmeeting.dtos.AdmitParticipantRequest(participant.id);

        assertThrows(AuthException.class, () -> service.admit(meetingId, UUID.randomUUID(), request));
        assertEquals(AdmissionStatus.WAITING, participant.admissionStatus);
        assertEquals(AdmissionStatus.ADMITTED, service.admit(meetingId, hostId, request).admissionStatus());
        org.junit.jupiter.api.Assertions.assertTrue(participant.hostAdmitted);
    }

    @Test
    void hostCannotBeAdmittedAsWaitingParticipant() {
        MeetingParticipant participant = new MeetingParticipant();
        participant.id = UUID.randomUUID();
        participant.meeting = new Meeting();
        participant.meeting.id = UUID.randomUUID();
        participant.meeting.host = new User();
        participant.meeting.host.id = UUID.randomUUID();
        participant.user = participant.meeting.host;
        participant.participantRole = com.app.leafmeeting.constants.enums.ParticipantRole.HOST;
        participant.admissionStatus = AdmissionStatus.WAITING;
        MeetingRepository meetings = mock(MeetingRepository.class);
        MeetingParticipantRepository participants = mock(MeetingParticipantRepository.class);
        when(participants.findWithUserById(participant.id)).thenReturn(Optional.of(participant));
        ParticipantService service = new ParticipantService(
                meetings, mock(MeetingConfigurationRepository.class),
                mock(MeetingSessionRepository.class), participants,
                mock(ParticipantSessionRepository.class), mock(UserRepository.class),
                mock(InvitationService.class), mock(SfuRoomClient.class),
                mock(org.springframework.beans.factory.ObjectProvider.class));

        assertThrows(AuthException.class, () -> service.admit(
                participant.meeting.id, participant.meeting.host.id,
                new com.app.leafmeeting.dtos.AdmitParticipantRequest(participant.id)));
        org.mockito.Mockito.verify(participants, org.mockito.Mockito.never()).save(participant);
    }

    @Test
    void previouslyAutoAdmittedParticipantMustWaitWhenAutoJoinIsDisabled() {
        MeetingRepository meetings = mock(MeetingRepository.class);
        MeetingConfigurationRepository configurations = mock(MeetingConfigurationRepository.class);
        MeetingSessionRepository meetingSessions = mock(MeetingSessionRepository.class);
        MeetingParticipantRepository participants = mock(MeetingParticipantRepository.class);
        ParticipantSessionRepository participantSessions = mock(ParticipantSessionRepository.class);
        UserRepository users = mock(UserRepository.class);

        UUID meetingId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Meeting meeting = new Meeting();
        meeting.id = meetingId;
        meeting.status = MeetingStatus.LIVE;
        User user = new User();
        user.id = userId;
        MeetingConfiguration configuration = new MeetingConfiguration();
        configuration.allowParticipantAutoJoin = false;
        MeetingSession meetingSession = new MeetingSession();
        meetingSession.id = UUID.randomUUID();
        meetingSession.status = MeetingSessionStatus.LIVE;
        MeetingParticipant participant = new MeetingParticipant();
        participant.id = UUID.randomUUID();
        participant.meeting = meeting;
        participant.user = user;
        participant.admissionStatus = AdmissionStatus.ADMITTED;
        participant.hostAdmitted = false;

        when(meetings.findById(meetingId)).thenReturn(Optional.of(meeting));
        when(configurations.findByMeeting_Id(meetingId)).thenReturn(Optional.of(configuration));
        when(meetingSessions.findFirstByMeeting_IdAndStatusOrderBySessionNumberDesc(
                meetingId, MeetingSessionStatus.LIVE)).thenReturn(Optional.of(meetingSession));
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(participants.findByMeeting_IdAndUser_Id(meetingId, userId)).thenReturn(Optional.of(participant));
        when(participants.save(any(MeetingParticipant.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(participantSessions.findAllByParticipant_IdOrderByJoinedAtDesc(participant.id)).thenReturn(List.of());

        ParticipantService service = new ParticipantService(
                meetings, configurations, meetingSessions, participants, participantSessions,
                users, mock(InvitationService.class), mock(SfuRoomClient.class),
                mock(org.springframework.beans.factory.ObjectProvider.class));

        var response = service.join(meetingId, userId, null);

        assertEquals(AdmissionStatus.WAITING, response.admissionStatus());
        verify(participants).save(participant);
        verify(participantSessions).save(any(ParticipantSession.class));
    }

    @Test
    void hostApprovedParticipantCanJoinWhenAutoJoinIsDisabled() {
        MeetingRepository meetings = mock(MeetingRepository.class);
        MeetingConfigurationRepository configurations = mock(MeetingConfigurationRepository.class);
        MeetingSessionRepository meetingSessions = mock(MeetingSessionRepository.class);
        MeetingParticipantRepository participants = mock(MeetingParticipantRepository.class);
        ParticipantSessionRepository participantSessions = mock(ParticipantSessionRepository.class);
        UserRepository users = mock(UserRepository.class);

        UUID meetingId = UUID.randomUUID();
        UUID hostId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Meeting meeting = new Meeting();
        meeting.id = meetingId;
        meeting.status = MeetingStatus.LIVE;
        meeting.maxParticipants = 5;
        meeting.host = new User();
        meeting.host.id = hostId;
        User user = new User();
        user.id = userId;
        MeetingConfiguration configuration = new MeetingConfiguration();
        configuration.allowParticipantAutoJoin = false;
        MeetingParticipant participant = new MeetingParticipant();
        participant.id = UUID.randomUUID();
        participant.meeting = meeting;
        participant.user = user;
        participant.admissionStatus = AdmissionStatus.WAITING;
        MeetingSession session = new MeetingSession();
        session.id = UUID.randomUUID();
        session.status = MeetingSessionStatus.LIVE;
        when(meetings.findById(meetingId)).thenReturn(Optional.of(meeting));
        when(configurations.findByMeeting_Id(meetingId)).thenReturn(Optional.of(configuration));
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(participants.findByMeeting_IdAndUser_Id(meetingId, userId)).thenReturn(Optional.of(participant));
        when(participants.findWithUserById(participant.id)).thenReturn(Optional.of(participant));
        when(participants.countByMeeting_IdAndAdmissionStatus(meetingId, AdmissionStatus.ADMITTED)).thenReturn(0L);
        when(participants.save(any(MeetingParticipant.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(meetingSessions.findFirstByMeeting_IdAndStatusOrderBySessionNumberDesc(
                        meetingId, MeetingSessionStatus.LIVE))
                .thenReturn(Optional.of(session));
        when(participantSessions.findAllByParticipant_IdOrderByJoinedAtDesc(participant.id)).thenReturn(List.of());

        ParticipantService service = new ParticipantService(
                meetings, configurations, meetingSessions, participants, participantSessions,
                users, mock(InvitationService.class), mock(SfuRoomClient.class),
                mock(org.springframework.beans.factory.ObjectProvider.class));

        service.admit(meetingId, hostId, new com.app.leafmeeting.dtos.AdmitParticipantRequest(participant.id));
        var response = service.join(meetingId, userId, null);

        assertEquals(AdmissionStatus.ADMITTED, response.admissionStatus());
        assertEquals(true, participant.hostAdmitted);
        verify(participantSessions).save(any());
    }

    @Test
    void joinCreatesParticipantAndSessionForLiveMeeting() {
        MeetingRepository meetings = mock(MeetingRepository.class);
        MeetingSessionRepository meetingSessions = mock(MeetingSessionRepository.class);
        MeetingParticipantRepository participants = mock(MeetingParticipantRepository.class);
        ParticipantSessionRepository participantSessions = mock(ParticipantSessionRepository.class);
        UserRepository users = mock(UserRepository.class);
        InvitationService invitations = mock(InvitationService.class);
        SfuRoomClient sfuRoomClient = mock(SfuRoomClient.class);

        UUID meetingId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Meeting meeting = new Meeting();
        meeting.id = meetingId;
        meeting.status = MeetingStatus.LIVE;
        meeting.maxParticipants = 5;
        MeetingSession session = new MeetingSession();
        session.id = UUID.randomUUID();
        session.status = MeetingSessionStatus.LIVE;
        User user = new User();
        user.id = userId;
        MeetingParticipant participant = new MeetingParticipant();
        participant.id = UUID.randomUUID();
        participant.meeting = meeting;
        participant.user = user;
        participant.admissionStatus = AdmissionStatus.ADMITTED;

        when(meetings.findById(meetingId)).thenReturn(Optional.of(meeting));
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(participants.findByMeeting_IdAndUser_Id(meetingId, userId)).thenReturn(Optional.empty());
        when(participants.countByMeeting_IdAndAdmissionStatus(meetingId, AdmissionStatus.ADMITTED)).thenReturn(1L);
        when(participants.save(any(MeetingParticipant.class))).thenReturn(participant);
        when(meetingSessions.findFirstByMeeting_IdAndStatusOrderBySessionNumberDesc(
                        meetingId, MeetingSessionStatus.LIVE))
                .thenReturn(Optional.of(session));
        when(participantSessions.findAllByParticipant_IdOrderByJoinedAtDesc(participant.id)).thenReturn(List.of());

        ParticipantService service = new ParticipantService(
                meetings, mock(MeetingConfigurationRepository.class), meetingSessions, participants,
                participantSessions, users, invitations, sfuRoomClient,
                mock(org.springframework.beans.factory.ObjectProvider.class));

        var response = service.join(meetingId, userId, null);

        assertEquals(participant.id, response.id());
        verify(participantSessions).save(any());
    }

    @Test
    void joinCallsSfuJoinPeerWhenSessionHasSfuRoom() {
        MeetingRepository meetings = mock(MeetingRepository.class);
        MeetingSessionRepository meetingSessions = mock(MeetingSessionRepository.class);
        MeetingParticipantRepository participants = mock(MeetingParticipantRepository.class);
        ParticipantSessionRepository participantSessions = mock(ParticipantSessionRepository.class);
        UserRepository users = mock(UserRepository.class);
        InvitationService invitations = mock(InvitationService.class);
        SfuRoomClient sfuRoomClient = mock(SfuRoomClient.class);

        UUID meetingId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID sfuRoomId = UUID.randomUUID();

        Meeting meeting = new Meeting();
        meeting.id = meetingId;
        meeting.status = MeetingStatus.LIVE;
        meeting.maxParticipants = 10;

        MeetingSession session = new MeetingSession();
        session.id = UUID.randomUUID();
        session.status = MeetingSessionStatus.LIVE;
        session.sfuRoomId = sfuRoomId.toString();   // <-- SFU room is provisioned
        session.sfuEndpoint = "http://sfu:8080";

        User user = new User();
        user.id = userId;

        MeetingParticipant participant = new MeetingParticipant();
        participant.id = UUID.randomUUID();
        participant.meeting = meeting;
        participant.user = user;
        participant.admissionStatus = AdmissionStatus.ADMITTED;

        when(meetings.findById(meetingId)).thenReturn(Optional.of(meeting));
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(participants.findByMeeting_IdAndUser_Id(meetingId, userId)).thenReturn(Optional.of(participant));
        when(meetingSessions.findFirstByMeeting_IdAndStatusOrderBySessionNumberDesc(
                        meetingId, MeetingSessionStatus.LIVE))
                .thenReturn(Optional.of(session));
        when(participantSessions.findAllByParticipant_IdOrderByJoinedAtDesc(participant.id)).thenReturn(List.of());

        ParticipantService service = new ParticipantService(
                meetings, mock(MeetingConfigurationRepository.class), meetingSessions, participants,
                participantSessions, users, invitations, sfuRoomClient,
                mock(org.springframework.beans.factory.ObjectProvider.class));

        service.join(meetingId, userId, null);

        verify(sfuRoomClient).joinPeer(sfuRoomId, userId.toString());
    }

    @Test
    void joinReactivatesDisconnectedParticipantSessionWithinReconnectGracePeriod() {
        MeetingRepository meetings = mock(MeetingRepository.class);
        MeetingSessionRepository meetingSessions = mock(MeetingSessionRepository.class);
        MeetingParticipantRepository participants = mock(MeetingParticipantRepository.class);
        ParticipantSessionRepository participantSessions = mock(ParticipantSessionRepository.class);
        UserRepository users = mock(UserRepository.class);
        InvitationService invitations = mock(InvitationService.class);
        SfuRoomClient sfuRoomClient = mock(SfuRoomClient.class);

        UUID meetingId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Meeting meeting = new Meeting();
        meeting.id = meetingId;
        meeting.status = MeetingStatus.LIVE;
        MeetingSession session = new MeetingSession();
        session.id = UUID.randomUUID();
        session.status = MeetingSessionStatus.LIVE;
        session.sfuRoomId = UUID.randomUUID().toString();
        User user = new User();
        user.id = userId;
        MeetingParticipant participant = new MeetingParticipant();
        participant.id = UUID.randomUUID();
        participant.meeting = meeting;
        participant.user = user;
        participant.admissionStatus = AdmissionStatus.ADMITTED;
        ParticipantSession disconnectedSession = new ParticipantSession();
        disconnectedSession.id = UUID.randomUUID();
        disconnectedSession.meetingSession = session;
        disconnectedSession.participant = participant;
        disconnectedSession.leftAt = Instant.now().minusSeconds(5);
        disconnectedSession.connectionStatus = ConnectionStatus.DISCONNECTED;

        when(meetings.findById(meetingId)).thenReturn(Optional.of(meeting));
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(participants.findByMeeting_IdAndUser_Id(meetingId, userId)).thenReturn(Optional.of(participant));
        when(meetingSessions.findFirstByMeeting_IdAndStatusOrderBySessionNumberDesc(
                        meetingId, MeetingSessionStatus.LIVE))
                .thenReturn(Optional.of(session));
        when(participantSessions.findAllByParticipant_IdOrderByJoinedAtDesc(participant.id))
                .thenReturn(List.of(disconnectedSession));

        ParticipantService service = new ParticipantService(
                meetings, mock(MeetingConfigurationRepository.class), meetingSessions, participants,
                participantSessions, users, invitations, sfuRoomClient,
                mock(org.springframework.beans.factory.ObjectProvider.class));
        ReflectionTestUtils.setField(service, "reconnectGracePeriodSeconds", 30L);

        service.join(meetingId, userId, null);

        assertNull(disconnectedSession.leftAt);
        assertEquals(ConnectionStatus.CONNECTED, disconnectedSession.connectionStatus);
        verify(participantSessions).save(disconnectedSession);
        verify(sfuRoomClient).leavePeer(UUID.fromString(session.sfuRoomId), userId.toString());
        verify(sfuRoomClient).joinPeer(UUID.fromString(session.sfuRoomId), userId.toString());
    }
}
