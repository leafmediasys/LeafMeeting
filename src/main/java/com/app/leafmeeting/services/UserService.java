package com.app.leafmeeting.services;

import com.app.leafmeeting.configs.JwtProperties;
import com.app.leafmeeting.constants.enums.AccountStatus;
import com.app.leafmeeting.constants.enums.UserRoleType;
import com.app.leafmeeting.dtos.PageResponse;
import com.app.leafmeeting.dtos.UpdateUserRequest;
import com.app.leafmeeting.dtos.UserResponse;
import com.app.leafmeeting.models.EmailVerification;
import com.app.leafmeeting.models.RefreshToken;
import com.app.leafmeeting.models.User;
import com.app.leafmeeting.models.UserRole;
import com.app.leafmeeting.repositories.rdbms.EmailVerificationRepository;
import com.app.leafmeeting.repositories.rdbms.RefreshTokenRepository;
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
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final UserRoleRepository userRoleRepository;
    private final EmailVerificationRepository emailVerificationRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final VerificationEmailService verificationEmailService;
    private final OpaqueTokenService opaqueTokenService;
    private final JwtProperties jwtProperties;

    public UserService(
            UserRepository userRepository,
            UserRoleRepository userRoleRepository,
            EmailVerificationRepository emailVerificationRepository,
            RefreshTokenRepository refreshTokenRepository,
            VerificationEmailService verificationEmailService,
            OpaqueTokenService opaqueTokenService,
            JwtProperties jwtProperties) {
        this.userRepository = userRepository;
        this.userRoleRepository = userRoleRepository;
        this.emailVerificationRepository = emailVerificationRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.verificationEmailService = verificationEmailService;
        this.opaqueTokenService = opaqueTokenService;
        this.jwtProperties = jwtProperties;
    }

    @Transactional(readOnly = true)
    public UserResponse getCurrentUser(UUID userId) {
        User user = findUser(userId);
        return toUserResponse(user, rolesByUserIds(List.of(userId)).get(userId));
    }

    @Transactional
    public UserResponse updateCurrentUser(UUID userId, UpdateUserRequest request) {
        User user = findUser(userId);
        boolean emailChanged = updateEmailIfChanged(user, request.email());

        if (request.name() != null && !request.name().isBlank()) {
            user.name = request.name().trim();
        }
        if (request.phone() != null) {
            user.phone = trimToNull(request.phone());
        }
        if (request.countryCode() != null) {
            user.countryCode = trimToNull(request.countryCode());
        }

        userRepository.save(user);
        if (emailChanged) {
            revokeActiveRefreshTokens(userId);
            sendVerificationEmail(user);
        }
        return toUserResponse(user, rolesByUserIds(List.of(userId)).get(userId));
    }

    @Transactional(readOnly = true)
    public PageResponse<UserResponse> searchUsers(String query, int page, int size) {
        String normalizedQuery = query == null ? "" : query.trim();
        if (normalizedQuery.isEmpty()) {
            throw new AuthException(
                    HttpStatus.BAD_REQUEST, "INVALID_SEARCH_QUERY", "Search query must not be blank");
        }

        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(Sort.Order.asc("name"), Sort.Order.asc("id")));
        Page<User> users = userRepository.searchByStatusAndQuery(
                AccountStatus.ACTIVE, normalizedQuery, pageable);
        Map<UUID, Set<UserRoleType>> rolesByUserId =
                rolesByUserIds(users.getContent().stream().map(user -> user.id).toList());
        List<UserResponse> content = users.getContent().stream()
                .map(user -> toUserResponse(user, rolesByUserId.get(user.id)))
                .toList();
        return new PageResponse<>(
                content,
                users.getNumber(),
                users.getSize(),
                users.getTotalElements(),
                users.getTotalPages());
    }

    private boolean updateEmailIfChanged(User user, String requestedEmail) {
        if (requestedEmail == null || requestedEmail.isBlank()) {
            return false;
        }
        String normalizedEmail = requestedEmail.trim().toLowerCase(java.util.Locale.ROOT);
        if (normalizedEmail.equals(user.email)) {
            return false;
        }
        if (userRepository.existsByEmailAndIdNot(normalizedEmail, user.id)) {
            throw new AuthException(HttpStatus.CONFLICT, "EMAIL_EXISTS", "Email is already registered");
        }

        user.email = normalizedEmail;
        user.emailVerified = false;
        Instant now = Instant.now();
        List<EmailVerification> pendingTokens =
                emailVerificationRepository.findAllByUser_IdAndVerifiedAtIsNull(user.id);
        pendingTokens.forEach(token -> token.expiresAt = now);
        emailVerificationRepository.saveAll(pendingTokens);
        return true;
    }

    private void sendVerificationEmail(User user) {
        String rawToken = opaqueTokenService.generate();
        EmailVerification verification = new EmailVerification();
        verification.user = user;
        verification.tokenHash = opaqueTokenService.hash(rawToken);
        verification.expiresAt = Instant.now().plus(emailVerificationTtl());
        emailVerificationRepository.save(verification);
        verificationEmailService.sendVerificationEmail(user.email, user.name, rawToken);
    }

    private void revokeActiveRefreshTokens(UUID userId) {
        Instant now = Instant.now();
        List<RefreshToken> tokens =
                refreshTokenRepository.findAllByUser_IdAndRevokedAtIsNullAndExpiresAtAfter(userId, now);
        tokens.forEach(token -> token.revokedAt = now);
        refreshTokenRepository.saveAll(tokens);
    }

    private User findUser(UUID userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new AuthException(
                        HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User was not found"));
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

    private java.time.Duration emailVerificationTtl() {
        return jwtProperties.emailVerificationTtl() == null
                ? java.time.Duration.ofHours(24)
                : jwtProperties.emailVerificationTtl();
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
