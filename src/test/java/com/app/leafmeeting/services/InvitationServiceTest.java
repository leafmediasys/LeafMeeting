package com.app.leafmeeting.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.app.leafmeeting.constants.enums.AdmissionStatus;
import com.app.leafmeeting.constants.enums.InvitationDecision;
import com.app.leafmeeting.constants.enums.InvitationStatus;
import com.app.leafmeeting.dtos.InvitationResponseRequest;
import com.app.leafmeeting.models.Meeting;
import com.app.leafmeeting.models.MeetingInvitation;
import com.app.leafmeeting.repositories.rdbms.MeetingInvitationRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingParticipantRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingRepository;
import com.app.leafmeeting.repositories.rdbms.UserRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class InvitationServiceTest {

    @Test
    void acceptingInvitationAddsWaitingParticipantAndWritesOutboxEvent() {
        MeetingInvitationRepository invitationRepository = mock(MeetingInvitationRepository.class);
        MeetingRepository meetingRepository = mock(MeetingRepository.class);
        MeetingParticipantRepository participantRepository = mock(MeetingParticipantRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        OutboxService outboxService = mock(OutboxService.class);
        UUID invitationId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Meeting meeting = new Meeting();
        meeting.id = UUID.randomUUID();
        MeetingInvitation invitation = new MeetingInvitation();
        invitation.id = invitationId;
        invitation.meeting = meeting;
        invitation.invitedUser = new com.app.leafmeeting.models.User();
        invitation.invitedUser.id = userId;
        invitation.invitedBy = new com.app.leafmeeting.models.User();
        invitation.invitedBy.id = UUID.randomUUID();
        invitation.responseStatus = InvitationStatus.PENDING;

        when(invitationRepository.findById(invitationId)).thenReturn(Optional.of(invitation));
        when(invitationRepository.save(any(MeetingInvitation.class)))
                .thenAnswer(invocationCall -> invocationCall.getArgument(0));
        when(participantRepository.existsByMeeting_IdAndUser_Id(meeting.id, userId)).thenReturn(false);

        InvitationService service = new InvitationService(
                invitationRepository,
                meetingRepository,
                participantRepository,
                userRepository,
                outboxService,
                new OpaqueTokenService());

        var response = service.respond(
                invitationId, new InvitationResponseRequest(InvitationDecision.ACCEPTED));

        assertEquals(InvitationStatus.ACCEPTED, response.responseStatus());
        verify(participantRepository).save(any());
        verify(outboxService).enqueue(
                org.mockito.ArgumentMatchers.eq("MeetingInvitation"),
                org.mockito.ArgumentMatchers.eq(invitationId.toString()),
                org.mockito.ArgumentMatchers.eq("INVITATION_RESPONDED"),
                any(String.class));
    }
}
