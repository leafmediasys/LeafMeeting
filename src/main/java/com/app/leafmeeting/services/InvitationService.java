package com.app.leafmeeting.services;

import com.app.leafmeeting.constants.enums.InvitationDecision;
import com.app.leafmeeting.constants.enums.InvitationStatus;
import com.app.leafmeeting.constants.enums.AdmissionStatus;
import com.app.leafmeeting.constants.enums.ParticipantRole;
import com.app.leafmeeting.dtos.InvitationResponse;
import com.app.leafmeeting.dtos.InvitationResponseRequest;
import com.app.leafmeeting.dtos.PageResponse;
import com.app.leafmeeting.models.Meeting;
import com.app.leafmeeting.models.MeetingInvitation;
import com.app.leafmeeting.models.MeetingParticipant;
import com.app.leafmeeting.models.User;
import com.app.leafmeeting.repositories.rdbms.MeetingInvitationRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingParticipantRepository;
import com.app.leafmeeting.repositories.rdbms.UserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InvitationService {

    private final MeetingInvitationRepository invitationRepository;
    private final MeetingRepository meetingRepository;
    private final MeetingParticipantRepository participantRepository;
    private final UserRepository userRepository;
    private final OutboxService outboxService;
    private final OpaqueTokenService opaqueTokenService;

    public InvitationService(
            MeetingInvitationRepository invitationRepository,
            MeetingRepository meetingRepository,
            MeetingParticipantRepository participantRepository,
            UserRepository userRepository,
            OutboxService outboxService,
            OpaqueTokenService opaqueTokenService) {
        this.invitationRepository = invitationRepository;
        this.meetingRepository = meetingRepository;
        this.participantRepository = participantRepository;
        this.userRepository = userRepository;
        this.outboxService = outboxService;
        this.opaqueTokenService = opaqueTokenService;
    }

    @Transactional
    public List<InvitationResponse> inviteUsers(UUID meetingId, UUID invitedByUserId, List<UUID> invitedUserIds) {
        Meeting meeting = findMeeting(meetingId);
        User inviter = findUser(invitedByUserId);
        Set<UUID> uniqueIds = new HashSet<>(invitedUserIds);
        if (uniqueIds.size() != invitedUserIds.size()) {
            throw new AuthException(
                    HttpStatus.BAD_REQUEST, "DUPLICATE_INVITEES", "Invitee list contains duplicate users");
        }

        List<MeetingInvitation> invitations = new ArrayList<>();
        for (UUID invitedUserId : invitedUserIds) {
            if (invitedByUserId.equals(invitedUserId)) {
                throw new AuthException(
                        HttpStatus.BAD_REQUEST, "SELF_INVITATION", "You cannot invite yourself");
            }
            User invitee = findUser(invitedUserId);
            if (invitationRepository.findByMeeting_IdAndInvitedUser_Id(meetingId, invitedUserId).isPresent()) {
                throw new AuthException(
                        HttpStatus.CONFLICT, "INVITATION_EXISTS", "An invitation already exists for a user");
            }

            MeetingInvitation invitation = new MeetingInvitation();
            invitation.meeting = meeting;
            invitation.invitedBy = inviter;
            invitation.invitedUser = invitee;
            invitation.invitationCode = createInvitationCode();
            invitations.add(invitationRepository.saveAndFlush(invitation));
        }

        for (MeetingInvitation invitation : invitations) {
            outboxService.enqueue(
                    "MeetingInvitation",
                    invitation.id.toString(),
                    "INVITATION_CREATED",
                    "{\"meetingId\":\"" + meetingId
                            + "\",\"invitationId\":\"" + invitation.id
                            + "\",\"invitedUserId\":\"" + invitation.invitedUser.id + "\"}");
        }
        return invitations.stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public PageResponse<InvitationResponse> listForMeeting(UUID meetingId, int page, int size) {
        if (!meetingRepository.existsById(meetingId)) {
            throw notFound("MEETING_NOT_FOUND", "Meeting was not found");
        }
        Pageable pageable = PageRequest.of(
                page, size, Sort.by(Sort.Order.desc("sentAt"), Sort.Order.asc("id")));
        Page<MeetingInvitation> invitations = invitationRepository.findAllByMeeting_Id(meetingId, pageable);
        return toPage(invitations);
    }

    @Transactional
    public InvitationResponse respond(UUID invitationId, InvitationResponseRequest request) {
        MeetingInvitation invitation = invitationRepository
                .findById(invitationId)
                .orElseThrow(() -> notFound("INVITATION_NOT_FOUND", "Invitation was not found"));
        if (invitation.responseStatus != InvitationStatus.PENDING) {
            throw new AuthException(
                    HttpStatus.CONFLICT, "INVITATION_ALREADY_ANSWERED", "Invitation is no longer pending");
        }
        invitation.responseStatus = request.responseStatus() == InvitationDecision.ACCEPTED
                ? InvitationStatus.ACCEPTED
                : InvitationStatus.REJECTED;
        invitation.respondedAt = Instant.now();
        invitation = invitationRepository.save(invitation);
        if (invitation.responseStatus == InvitationStatus.ACCEPTED
                && !participantRepository.existsByMeeting_IdAndUser_Id(
                        invitation.meeting.id, invitation.invitedUser.id)) {
            MeetingParticipant participant = new MeetingParticipant();
            participant.meeting = invitation.meeting;
            participant.user = invitation.invitedUser;
            participant.participantRole = ParticipantRole.PARTICIPANT;
            participant.invitationStatus = InvitationStatus.ACCEPTED;
            participant.admissionStatus = AdmissionStatus.WAITING;
            participantRepository.save(participant);
        }
        outboxService.enqueue(
                "MeetingInvitation",
                invitation.id.toString(),
                "INVITATION_RESPONDED",
                "{\"meetingId\":\"" + invitation.meeting.id
                        + "\",\"invitationId\":\"" + invitation.id
                        + "\",\"responseStatus\":\"" + invitation.responseStatus.name() + "\"}");
        return toResponse(invitation);
    }

    @Transactional
    public void cancel(UUID invitationId) {
        MeetingInvitation invitation = invitationRepository
                .findById(invitationId)
                .orElseThrow(() -> notFound("INVITATION_NOT_FOUND", "Invitation was not found"));
        if (invitation.responseStatus != InvitationStatus.PENDING) {
            throw new AuthException(
                    HttpStatus.CONFLICT, "INVITATION_ALREADY_ANSWERED", "Only pending invitations can be cancelled");
        }

        invitation.responseStatus = InvitationStatus.CANCELLED;
        invitation.respondedAt = Instant.now();
        invitationRepository.save(invitation);
        outboxService.enqueue(
                "MeetingInvitation",
                invitation.id.toString(),
                "INVITATION_CANCELLED",
                "{\"meetingId\":\"" + invitation.meeting.id
                        + "\",\"invitationId\":\"" + invitation.id
                        + "\",\"invitedUserId\":\"" + invitation.invitedUser.id + "\"}");
    }

    @Transactional(readOnly = true)
    public boolean hasAcceptedInvitation(UUID meetingId, UUID userId) {
        return invitationRepository.findByMeeting_IdAndInvitedUser_Id(meetingId, userId)
                .map(invitation -> invitation.responseStatus == InvitationStatus.ACCEPTED)
                .orElse(false);
    }

    private String createInvitationCode() {
        for (int attempt = 0; attempt < 5; attempt++) {
            String code = opaqueTokenService.generate();
            if (!invitationRepository.existsByInvitationCode(code)) {
                return code;
            }
        }
        throw new AuthException(
                HttpStatus.CONFLICT, "INVITATION_CODE_GENERATION_FAILED", "Could not generate invitation code");
    }

    private Meeting findMeeting(UUID meetingId) {
        return meetingRepository.findById(meetingId)
                .orElseThrow(() -> notFound("MEETING_NOT_FOUND", "Meeting was not found"));
    }

    private User findUser(UUID userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> notFound("USER_NOT_FOUND", "User was not found"));
    }

    private AuthException notFound(String code, String message) {
        return new AuthException(HttpStatus.NOT_FOUND, code, message);
    }

    private InvitationResponse toResponse(MeetingInvitation invitation) {
        return new InvitationResponse(
                invitation.id,
                invitation.meeting.id,
                invitation.invitedBy.id,
                invitation.invitedUser.id,
                invitation.invitationCode,
                invitation.responseStatus,
                invitation.sentAt,
                invitation.respondedAt);
    }

    private PageResponse<InvitationResponse> toPage(Page<MeetingInvitation> page) {
        return new PageResponse<>(
                page.getContent().stream().map(this::toResponse).toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages());
    }
}
