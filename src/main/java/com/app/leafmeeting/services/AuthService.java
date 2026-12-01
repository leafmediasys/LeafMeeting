package com.app.leafmeeting.services;

import com.app.leafmeeting.configs.AuthProperties;
import com.app.leafmeeting.constants.enums.AccountStatus;
import com.app.leafmeeting.constants.enums.AuditAction;
import com.app.leafmeeting.constants.enums.AuditActorRole;
import com.app.leafmeeting.constants.enums.AuditEntityType;
import com.app.leafmeeting.constants.enums.TokenType;
import com.app.leafmeeting.constants.enums.UserRoleType;
import com.app.leafmeeting.dtos.AuthTokenResponse;
import com.app.leafmeeting.dtos.EmailVerificationRequest;
import com.app.leafmeeting.dtos.LoginRequest;
import com.app.leafmeeting.dtos.LogoutResponse;
import com.app.leafmeeting.dtos.RefreshTokenRequest;
import com.app.leafmeeting.dtos.RegisterRequest;
import com.app.leafmeeting.dtos.UserResponse;
import com.app.leafmeeting.models.EmailVerification;
import com.app.leafmeeting.models.RefreshToken;
import com.app.leafmeeting.models.User;
import com.app.leafmeeting.models.UserRole;
import com.app.leafmeeting.repositories.rdbms.EmailVerificationRepository;
import com.app.leafmeeting.repositories.rdbms.RefreshTokenRepository;
import com.app.leafmeeting.repositories.rdbms.UserBlockRepository;
import com.app.leafmeeting.repositories.rdbms.UserRepository;
import com.app.leafmeeting.repositories.rdbms.UserRoleRepository;
import java.text.Normalizer;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final int USERNAME_SUFFIX_LENGTH = 8;
    private static final int USERNAME_GENERATION_ATTEMPTS = 10;

    private final UserRepository userRepository;
    private final UserRoleRepository userRoleRepository;
    private final EmailVerificationRepository emailVerificationRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final UserBlockRepository userBlockRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final VerificationEmailService verificationEmailService;
    private final OpaqueTokenService opaqueTokenService;
    private final AuditService auditService;
    private final AuthProperties authProperties;

    public AuthService(
            UserRepository userRepository,
            UserRoleRepository userRoleRepository,
            EmailVerificationRepository emailVerificationRepository,
            RefreshTokenRepository refreshTokenRepository,
            UserBlockRepository userBlockRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            VerificationEmailService verificationEmailService,
            OpaqueTokenService opaqueTokenService,
            AuditService auditService,
            AuthProperties authProperties) {
        this.userRepository = userRepository;
        this.userRoleRepository = userRoleRepository;
        this.emailVerificationRepository = emailVerificationRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.userBlockRepository = userBlockRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.verificationEmailService = verificationEmailService;
        this.opaqueTokenService = opaqueTokenService;
        this.auditService = auditService;
        this.authProperties = authProperties;
    }

    @Transactional
    public UserResponse register(RegisterRequest request) {
        String email = request.email().trim().toLowerCase(java.util.Locale.ROOT);
        if (userRepository.existsByEmail(email)) {
            throw new AuthException(HttpStatus.CONFLICT, "EMAIL_EXISTS", "Email is already registered");
        }

        User user = new User();
        user.name = request.name().trim();
        user.username = createUniqueUsername(user.name);
        user.email = email;
        user.passwordHash = passwordEncoder.encode(request.password());
        user.phone = trimToNull(request.phone());
        user.countryCode = trimToNull(request.countryCode());
        user.emailVerified = false;
        user.accountStatus = AccountStatus.ACTIVE;
        user = userRepository.saveAndFlush(user);

        UserRole role = new UserRole();
        role.user = user;
        role.role = UserRoleType.USER;
        userRoleRepository.save(role);

        if (authProperties.requireEmailVerification()) {
            String rawVerificationToken = opaqueTokenService.generate();
            EmailVerification verification = new EmailVerification();
            verification.user = user;
            verification.tokenHash = opaqueTokenService.hash(rawVerificationToken);
            verification.expiresAt = Instant.now().plus(emailVerificationTtl());
            emailVerificationRepository.save(verification);
            verificationEmailService.sendVerificationEmail(
                    user.email, user.name, rawVerificationToken);
        } else {
            // Email verification disabled — auto-verify on registration
            user.emailVerified = true;
            userRepository.save(user);
        }
        auditService.record(
                AuditEntityType.USER,
                user.id.toString(),
                AuditAction.REGISTERED,
                user.id,
                AuditActorRole.USER,
                null,
                null,
                null,
                null,
                null,
                java.util.Map.of("emailVerified", false),
                null,
                null);
        return toUserResponse(user, Set.of(UserRoleType.USER));
    }

    @Transactional
    public AuthTokenResponse login(LoginRequest request) {
        String identifier = request.emailOrUsername().trim().toLowerCase(java.util.Locale.ROOT);
        // Support login by email or username
        User user = identifier.contains("@")
                ? userRepository.findByEmail(identifier).orElseThrow(this::invalidCredentials)
                : userRepository.findByUsername(identifier).orElseThrow(this::invalidCredentials);
        if (!passwordEncoder.matches(request.password(), user.passwordHash)) {
            throw invalidCredentials();
        }
        ensureUserCanAuthenticate(user);
        AuthTokenResponse response = issueTokens(user);
        auditService.record(
                AuditEntityType.USER,
                user.id.toString(),
                AuditAction.LOGIN,
                user.id,
                AuditActorRole.USER,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null);
        return response;
    }

    @Transactional
    public UserResponse verifyEmail(EmailVerificationRequest request) {
        EmailVerification verification = emailVerificationRepository
                .findUsableToken(opaqueTokenService.hash(request.token()), Instant.now())
                .orElseThrow(() -> new AuthException(
                        HttpStatus.BAD_REQUEST,
                        "INVALID_VERIFICATION_TOKEN",
                        "Verification token is invalid, expired, or already used"));

        verification.verifiedAt = Instant.now();
        verification.user.emailVerified = true;
        userRepository.save(verification.user);
        emailVerificationRepository.save(verification);
        auditService.record(
                AuditEntityType.USER,
                verification.user.id.toString(),
                AuditAction.UPDATED,
                verification.user.id,
                AuditActorRole.USER,
                null,
                null,
                null,
                null,
                java.util.Map.of("emailVerified", false),
                java.util.Map.of("emailVerified", true),
                null,
                null);
        return toUserResponse(verification.user, findRoles(verification.user.id));
    }

    @Transactional
    public AuthTokenResponse refresh(RefreshTokenRequest request) {
        Instant now = Instant.now();
        RefreshToken oldToken = refreshTokenRepository
                .findActiveToken(opaqueTokenService.hash(request.refreshToken()), now)
                .orElseThrow(() -> new AuthException(
                        HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "Refresh token is invalid or expired"));
        if (oldToken.user == null || oldToken.user.id == null) {
            throw new AuthException(
                    HttpStatus.UNAUTHORIZED,
                    "INVALID_REFRESH_TOKEN",
                    "Refresh token is not associated with a persisted user");
        }
        ensureUserCanAuthenticate(oldToken.user);

        oldToken.revokedAt = now;
        refreshTokenRepository.save(oldToken);
        AuthTokenResponse response = issueTokens(oldToken.user);
        auditService.record(
                AuditEntityType.USER,
                oldToken.user.id.toString(),
                AuditAction.LOGIN,
                oldToken.user.id,
                AuditActorRole.USER,
                null,
                null,
                null,
                null,
                null,
                null,
                java.util.Map.of("tokenRefreshed", true),
                null);
        return response;
    }

    @Transactional
    public LogoutResponse logout(RefreshTokenRequest request) {
        Instant now = Instant.now();
        refreshTokenRepository.findActiveToken(opaqueTokenService.hash(request.refreshToken()), now)
                .ifPresent(token -> {
                    token.revokedAt = now;
                    refreshTokenRepository.save(token);
                    auditService.record(
                            AuditEntityType.USER,
                            token.user.id.toString(),
                            AuditAction.LOGOUT,
                            token.user.id,
                            AuditActorRole.USER,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null);
                });
        return new LogoutResponse(true, now);
    }

    private AuthTokenResponse issueTokens(User user) {
        Set<UserRoleType> roles = findRoles(user.id);
        IssuedAccessToken accessToken = jwtService.createAccessToken(user, roles);
        IssuedRefreshToken refreshToken = createRefreshToken(user);
        return new AuthTokenResponse(
                accessToken.value(),
                refreshToken.value(),
                TokenType.BEARER,
                accessToken.expiresAt(),
                refreshToken.expiresAt(),
                toUserResponse(user, roles));
    }

    private IssuedRefreshToken createRefreshToken(User user) {
        String rawToken = opaqueTokenService.generate();
        Instant expiresAt = Instant.now().plus(refreshTokenTtl());

        RefreshToken refreshToken = new RefreshToken();
        refreshToken.user = user;
        refreshToken.tokenHash = opaqueTokenService.hash(rawToken);
        refreshToken.expiresAt = expiresAt;
        refreshTokenRepository.save(refreshToken);
        return new IssuedRefreshToken(rawToken, expiresAt);
    }

    private void ensureUserCanAuthenticate(User user) {
        if (authProperties.requireEmailVerification() && !user.emailVerified) {
            throw new AuthException(
                    HttpStatus.FORBIDDEN, "EMAIL_NOT_VERIFIED", "Verify your email before logging in");
        }
        if (user.accountStatus != AccountStatus.ACTIVE
                || userBlockRepository.hasActiveBlock(user.id, Instant.now())) {
            throw new AuthException(
                    HttpStatus.FORBIDDEN, "ACCOUNT_BLOCKED", "This account cannot authenticate");
        }
    }

    private String createUniqueUsername(String name) {
        String normalized = Normalizer.normalize(name, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "");
        String base = normalized.isBlank() ? "user" : normalized;
        for (int attempt = 0; attempt < USERNAME_GENERATION_ATTEMPTS; attempt++) {
            String username = base + randomUsernameSuffix();
            if (!userRepository.existsByUsername(username)) {
                return username;
            }
        }
        throw new AuthException(
                HttpStatus.CONFLICT, "USERNAME_GENERATION_FAILED", "Could not generate a unique username");
    }

    private String randomUsernameSuffix() {
        return opaqueTokenService.generate().substring(0, USERNAME_SUFFIX_LENGTH);
    }

    private Set<UserRoleType> findRoles(UUID userId) {
        return userRoleRepository.findAllByUser_Id(userId).stream()
                .map(role -> role.role)
                .collect(Collectors.toUnmodifiableSet());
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
                roles,
                user.createdAt);
    }

    private AuthException invalidCredentials() {
        return new AuthException(
                HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Email or password is incorrect");
    }

    private java.time.Duration refreshTokenTtl() {
        return jwtService.refreshTokenTtl();
    }

    private java.time.Duration emailVerificationTtl() {
        return jwtService.emailVerificationTtl();
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
