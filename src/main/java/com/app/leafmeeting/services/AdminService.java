package com.app.leafmeeting.services;

import com.app.leafmeeting.constants.enums.AccountStatus;
import com.app.leafmeeting.constants.enums.AuditAction;
import com.app.leafmeeting.constants.enums.AuditActorRole;
import com.app.leafmeeting.constants.enums.AuditEntityType;
import com.app.leafmeeting.constants.enums.BlockType;
import com.app.leafmeeting.constants.enums.UserRoleType;
import com.app.leafmeeting.dtos.AuditTrailResponse;
import com.app.leafmeeting.dtos.BlockUserRequest;
import com.app.leafmeeting.dtos.ConfigurationResponse;
import com.app.leafmeeting.dtos.ConfigurationUpdateRequest;
import com.app.leafmeeting.dtos.MeetingResponse;
import com.app.leafmeeting.dtos.PageResponse;
import com.app.leafmeeting.dtos.ParticipantResponse;
import com.app.leafmeeting.dtos.UserResponse;
import com.app.leafmeeting.dtos.UserRoleUpdateRequest;
import com.app.leafmeeting.models.ApplicationConfiguration;
import com.app.leafmeeting.models.Meeting;
import com.app.leafmeeting.models.ParticipantSession;
import com.app.leafmeeting.models.User;
import com.app.leafmeeting.models.UserBlock;
import com.app.leafmeeting.models.UserRole;
import com.app.leafmeeting.repositories.rdbms.ApplicationConfigurationRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingParticipantRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingRepository;
import com.app.leafmeeting.repositories.rdbms.ParticipantSessionRepository;
import com.app.leafmeeting.repositories.rdbms.RefreshTokenRepository;
import com.app.leafmeeting.repositories.rdbms.UserBlockRepository;
import com.app.leafmeeting.repositories.rdbms.UserRepository;
import com.app.leafmeeting.repositories.rdbms.UserRoleRepository;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
public class AdminService {

    private final UserRepository userRepository;
    private final UserRoleRepository userRoleRepository;
    private final UserBlockRepository userBlockRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final MeetingRepository meetingRepository;
    private final MeetingParticipantRepository participantRepository;
    private final ParticipantSessionRepository participantSessionRepository;
    private final ApplicationConfigurationRepository configurationRepository;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    public AdminService(
            UserRepository userRepository,
            UserRoleRepository userRoleRepository,
            UserBlockRepository userBlockRepository,
            RefreshTokenRepository refreshTokenRepository,
            MeetingRepository meetingRepository,
            MeetingParticipantRepository participantRepository,
            ParticipantSessionRepository participantSessionRepository,
            ApplicationConfigurationRepository configurationRepository,
            AuditService auditService,
            ObjectMapper objectMapper) {
        this.userRepository = userRepository;
        this.userRoleRepository = userRoleRepository;
        this.userBlockRepository = userBlockRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.meetingRepository = meetingRepository;
        this.participantRepository = participantRepository;
        this.participantSessionRepository = participantSessionRepository;
        this.configurationRepository = configurationRepository;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public PageResponse<UserResponse> searchUsers(String query, int page, int size) {
        Page<User> users = userRepository.adminSearch(normalize(query), pageRequest(page, size, "name"));
        Map<UUID, Set<UserRoleType>> roles = rolesByUserIds(
                users.getContent().stream().map(user -> user.id).toList());
        return toPage(users, user -> toUserResponse(user, roles.get(user.id)));
    }

    @Transactional(readOnly = true)
    public UserResponse getUser(UUID userId) {
        User user = findUser(userId);
        return toUserResponse(user, rolesByUserIds(List.of(userId)).get(userId));
    }

    @Transactional
    public UserResponse blockUser(UUID userId, UUID adminId, BlockUserRequest request) {
        User user = findUser(userId);
        if (user.accountStatus == AccountStatus.DELETED) {
            throw conflict("USER_DELETED", "Deleted users cannot be blocked");
        }
        if (request.blockType() == null) {
            throw badRequest("INVALID_BLOCK_TYPE", "A block type is required");
        }
        Instant now = Instant.now();
        if (request.blockType() == BlockType.TEMPORARY
                && (request.expiresAt() == null || !request.expiresAt().isAfter(now))) {
            throw badRequest(
                    "INVALID_BLOCK_EXPIRY", "Temporary user blocks require an expiry time in the future");
        }
        if (request.blockType() == BlockType.PERMANENT && request.expiresAt() != null) {
            throw badRequest("INVALID_BLOCK_EXPIRY", "Permanent user blocks must not have an expiry time");
        }
        if (userBlockRepository.hasActiveBlock(userId, now)) {
            throw conflict("USER_ALREADY_BLOCKED", "User already has an active block");
        }
        User admin = findUser(adminId);
        UserBlock block = new UserBlock();
        block.user = user;
        block.blockedBy = admin;
        block.reason = request.reason() == null || request.reason().isBlank()
                ? null
                : request.reason().trim();
        block.blockType = request.blockType();
        block.expiresAt = request.expiresAt();
        block.active = true;
        userBlockRepository.save(block);
        user.accountStatus = AccountStatus.BLOCKED;
        userRepository.save(user);
        revokeRefreshTokens(userId, now);
        auditService.record(
                AuditEntityType.USER,
                userId.toString(),
                AuditAction.USER_BLOCKED,
                adminId,
                AuditActorRole.ADMIN,
                null,
                null,
                null,
                null,
                Map.of("accountStatus", AccountStatus.ACTIVE.name()),
                Map.of("accountStatus", AccountStatus.BLOCKED.name()),
                Map.of("blockType", request.blockType().name(), "reason", block.reason == null ? "" : block.reason),
                null);
        return getUserResponseWithCurrentRoles(user);
    }

    @Transactional
    public UserResponse unblockUser(UUID userId, UUID adminId) {
        User user = findUser(userId);
        if (user.accountStatus != AccountStatus.BLOCKED) {
            throw conflict("USER_NOT_BLOCKED", "User does not have a blocked account");
        }
        Instant now = Instant.now();
        List<UserBlock> blocks = userBlockRepository.findAllByUser_IdAndActiveTrue(userId);
        if (blocks.isEmpty()) {
            throw conflict("USER_BLOCK_NOT_FOUND", "Active user block record was not found");
        }
        blocks.forEach(block -> block.active = false);
        userBlockRepository.saveAll(blocks);
        user.accountStatus = AccountStatus.ACTIVE;
        userRepository.save(user);
        auditService.record(
                AuditEntityType.USER,
                userId.toString(),
                AuditAction.USER_UNBLOCKED,
                adminId,
                AuditActorRole.ADMIN,
                null,
                null,
                null,
                null,
                Map.of("accountStatus", AccountStatus.BLOCKED.name()),
                Map.of("accountStatus", AccountStatus.ACTIVE.name()),
                Map.of("unblockedAt", now.toString()),
                null);
        return getUserResponseWithCurrentRoles(user);
    }

    @Transactional
    public UserResponse updateUserRole(UUID userId, UUID adminId, UserRoleUpdateRequest request) {
        if (!userRoleRepository.existsByUser_IdAndRole(adminId, UserRoleType.SUPER_ADMIN)) {
            throw new AuthException(
                    HttpStatus.FORBIDDEN,
                    "ROLE_CHANGE_FORBIDDEN",
                    "Only a super administrator can change user roles");
        }

        User user = findUser(userId);
        if (user.accountStatus == AccountStatus.DELETED) {
            throw conflict("USER_DELETED", "Deleted users cannot have their roles changed");
        }

        List<UserRole> currentRoleRecords = userRoleRepository.findAllByUser_Id(userId);
        Set<UserRoleType> currentRoles = currentRoleRecords.stream()
                .map(role -> role.role)
                .collect(Collectors.toSet());
        UserRoleType requestedRole = request.role();
        if (currentRoles.equals(Set.of(requestedRole))) {
            return toUserResponse(user, currentRoles);
        }

        if (currentRoles.contains(UserRoleType.SUPER_ADMIN)
                && requestedRole != UserRoleType.SUPER_ADMIN
                && user.accountStatus == AccountStatus.ACTIVE
                && userRoleRepository.countByRoleAndUser_AccountStatus(
                        UserRoleType.SUPER_ADMIN, AccountStatus.ACTIVE) <= 1) {
            throw conflict(
                    "LAST_SUPER_ADMIN",
                    "The last active super administrator cannot be removed");
        }

        userRoleRepository.deleteAllByUser_Id(userId);
        UserRole updatedRole = new UserRole();
        updatedRole.user = user;
        updatedRole.role = requestedRole;
        userRoleRepository.save(updatedRole);

        auditService.record(
                AuditEntityType.USER,
                userId.toString(),
                AuditAction.UPDATED,
                adminId,
                AuditActorRole.SUPER_ADMIN,
                null,
                null,
                null,
                null,
                Map.of("roles", currentRoles.stream().map(Enum::name).sorted().toList()),
                Map.of("roles", List.of(requestedRole.name())),
                Map.of("changeType", "USER_ROLE_CHANGED"),
                null);
        return toUserResponse(user, Set.of(requestedRole));
    }

    @Transactional(readOnly = true)
    public PageResponse<MeetingResponse> searchMeetings(String query, int page, int size) {
        return toPage(
                meetingRepository.adminSearch(normalize(query), pageRequest(page, size, "createdAt")),
                this::toMeetingResponse);
    }

    @Transactional(readOnly = true)
    public MeetingResponse getMeeting(UUID meetingId) {
        return meetingRepository.findById(meetingId)
                .map(this::toMeetingResponse)
                .orElseThrow(() -> notFound("MEETING_NOT_FOUND", "Meeting was not found"));
    }

    @Transactional(readOnly = true)
    public List<ParticipantResponse> getMeetingParticipants(UUID meetingId) {
        if (!meetingRepository.existsById(meetingId)) {
            throw notFound("MEETING_NOT_FOUND", "Meeting was not found");
        }
        return participantRepository.findAllByMeeting_Id(meetingId).stream()
                .map(participant -> {
                    List<ParticipantSession> sessions = participantSessionRepository
                            .findAllByParticipant_IdOrderByJoinedAtDesc(participant.id);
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
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public PageResponse<AuditTrailResponse> searchAudit(
            com.app.leafmeeting.constants.enums.AuditEntityType entityType,
            String entityId,
            com.app.leafmeeting.constants.enums.AuditAction action,
            UUID performedBy,
            int page,
            int size) {
        return auditService.search(entityType, entityId, action, performedBy, page, size);
    }

    @Transactional(readOnly = true)
    public List<ConfigurationResponse> getConfigurations() {
        return configurationRepository.findAllByOrderByConfigKeyAsc().stream()
                .map(this::toConfigurationResponse)
                .toList();
    }

    @Transactional
    public List<ConfigurationResponse> updateConfigurations(
            ConfigurationUpdateRequest request, UUID adminId) {
        User admin = findUser(adminId);
        for (Map.Entry<String, Object> entry : request.configurations().entrySet()) {
            String key = entry.getKey() == null ? "" : entry.getKey().trim();
            if (key.isEmpty() || key.length() > 150) {
                throw badRequest("INVALID_CONFIGURATION_KEY", "Configuration keys must be 1 to 150 characters");
            }
            String serializedValue;
            try {
                serializedValue = objectMapper.writeValueAsString(entry.getValue());
            } catch (JacksonException exception) {
                throw new AuthException(
                        HttpStatus.BAD_REQUEST,
                        "INVALID_CONFIGURATION_VALUE",
                        "Configuration value could not be serialized as JSON",
                        exception);
            }
            ApplicationConfiguration configuration = configurationRepository.findByConfigKey(key)
                    .orElseGet(() -> {
                        ApplicationConfiguration created = new ApplicationConfiguration();
                        created.configKey = key;
                        return created;
                    });
            Object oldValue = deserializeConfiguration(configuration.configValue);
            configuration.configValue = serializedValue;
            configuration.updatedBy = admin;
            configuration = configurationRepository.save(configuration);
            auditService.record(
                    AuditEntityType.CONFIGURATION,
                    key,
                    AuditAction.UPDATED,
                    adminId,
                    AuditActorRole.ADMIN,
                    null,
                    null,
                    null,
                    null,
                    oldValue,
                    entry.getValue(),
                    Map.of("configId", configuration.id.toString()),
                    null);
        }
        return getConfigurations();
    }

    private void revokeRefreshTokens(UUID userId, Instant now) {
        var tokens = refreshTokenRepository
                .findAllByUser_IdAndRevokedAtIsNullAndExpiresAtAfter(userId, now);
        tokens.forEach(token -> token.revokedAt = now);
        refreshTokenRepository.saveAll(tokens);
    }

    private User findUser(UUID userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> notFound("USER_NOT_FOUND", "User was not found"));
    }

    private UserResponse getUserResponseWithCurrentRoles(User user) {
        return toUserResponse(user, rolesByUserIds(List.of(user.id)).get(user.id));
    }

    private Map<UUID, Set<UserRoleType>> rolesByUserIds(Collection<UUID> userIds) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        return userRoleRepository.findAllByUser_IdIn(userIds).stream()
                .collect(Collectors.groupingBy(
                        role -> role.user.id,
                        Collectors.mapping(role -> role.role, Collectors.toUnmodifiableSet())));
    }

    private UserResponse toUserResponse(User user, Set<UserRoleType> roles) {
        return new UserResponse(
                user.id,
                user.username,
                user.name,
                user.email,
                user.phone,
                user.countryCode,
                user.emailVerified,
                user.accountStatus,
                roles == null ? Set.of() : roles,
                user.createdAt);
    }

    private MeetingResponse toMeetingResponse(Meeting meeting) {
        return new MeetingResponse(
                meeting.id,
                meeting.meetingCode,
                meeting.meetingName,
                meeting.description,
                meeting.host.id,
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

    private ConfigurationResponse toConfigurationResponse(ApplicationConfiguration configuration) {
        return new ConfigurationResponse(
                configuration.configKey,
                deserializeConfiguration(configuration.configValue),
                configuration.description,
                configuration.updatedBy == null ? null : configuration.updatedBy.id,
                configuration.updatedAt);
    }

    private Object deserializeConfiguration(String value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.readValue(value, Object.class);
        } catch (JacksonException exception) {
            throw new IllegalStateException(
                    "Stored application configuration is not valid JSON", exception);
        }
    }

    private <T, R> PageResponse<R> toPage(Page<T> page, java.util.function.Function<T, R> mapper) {
        return new PageResponse<>(
                page.getContent().stream().map(mapper).toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages());
    }

    private PageRequest pageRequest(int page, int size, String sortField) {
        return PageRequest.of(
                page,
                size,
                Sort.by(Sort.Order.desc(sortField), Sort.Order.desc("id")));
    }

    private String normalize(String query) {
        return query == null || query.isBlank() ? null : query.trim();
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
