package com.app.leafmeeting.services;

import com.app.leafmeeting.adapters.sfu.SfuRoomClient;
import com.app.leafmeeting.adapters.sfu.SfuRoomClient.SfuRoomResponse;
import com.app.leafmeeting.constants.enums.InvitationStatus;
import com.app.leafmeeting.constants.enums.AdmissionStatus;
import com.app.leafmeeting.constants.enums.MeetingSessionStatus;
import com.app.leafmeeting.constants.enums.MeetingStatus;
import com.app.leafmeeting.constants.enums.MediaProvider;
import com.app.leafmeeting.constants.enums.ParticipantRole;
import com.app.leafmeeting.dtos.AdmitParticipantRequest;
import com.app.leafmeeting.dtos.CreateMeetingRequest;
import com.app.leafmeeting.dtos.InvitationRequest;
import com.app.leafmeeting.dtos.InvitationResponse;
import com.app.leafmeeting.dtos.JoinMeetingRequest;
import com.app.leafmeeting.dtos.MeetingResponse;
import com.app.leafmeeting.dtos.MeetingStartResponse;
import com.app.leafmeeting.dtos.PageResponse;
import com.app.leafmeeting.dtos.ParticipantResponse;
import com.app.leafmeeting.dtos.SfuSessionInfo;
import com.app.leafmeeting.dtos.UpdateMeetingRequest;
import com.app.leafmeeting.models.Meeting;
import com.app.leafmeeting.models.MeetingInvitation;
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
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.Hibernate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MeetingService {

    private static final Logger log = LoggerFactory.getLogger(MeetingService.class);

    private final MeetingRepository meetingRepository;
    private final MeetingSessionRepository meetingSessionRepository;
    private final MeetingParticipantRepository participantRepository;
    private final ParticipantSessionRepository participantSessionRepository;
    private final UserRepository userRepository;
    private final OutboxService outboxService;
    private final InvitationService invitationService;
    private final ParticipantService participantService;
    private final OpaqueTokenService opaqueTokenService;
    private final SfuRoomClient sfuRoomClient;
    private final MeetingConfigurationRepository meetingConfigurationRepository;
    private final ApplicationMeetingDefaultsService defaultsService;

    public MeetingService(
            MeetingRepository meetingRepository,
            MeetingSessionRepository meetingSessionRepository,
            MeetingParticipantRepository participantRepository,
            ParticipantSessionRepository participantSessionRepository,
            UserRepository userRepository,
            OutboxService outboxService,
            InvitationService invitationService,
            ParticipantService participantService,
            OpaqueTokenService opaqueTokenService,
            SfuRoomClient sfuRoomClient,
            MeetingConfigurationRepository meetingConfigurationRepository,
            ApplicationMeetingDefaultsService defaultsService) {
        this.meetingRepository = meetingRepository;
        this.meetingSessionRepository = meetingSessionRepository;
        this.participantRepository = participantRepository;
        this.participantSessionRepository = participantSessionRepository;
        this.userRepository = userRepository;
        this.outboxService = outboxService;
        this.invitationService = invitationService;
        this.participantService = participantService;
        this.opaqueTokenService = opaqueTokenService;
        this.sfuRoomClient = sfuRoomClient;
        this.meetingConfigurationRepository = meetingConfigurationRepository;
        this.defaultsService = defaultsService;
    }

    @Transactional
    public MeetingResponse create(UUID hostUserId, CreateMeetingRequest request) {
        Meeting meeting = buildMeeting(hostUserId, request);
        meeting = meetingRepository.saveAndFlush(meeting);
        saveMeetingConfiguration(meeting, request);
        createHostParticipant(meeting);
        recordEvent(meeting, "MEETING_CREATED");
        if (request.invitedUserIds() != null && !request.invitedUserIds().isEmpty()) {
            invitationService.inviteUsers(meeting.id, hostUserId, request.invitedUserIds());
        }
        return toResponse(meeting);
    }

    @Transactional
    public MeetingStartResponse createInstant(UUID hostUserId, CreateMeetingRequest request) {
        Meeting meeting = buildMeeting(hostUserId, request);
        meeting.scheduledStart = Instant.now();
        meeting.status = MeetingStatus.SCHEDULED;
        meeting = meetingRepository.saveAndFlush(meeting);
        saveMeetingConfiguration(meeting, request);
        createHostParticipant(meeting);
        recordEvent(meeting, "MEETING_CREATED");
        if (request.invitedUserIds() != null && !request.invitedUserIds().isEmpty()) {
            invitationService.inviteUsers(meeting.id, hostUserId, request.invitedUserIds());
        }
        return startMeetingInternal(meeting);
    }

    @Transactional(readOnly = true)
    public MeetingResponse get(UUID meetingId) {
        return toResponse(findMeeting(meetingId));
    }

    @Transactional(readOnly = true)
    public MeetingResponse getByIdOrCode(String identifier) {
        if (identifier == null || identifier.isBlank()) {
            throw badRequest("INVALID_IDENTIFIER", "Meeting identifier must not be blank");
        }
        String trimmed = identifier.trim();
        try {
            UUID uuid = UUID.fromString(trimmed);
            return toResponse(findMeeting(uuid));
        } catch (IllegalArgumentException notUuid) {
            return meetingRepository.findByMeetingCode(trimmed)
                    .map(this::toResponse)
                    .orElseThrow(() -> notFound("MEETING_NOT_FOUND", "Meeting was not found with code: " + trimmed));
        }
    }

    @Transactional
    public MeetingResponse update(UUID meetingId, UpdateMeetingRequest request) {
        Meeting meeting = findMeeting(meetingId);
        if (meeting.status != MeetingStatus.SCHEDULED) {
            throw conflict("MEETING_NOT_EDITABLE", "Only scheduled meetings can be updated");
        }
        if (request.meetingName() != null) {
            if (request.meetingName().isBlank()) {
                throw badRequest("INVALID_MEETING_NAME", "Meeting name must not be blank");
            }
            meeting.meetingName = request.meetingName().trim();
        }
        if (request.description() != null) {
            meeting.description = request.description();
        }
        if (request.scheduledStart() != null) {
            meeting.scheduledStart = request.scheduledStart();
        }
        if (request.scheduledEnd() != null) {
            meeting.scheduledEnd = request.scheduledEnd();
        }
        validateSchedule(meeting.scheduledStart, meeting.scheduledEnd);
        if (request.maxParticipants() != null) {
            meeting.maxParticipants = request.maxParticipants();
        }
        if (request.recordingEnabled() != null) {
            meeting.recordingEnabled = request.recordingEnabled();
        }
        return toResponse(meetingRepository.save(meeting));
    }

    @Transactional
    public MeetingResponse update(UUID meetingId, UUID requesterId, UpdateMeetingRequest request) {
        requireHost(meetingId, requesterId);
        return update(meetingId, request);
    }

    @Transactional
    public MeetingStartResponse start(UUID meetingId) {
        return startMeetingInternal(findMeeting(meetingId));
    }

    @Transactional
    public MeetingStartResponse start(UUID meetingId, UUID requesterId) {
        Meeting meeting = findMeeting(meetingId);
        if (meeting.status == MeetingStatus.LIVE) {
            boolean isHost = meeting.host != null
                    && Objects.equals(meeting.host.id, requesterId);
            boolean isAdmitted = participantRepository
                    .existsByMeeting_IdAndUser_IdAndAdmissionStatus(
                            meetingId, requesterId, AdmissionStatus.ADMITTED);
            if (!isHost && !isAdmitted) {
                throw new AuthException(
                        org.springframework.http.HttpStatus.FORBIDDEN,
                        "PARTICIPANT_REQUIRED",
                        "Only a host or admitted participant can join the live meeting");
            }
        } else {
            requireHost(meetingId, requesterId);
        }
        return startMeetingInternal(meeting);
    }

    @Transactional
    public MeetingResponse end(UUID meetingId) {
        Meeting meeting = findMeeting(meetingId);
        if (meeting.status != MeetingStatus.LIVE) {
            throw conflict("MEETING_NOT_LIVE", "Only live meetings can be ended");
        }
        Instant now = Instant.now();
        MeetingSession session = meetingSessionRepository
                .findFirstByMeeting_IdAndStatusOrderBySessionNumberDesc(
                        meetingId, MeetingSessionStatus.LIVE)
                .orElseThrow(() -> conflict("LIVE_SESSION_NOT_FOUND", "Live meeting session was not found"));
        session.status = MeetingSessionStatus.COMPLETED;
        session.endedAt = now;
        meetingSessionRepository.save(session);
        participantSessionRepository.findAllByMeetingSession_IdAndLeftAtIsNull(session.id)
                .forEach(participantSession -> {
                    participantSession.leftAt = now;
                    participantSessionRepository.save(participantSession);
                });
        meeting.status = MeetingStatus.COMPLETED;
        meeting.actualEnd = now;
        meeting = meetingRepository.save(meeting);
        recordEvent(meeting, "MEETING_ENDED");

        // Tear down the SFU room (best-effort).
        if (session.sfuRoomId != null) {
            try {
                sfuRoomClient.deleteRoom(UUID.fromString(session.sfuRoomId));
            } catch (Exception ex) {
                log.warn("SFU room deletion failed for room {} — ignoring: {}",
                        session.sfuRoomId, ex.getMessage());
            }
        }

        return toResponse(meeting);
    }

    @Transactional
    public MeetingResponse end(UUID meetingId, UUID requesterId) {
        requireHost(meetingId, requesterId);
        return end(meetingId);
    }

    @Transactional(readOnly = true)
    public PageResponse<MeetingResponse> history(UUID hostUserId, int page, int size) {
        Pageable pageable = PageRequest.of(
                page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
        Page<Meeting> meetings = meetingRepository.findAllByHost_IdOrderByCreatedAtDesc(hostUserId, pageable);
        return toPage(meetings);
    }

    private void requireHost(UUID meetingId, UUID requesterId) {
        Meeting meeting = findMeeting(meetingId);
        if (!Objects.equals(resolveHostId(meeting), requesterId)) {
            throw new AuthException(
                    org.springframework.http.HttpStatus.FORBIDDEN,
                    "HOST_REQUIRED",
                    "Only the meeting host can perform this action");
        }
    }

    @Transactional
    public List<InvitationResponse> invite(
            UUID meetingId, UUID invitedByUserId, InvitationRequest request) {
        return invitationService.inviteUsers(meetingId, invitedByUserId, request.invitedUserIds());
    }

    @Transactional
    public ParticipantResponse join(UUID meetingId, UUID userId, JoinMeetingRequest request) {
        Meeting meeting = findMeeting(meetingId);
        if (meeting.status == MeetingStatus.SCHEDULED) {
            startMeetingInternal(meeting);
        }
        return participantService.join(meetingId, userId, request);
    }

    @Transactional
    public ParticipantResponse leave(UUID meetingId, UUID userId) {
        return participantService.leave(meetingId, userId);
    }

    @Transactional(readOnly = true)
    public PageResponse<ParticipantResponse> listParticipants(UUID meetingId, int page, int size) {
        return participantService.list(meetingId, page, size);
    }

    @Transactional
    public ParticipantResponse admit(UUID meetingId, UUID hostUserId, AdmitParticipantRequest request) {
        return participantService.admit(meetingId, hostUserId, request);
    }

    @Transactional
    public ParticipantResponse deny(UUID meetingId, UUID hostUserId, AdmitParticipantRequest request) {
        return participantService.deny(meetingId, hostUserId, request);
    }

    @Transactional(readOnly = true)
    public String getHostUserId(UUID meetingId) {
        return meetingRepository.findHostIdById(meetingId)
                .map(UUID::toString)
                .orElse(null);
    }

    @Transactional(readOnly = true)
    public PageResponse<InvitationResponse> listInvitations(UUID meetingId, int page, int size) {
        return invitationService.listForMeeting(meetingId, page, size);
    }

    private Meeting buildMeeting(UUID hostUserId, CreateMeetingRequest request) {
        validateSchedule(request.scheduledStart(), request.scheduledEnd());
        User host = userRepository.findById(hostUserId)
                .orElseThrow(() -> notFound("USER_NOT_FOUND", "User was not found"));
        Meeting meeting = new Meeting();
        meeting.meetingCode = createMeetingCode();
        meeting.meetingName = request.meetingName().trim();
        meeting.description = request.description();
        meeting.host = host;
        meeting.scheduledStart = request.scheduledStart();
        meeting.scheduledEnd = request.scheduledEnd();
        var defaults = defaultsService.getDefaults();
        meeting.maxParticipants = valueOrDefault(request.maxParticipants(), 100);
        meeting.recordingEnabled = valueOrDefault(request.recordingEnabled(), defaults.recordingEnabled());
        return meeting;
    }

    private void saveMeetingConfiguration(Meeting meeting, CreateMeetingRequest request) {
        var defaults = defaultsService.getDefaults();
        var configuration = new com.app.leafmeeting.models.MeetingConfiguration();
        configuration.meeting = meeting;
        configuration.maxDurationMinutes = defaults.maxDurationMinutes();
        configuration.storageLimitBytes = defaults.storageLimitBytes();
        configuration.recordingLimitMinutes = defaults.recordingLimitMinutes();
        configuration.recordingMaxSizeBytes = defaults.recordingMaxSizeBytes();
        configuration.recordingRetentionDays = defaults.recordingRetentionDays();
        configuration.allowScreenSharing =
                valueOrDefault(request.allowScreenSharing(), defaults.allowScreenSharing());
        configuration.allowChat = valueOrDefault(request.allowChat(), defaults.allowChat());
        configuration.allowParticipantAutoJoin =
                valueOrDefault(request.allowParticipantAutoJoin(), defaults.allowParticipantAutoJoin());
        meetingConfigurationRepository.save(configuration);
    }

    private MeetingStartResponse startMeetingInternal(Meeting meeting) {
        if (meeting.status == MeetingStatus.LIVE) {
            MeetingSession existing = meetingSessionRepository
                    .findFirstByMeeting_IdAndStatusOrderBySessionNumberDesc(
                            meeting.id, MeetingSessionStatus.LIVE)
                    .orElseThrow(() -> conflict("LIVE_SESSION_NOT_FOUND", "Live meeting session was not found"));

            // Lazy recovery: If SFU room wasn't provisioned when meeting started, try provisioning now
            if (existing.sfuRoomId == null) {
                try {
                    SfuRoomResponse sfuRoom = sfuRoomClient.createRoom();
                    if (sfuRoom != null) {
                        existing.sfuRoomId = sfuRoom.roomId() != null ? sfuRoom.roomId().toString() : null;
                        existing.sfuEndpoint = sfuRoom.ownerEndpoint();
                        existing = meetingSessionRepository.save(existing);
                        log.info("SFU room {} provisioned on recovery for live session {}", sfuRoom.roomId(), existing.id);
                    }
                } catch (Exception ex) {
                    log.warn("SFU room lazy recovery failed for session {}: {}", existing.id, ex.getMessage());
                }
            }

            return toStartResponse(meeting, existing);
        }
        if (meeting.status != MeetingStatus.SCHEDULED) {
            throw conflict("MEETING_NOT_STARTABLE", "Meeting is not in a startable state");
        }

        List<MeetingSession> priorSessions =
                meetingSessionRepository.findAllByMeeting_IdOrderBySessionNumberDesc(meeting.id);
        int nextNumber = priorSessions.isEmpty() ? 1 : priorSessions.get(0).sessionNumber + 1;
        Instant now = Instant.now();
        MeetingSession session = new MeetingSession();
        session.meeting = meeting;
        session.sessionNumber = nextNumber;
        session.startedAt = now;
        session.status = MeetingSessionStatus.LIVE;
        session = meetingSessionRepository.saveAndFlush(session);

        // Provision a room on the SFU (best-effort — a failure must not abort the meeting).
        try {
            SfuRoomResponse sfuRoom = sfuRoomClient.createRoom();
            if (sfuRoom != null) {
                session.sfuRoomId = sfuRoom.roomId() != null ? sfuRoom.roomId().toString() : null;
                session.sfuEndpoint = sfuRoom.ownerEndpoint();
                session = meetingSessionRepository.save(session);
                log.info("SFU room {} provisioned for meeting session {}", sfuRoom.roomId(), session.id);
            }
        } catch (Exception ex) {
            log.warn("SFU room provisioning failed for session {} — continuing without SFU: {}",
                    session.id, ex.getMessage());
        }

        meeting.status = MeetingStatus.LIVE;
        meeting.actualStart = now;
        meeting.actualEnd = null;
        meeting = meetingRepository.save(meeting);
        recordEvent(meeting, "MEETING_STARTED");
        return toStartResponse(meeting, session);
    }

    private MeetingStartResponse toStartResponse(Meeting meeting, MeetingSession session) {
        SfuSessionInfo sfuSession = null;
        if (session.sfuRoomId != null) {
            sfuSession = new SfuSessionInfo(
                    UUID.fromString(session.sfuRoomId),
                    session.sfuEndpoint,
                    null);  // peerId is set per-participant at join time
        }
        return new MeetingStartResponse(
                toResponse(meeting),
                session.id,
                session.sfuRoomId,          // accessToken re-used for backward compat
                null,
                MediaProvider.SFU,
                sfuSession);
    }

    private void createHostParticipant(Meeting meeting) {
        MeetingParticipant participant = new MeetingParticipant();
        participant.meeting = meeting;
        participant.user = meeting.host;
        participant.participantRole = ParticipantRole.HOST;
        participant.invitationStatus = InvitationStatus.ACCEPTED;
        participant.admissionStatus = AdmissionStatus.ADMITTED;
        participantRepository.save(participant);
    }

    private String createMeetingCode() {
        for (int attempt = 0; attempt < 5; attempt++) {
            String code = opaqueTokenService.generate().substring(0, 16);
            if (!meetingRepository.existsByMeetingCode(code)) {
                return code;
            }
        }
        throw conflict("MEETING_CODE_GENERATION_FAILED", "Could not generate meeting code");
    }

    private void recordEvent(Meeting meeting, String eventType) {
        String payload = "{\"meetingId\":\"" + meeting.id
                + "\",\"meetingCode\":\"" + meeting.meetingCode
                + "\",\"hostUserId\":\"" + resolveHostId(meeting) + "\"}";
        outboxService.enqueue("Meeting", meeting.id.toString(), eventType, payload);
    }

    private void validateSchedule(Instant start, Instant end) {
        if (start != null && end != null && !end.isAfter(start)) {
            throw badRequest("INVALID_MEETING_SCHEDULE", "Scheduled end must be after scheduled start");
        }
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

    private MeetingResponse toResponse(Meeting meeting) {
        return new MeetingResponse(
                meeting.id,
                meeting.meetingCode,
                meeting.meetingName,
                meeting.description,
                resolveHostId(meeting),
                meeting.scheduledStart,
                meeting.scheduledEnd,
                meeting.actualStart,
                meeting.actualEnd,
                meeting.status,
                meeting.maxParticipants,
                meeting.recordingEnabled,
                meeting.createdAt,
                meeting.updatedAt);
    }

    private PageResponse<MeetingResponse> toPage(Page<Meeting> page) {
        return new PageResponse<>(
                page.getContent().stream().map(this::toResponse).toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages());
    }

    private <T> T valueOrDefault(T value, T defaultValue) {
        return value == null ? defaultValue : value;
    }

    private AuthException notFound(String code, String message) {
        return new AuthException(HttpStatus.NOT_FOUND, code, message);
    }

    private AuthException conflict(String code, String message) {
        return new AuthException(HttpStatus.CONFLICT, code, message);
    }

    private AuthException badRequest(String code, String message) {
        return new AuthException(HttpStatus.BAD_REQUEST, code, message);
    }
}
