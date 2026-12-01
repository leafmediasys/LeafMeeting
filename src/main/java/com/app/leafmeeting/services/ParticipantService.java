package com.app.leafmeeting.services;

import com.app.leafmeeting.adapters.sfu.SfuRoomClient;
import com.app.leafmeeting.constants.enums.AdmissionStatus;
import com.app.leafmeeting.constants.enums.ConnectionStatus;
import com.app.leafmeeting.constants.enums.InvitationStatus;
import com.app.leafmeeting.constants.enums.MeetingSessionStatus;
import com.app.leafmeeting.constants.enums.MeetingStatus;
import com.app.leafmeeting.constants.enums.ParticipantRole;
import com.app.leafmeeting.dtos.AdmitParticipantRequest;
import com.app.leafmeeting.dtos.JoinMeetingRequest;
import com.app.leafmeeting.dtos.PageResponse;
import com.app.leafmeeting.dtos.ParticipantResponse;
import com.app.leafmeeting.models.Meeting;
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
import java.util.Objects;
import java.util.UUID;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.hibernate.Hibernate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ParticipantService {

    private static final Logger log = LoggerFactory.getLogger(ParticipantService.class);

    private final MeetingRepository meetingRepository;
    private final MeetingConfigurationRepository meetingConfigurationRepository;
    private final MeetingSessionRepository meetingSessionRepository;
    private final MeetingParticipantRepository participantRepository;
    private final ParticipantSessionRepository participantSessionRepository;
    private final UserRepository userRepository;
    private final InvitationService invitationService;
    private final SfuRoomClient sfuRoomClient;
    private final ObjectProvider<MeetingService> meetingServiceProvider;

    @Value("${app.meeting.reconnect-grace-period-seconds}")
    private long reconnectGracePeriodSeconds;

    public ParticipantService(
            MeetingRepository meetingRepository,
            MeetingConfigurationRepository meetingConfigurationRepository,
            MeetingSessionRepository meetingSessionRepository,
            MeetingParticipantRepository participantRepository,
            ParticipantSessionRepository participantSessionRepository,
            UserRepository userRepository,
            InvitationService invitationService,
            SfuRoomClient sfuRoomClient,
            ObjectProvider<MeetingService> meetingServiceProvider) {
        this.meetingRepository = meetingRepository;
        this.meetingConfigurationRepository = meetingConfigurationRepository;
        this.meetingSessionRepository = meetingSessionRepository;
        this.participantRepository = participantRepository;
        this.participantSessionRepository = participantSessionRepository;
        this.userRepository = userRepository;
        this.invitationService = invitationService;
        this.sfuRoomClient = sfuRoomClient;
        this.meetingServiceProvider = meetingServiceProvider;
    }

    @Transactional
    public ParticipantResponse join(UUID meetingId, UUID userId, JoinMeetingRequest request) {
        Meeting meeting = findMeeting(meetingId);
        if (meeting.status != MeetingStatus.LIVE) {
            throw conflict("MEETING_NOT_LIVE", "Meeting is not currently live");
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> notFound("USER_NOT_FOUND", "User was not found"));
        boolean allowParticipantAutoJoin = !Boolean.FALSE.equals(
                meetingConfigurationRepository.findByMeeting_Id(meetingId)
                        .map(configuration -> configuration.allowParticipantAutoJoin)
                        .orElse(null));
        MeetingParticipant participant = participantRepository.findByMeeting_IdAndUser_Id(meetingId, userId)
                .orElseGet(() -> createParticipant(meeting, user, allowParticipantAutoJoin));
        boolean isHost = participant.participantRole == ParticipantRole.HOST
                || userId.equals(resolveHostId(meeting));

        if (isHost) {
            participant.participantRole = ParticipantRole.HOST;
            if (participant.admissionStatus != AdmissionStatus.ADMITTED) {
                participant.admissionStatus = AdmissionStatus.ADMITTED;
                participantRepository.save(participant);
            }
        }
        if (participant.admissionStatus == AdmissionStatus.REJECTED) {
            if (!isHost && !allowParticipantAutoJoin) {
                participant.admissionStatus = AdmissionStatus.WAITING;
                participant.hostAdmitted = false;
                participantRepository.save(participant);
            } else if (!isHost) {
                participant.admissionStatus = AdmissionStatus.ADMITTED;
                participantRepository.save(participant);
            }
        }
        boolean hostAdmitted = Boolean.TRUE.equals(participant.hostAdmitted);
        boolean requiresHostAdmission = !isHost
                && !allowParticipantAutoJoin
                && !hostAdmitted;
        if (requiresHostAdmission
                && participant.admissionStatus == AdmissionStatus.ADMITTED) {
            participant.admissionStatus = AdmissionStatus.WAITING;
        }
        if (participant.admissionStatus == AdmissionStatus.WAITING) {
            if (requiresHostAdmission) {
                participantRepository.save(participant);
                ensureWaitingParticipantSession(meetingId, participant, request);
                return toResponse(participant);
            }
            if (!isHost && participantRepository.countByMeeting_IdAndAdmissionStatus(
                            meetingId, AdmissionStatus.ADMITTED)
                    >= meeting.maxParticipants) {
                throw conflict("MEETING_FULL", "Meeting has reached its participant limit");
            }
            participant.admissionStatus = AdmissionStatus.ADMITTED;
            participantRepository.save(participant);
        }

        MeetingSession session = meetingSessionRepository
                .findFirstByMeeting_IdAndStatusOrderBySessionNumberDesc(
                        meetingId, MeetingSessionStatus.LIVE)
                .orElseThrow(() -> conflict("LIVE_SESSION_NOT_FOUND", "Live meeting session was not found"));
        List<ParticipantSession> participantSessions =
                participantSessionRepository.findAllByParticipant_IdOrderByJoinedAtDesc(participant.id);
        boolean alreadyConnected = participantSessions.stream()
                .anyMatch(existing -> existing.meetingSession.id.equals(session.id) && existing.leftAt == null);
        boolean reconnecting = false;
        boolean staleDisconnectedSession = false;
        if (!alreadyConnected) {
            Instant reconnectCutoff = Instant.now().minus(reconnectGracePeriodSeconds, ChronoUnit.SECONDS);
            ParticipantSession previousSession = participantSessions.stream()
                    .filter(existing -> existing.meetingSession.id.equals(session.id)
                            && existing.leftAt != null)
                    .findFirst()
                    .orElse(null);
            if (previousSession != null
                    && previousSession.connectionStatus == ConnectionStatus.DISCONNECTED
                    && previousSession.leftAt.isAfter(reconnectCutoff)) {
                previousSession.leftAt = null;
                previousSession.connectionStatus = ConnectionStatus.CONNECTED;
                participantSessionRepository.save(previousSession);
                reconnecting = true;
            } else {
                staleDisconnectedSession = previousSession != null;
                ParticipantSession participantSession = new ParticipantSession();
                participantSession.meetingSession = session;
                participantSession.participant = participant;
                participantSession.deviceType = request == null ? null : trimToNull(request.deviceType());
                participantSessionRepository.save(participantSession);
            }
        }

        // Register this peer in the SFU room (best-effort).
        if (session.sfuRoomId != null) {
            UUID sfuRoomId = UUID.fromString(session.sfuRoomId);
            if (reconnecting || staleDisconnectedSession) {
                try {
                    sfuRoomClient.leavePeer(sfuRoomId, userId.toString());
                } catch (Exception ex) {
                    log.warn("Could not clear stale peer {} from SFU room {}: {}",
                            userId, session.sfuRoomId, ex.getMessage());
                }
            }
            try {
                sfuRoomClient.joinPeer(sfuRoomId, userId.toString());
                log.info("Peer {} {} in SFU room {}",
                        userId, reconnecting ? "reconnected" : "registered", session.sfuRoomId);
            } catch (Exception ex) {
                log.warn("SFU joinPeer failed for user {} in room {} — ignoring: {}",
                        userId, session.sfuRoomId, ex.getMessage());
            }
        }

        return toResponse(participant);
    }

    @Transactional
    public ParticipantResponse leave(UUID meetingId, UUID userId) {
        MeetingParticipant participant = participantRepository.findByMeeting_IdAndUser_Id(meetingId, userId)
                .orElseThrow(() -> notFound("PARTICIPANT_NOT_FOUND", "Participant was not found"));

        // Find and close any open participant session, capturing the meeting session for SFU cleanup.
        final String[] sfuRoomId = {null};
        final UUID[] currentSessionId = {null};
        participantSessionRepository.findAllByParticipant_IdOrderByJoinedAtDesc(participant.id).stream()
                .filter(session -> session.meetingSession != null
                        && session.meetingSession.status == MeetingSessionStatus.LIVE
                        && session.leftAt == null)
                .findFirst()
                .ifPresent(session -> {
                    if (session.leftAt == null) {
                        session.leftAt = Instant.now();
                    }
                    participantSessionRepository.save(session);
                    sfuRoomId[0] = session.meetingSession.sfuRoomId;
                    currentSessionId[0] = session.meetingSession.id;
                });

        // Remove this peer from the SFU room (best-effort).
        if (sfuRoomId[0] != null) {
            try {
                sfuRoomClient.leavePeer(UUID.fromString(sfuRoomId[0]), userId.toString());
                log.info("Peer {} removed from SFU room {}", userId, sfuRoomId[0]);
            } catch (Exception ex) {
                log.warn("SFU leavePeer failed for user {} in room {} — ignoring: {}",
                        userId, sfuRoomId[0], ex.getMessage());
            }
        }

        // Check if all participants left this meeting session; if empty, close the meeting
        if (currentSessionId[0] != null) {
            long activeCount = participantSessionRepository
                    .findAllByMeetingSession_IdAndLeftAtIsNull(currentSessionId[0])
                    .size();
            if (activeCount == 0) {
                log.info("Meeting {} has 0 active participants remaining — auto-closing meeting", meetingId);
                meetingServiceProvider.ifAvailable(service -> {
                    try {
                        service.end(meetingId);
                    } catch (Exception ex) {
                        log.warn("Could not auto-close empty meeting {}: {}", meetingId, ex.getMessage());
                    }
                });
            }
        }

        return toResponse(participant);
    }

    @Transactional(readOnly = true)
    public PageResponse<ParticipantResponse> list(UUID meetingId, int page, int size) {
        ensureMeetingExists(meetingId);
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Order.asc("createdAt")));
        Page<MeetingParticipant> participants = participantRepository.findAllByMeeting_Id(meetingId, pageable);
        return new PageResponse<>(
                participants.getContent().stream().map(this::toResponse).toList(),
                participants.getNumber(),
                participants.getSize(),
                participants.getTotalElements(),
                participants.getTotalPages());
    }

    @Transactional
    public ParticipantResponse admit(UUID meetingId, UUID hostUserId, AdmitParticipantRequest request) {
        MeetingParticipant participant = participantRepository.findWithUserById(request.participantId())
                .filter(candidate -> candidate.meeting.id.equals(meetingId))
                .orElseThrow(() -> notFound("PARTICIPANT_NOT_FOUND", "Participant was not found"));
        ensureMeetingOwner(participant.meeting, hostUserId, "admit");
        if (participant.participantRole == ParticipantRole.HOST
                || Objects.equals(resolveHostId(participant.meeting), resolveUserId(participant.user))) {
            throw conflict("HOST_ADMISSION_NOT_REQUIRED", "The meeting host does not require admission");
        }
        if (participant.admissionStatus != AdmissionStatus.WAITING) {
            throw conflict("PARTICIPANT_NOT_WAITING", "Participant is not waiting for admission");
        }
        if (participantRepository.countByMeeting_IdAndAdmissionStatus(
                        meetingId, AdmissionStatus.ADMITTED)
                >= participant.meeting.maxParticipants) {
            throw conflict("MEETING_FULL", "Meeting has reached its participant limit");
        }
        participant.admissionStatus = AdmissionStatus.ADMITTED;
        participant.hostAdmitted = true;
        return toResponse(participantRepository.save(participant));
    }

    @Transactional
    public ParticipantResponse deny(UUID meetingId, UUID hostUserId, AdmitParticipantRequest request) {
        MeetingParticipant participant = participantRepository.findWithUserById(request.participantId())
                .filter(candidate -> candidate.meeting.id.equals(meetingId))
                .orElseThrow(() -> notFound("PARTICIPANT_NOT_FOUND", "Participant was not found"));
        ensureMeetingOwner(participant.meeting, hostUserId, "deny");
        if (participant.participantRole == ParticipantRole.HOST) {
            throw conflict("HOST_DENIAL_NOT_APPLICABLE", "The meeting host cannot be denied");
        }
        if (participant.admissionStatus != AdmissionStatus.WAITING) {
            throw conflict("PARTICIPANT_NOT_WAITING", "Participant is not waiting for admission");
        }
        participant.admissionStatus = AdmissionStatus.REJECTED;
        participant.hostAdmitted = false;
        return toResponse(participantRepository.save(participant));
    }

    private MeetingParticipant createParticipant(Meeting meeting, User user, boolean allowParticipantAutoJoin) {
        if (allowParticipantAutoJoin
                && participantRepository.countByMeeting_IdAndAdmissionStatus(
                        meeting.id, AdmissionStatus.ADMITTED)
                >= meeting.maxParticipants) {
            throw conflict("MEETING_FULL", "Meeting has reached its participant limit");
        }
        MeetingParticipant participant = new MeetingParticipant();
        participant.meeting = meeting;
        participant.user = user;
        boolean isHost = meeting.host != null && user.id.equals(meeting.host.id);
        participant.participantRole = isHost ? ParticipantRole.HOST : ParticipantRole.PARTICIPANT;
        participant.invitationStatus = invitationService.hasAcceptedInvitation(meeting.id, user.id)
                ? InvitationStatus.ACCEPTED
                : InvitationStatus.PENDING;
        participant.admissionStatus = isHost || allowParticipantAutoJoin
                ? AdmissionStatus.ADMITTED
                : AdmissionStatus.WAITING;
        return participantRepository.save(participant);
    }

    private void ensureWaitingParticipantSession(
            UUID meetingId, MeetingParticipant participant, JoinMeetingRequest request) {
        MeetingSession session = meetingSessionRepository
                .findFirstByMeeting_IdAndStatusOrderBySessionNumberDesc(
                        meetingId, MeetingSessionStatus.LIVE)
                .orElseThrow(() -> conflict("LIVE_SESSION_NOT_FOUND", "Live meeting session was not found"));
        boolean alreadyConnected = participantSessionRepository
                .findAllByParticipant_IdOrderByJoinedAtDesc(participant.id).stream()
                .anyMatch(existing -> existing.meetingSession.id.equals(session.id) && existing.leftAt == null);
        if (alreadyConnected) return;

        ParticipantSession participantSession = new ParticipantSession();
        participantSession.meetingSession = session;
        participantSession.participant = participant;
        participantSession.deviceType = request == null ? null : trimToNull(request.deviceType());
        participantSessionRepository.save(participantSession);
    }

    private Meeting findMeeting(UUID meetingId) {
        return meetingRepository.findById(meetingId)
                .orElseThrow(() -> notFound("MEETING_NOT_FOUND", "Meeting was not found"));
    }

    private UUID resolveHostId(Meeting meeting) {
        if (meeting == null || meeting.host == null) {
            return null;
        }
        User unproxied = Hibernate.unproxy(meeting.host, User.class);
        return unproxied != null ? unproxied.id : null;
    }

    private UUID resolveUserId(User user) {
        if (user == null) {
            return null;
        }
        User unproxied = Hibernate.unproxy(user, User.class);
        return unproxied != null ? unproxied.id : null;
    }

    private void ensureMeetingOwner(Meeting meeting, UUID actorUserId, String action) {
        UUID ownerUserId = resolveHostId(meeting);
        if (ownerUserId == null || !ownerUserId.equals(actorUserId)) {
            log.warn(
                    "Rejected participant admission action: action={}, meetingId={}, actorUserId={}, ownerUserId={}",
                    action,
                    meeting.id,
                    actorUserId,
                    ownerUserId);
            throw new AuthException(
                    HttpStatus.FORBIDDEN,
                    "HOST_REQUIRED",
                    "Only the account that owns this meeting can " + action
                            + ". Sign in with the meeting host account.");
        }
    }

    private void ensureMeetingExists(UUID meetingId) {
        if (!meetingRepository.existsById(meetingId)) {
            throw notFound("MEETING_NOT_FOUND", "Meeting was not found");
        }
    }

    private ParticipantResponse toResponse(MeetingParticipant participant) {
        List<ParticipantSession> sessions =
                participantSessionRepository.findAllByParticipant_IdOrderByJoinedAtDesc(participant.id);
        ParticipantSession latest = sessions.isEmpty() ? null : sessions.get(0);
        return new ParticipantResponse(
                participant.id,
                participant.user == null ? null : participant.user.id,
                ParticipantDisplayName.resolve(participant.user),
                participant.participantRole,
                participant.invitationStatus,
                participant.admissionStatus,
                latest == null ? null : latest.joinedAt,
                latest == null ? null : latest.leftAt);
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private AuthException notFound(String code, String message) {
        return new AuthException(HttpStatus.NOT_FOUND, code, message);
    }

    private AuthException conflict(String code, String message) {
        return new AuthException(HttpStatus.CONFLICT, code, message);
    }
}
