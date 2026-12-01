package com.app.leafmeeting.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.app.leafmeeting.configs.AuthProperties;
import com.app.leafmeeting.constants.enums.AccountStatus;
import com.app.leafmeeting.constants.enums.TokenType;
import com.app.leafmeeting.constants.enums.UserRoleType;
import com.app.leafmeeting.dtos.AuthTokenResponse;
import com.app.leafmeeting.dtos.LoginRequest;
import com.app.leafmeeting.dtos.RegisterRequest;
import com.app.leafmeeting.dtos.RefreshTokenRequest;
import com.app.leafmeeting.models.RefreshToken;
import com.app.leafmeeting.models.User;
import com.app.leafmeeting.models.UserRole;
import com.app.leafmeeting.repositories.rdbms.EmailVerificationRepository;
import com.app.leafmeeting.repositories.rdbms.RefreshTokenRepository;
import com.app.leafmeeting.repositories.rdbms.UserBlockRepository;
import com.app.leafmeeting.repositories.rdbms.UserRepository;
import com.app.leafmeeting.repositories.rdbms.UserRoleRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;

class AuthServiceTest {

    @Test
    void registrationAutoVerifiesWhenEmailVerificationIsDisabled() {
        UserRepository users = mock(UserRepository.class);
        UserRoleRepository roles = mock(UserRoleRepository.class);
        EmailVerificationRepository verifications = mock(EmailVerificationRepository.class);
        RefreshTokenRepository refreshTokens = mock(RefreshTokenRepository.class);
        UserBlockRepository blocks = mock(UserBlockRepository.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        JwtService jwtService = mock(JwtService.class);
        VerificationEmailService emailService = mock(VerificationEmailService.class);
        when(users.existsByEmail("test@example.com")).thenReturn(false);
        when(users.existsByUsername(any())).thenReturn(false);
        when(users.saveAndFlush(any(User.class))).thenAnswer(invocation -> {
            User savedUser = invocation.getArgument(0);
            savedUser.id = UUID.randomUUID();
            return savedUser;
        });

        AuthService authService = new AuthService(
                users,
                roles,
                verifications,
                refreshTokens,
                blocks,
                passwordEncoder,
                jwtService,
                emailService,
                new OpaqueTokenService(),
                mock(AuditService.class),
                new AuthProperties("http://localhost:3000/verify", "no-reply@meet.local", false));

        var response = authService.register(new RegisterRequest(
                "Test User", "test@example.com", "long-enough-password", null, null));

        assertTrue(response.emailVerified());
        verify(emailService, never()).sendVerificationEmail(any(), any(), any());
        verify(verifications, never()).save(any());
    }

    @Test
    void registrationRequiresEmailVerificationWhenEnabled() {
        UserRepository users = mock(UserRepository.class);
        UserRoleRepository roles = mock(UserRoleRepository.class);
        EmailVerificationRepository verifications = mock(EmailVerificationRepository.class);
        RefreshTokenRepository refreshTokens = mock(RefreshTokenRepository.class);
        UserBlockRepository blocks = mock(UserBlockRepository.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        JwtService jwtService = mock(JwtService.class);
        VerificationEmailService emailService = mock(VerificationEmailService.class);
        when(users.existsByEmail("test@example.com")).thenReturn(false);
        when(users.existsByUsername(any())).thenReturn(false);
        when(users.saveAndFlush(any(User.class))).thenAnswer(invocation -> {
            User savedUser = invocation.getArgument(0);
            savedUser.id = UUID.randomUUID();
            return savedUser;
        });
        when(jwtService.emailVerificationTtl()).thenReturn(java.time.Duration.ofHours(24));

        AuthService authService = new AuthService(
                users,
                roles,
                verifications,
                refreshTokens,
                blocks,
                passwordEncoder,
                jwtService,
                emailService,
                new OpaqueTokenService(),
                mock(AuditService.class),
                new AuthProperties("http://localhost:3000/verify", "no-reply@meet.local", true));

        var response = authService.register(new RegisterRequest(
                "Test User", "test@example.com", "long-enough-password", null, null));

        assertFalse(response.emailVerified());
        verify(emailService).sendVerificationEmail(eq("test@example.com"), eq("Test User"), any());
        verify(verifications).save(any());

        ArgumentCaptor<User> registeredUser = ArgumentCaptor.forClass(User.class);
        verify(users).saveAndFlush(registeredUser.capture());
        when(users.findByEmail("test@example.com")).thenReturn(Optional.of(registeredUser.getValue()));
        when(passwordEncoder.matches("long-enough-password", registeredUser.getValue().passwordHash))
                .thenReturn(true);

        AuthException exception = assertThrows(
                AuthException.class,
                () -> authService.login(new LoginRequest("test@example.com", "long-enough-password")));
        assertEquals("EMAIL_NOT_VERIFIED", exception.getCode());
    }

    @Test
    void loginIssuesAccessAndRefreshTokensForVerifiedActiveUser() {
        UserRepository users = mock(UserRepository.class);
        UserRoleRepository roles = mock(UserRoleRepository.class);
        EmailVerificationRepository verifications = mock(EmailVerificationRepository.class);
        RefreshTokenRepository refreshTokens = mock(RefreshTokenRepository.class);
        UserBlockRepository blocks = mock(UserBlockRepository.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        JwtService jwtService = mock(JwtService.class);
        VerificationEmailService emailService = mock(VerificationEmailService.class);
        OpaqueTokenService opaqueTokens = new OpaqueTokenService();

        User user = new User();
        user.id = UUID.randomUUID();
        user.name = "Test User";
        user.username = "test-user";
        user.email = "test@example.com";
        user.passwordHash = "encoded-password";
        user.emailVerified = true;
        user.accountStatus = AccountStatus.ACTIVE;
        user.createdAt = Instant.now();
        UserRole role = new UserRole();
        role.user = user;
        role.role = UserRoleType.USER;

        when(users.findByEmail("test@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("correct-password", "encoded-password")).thenReturn(true);
        when(blocks.hasActiveBlock(eq(user.id), any(Instant.class))).thenReturn(false);
        when(roles.findAllByUser_Id(user.id)).thenReturn(List.of(role));
        when(jwtService.createAccessToken(user, Set.of(UserRoleType.USER)))
                .thenReturn(new IssuedAccessToken("access-token", Instant.now().plusSeconds(900)));
        when(jwtService.refreshTokenTtl()).thenReturn(java.time.Duration.ofDays(30));

        AuthProperties authProperties = new AuthProperties("http://localhost:3000/verify", "no-reply@meet.local", false);
        AuthService authService = new AuthService(
                users,
                roles,
                verifications,
                refreshTokens,
                blocks,
                passwordEncoder,
                jwtService,
                emailService,
                opaqueTokens,
                mock(AuditService.class),
                authProperties);

        AuthTokenResponse response =
                authService.login(new LoginRequest("TEST@example.com", "correct-password"));

        assertEquals("access-token", response.accessToken());
        assertEquals(TokenType.BEARER, response.tokenType());
        assertEquals(Set.of(UserRoleType.USER), response.user().roles());
        verify(passwordEncoder).matches("correct-password", "encoded-password");
        verify(refreshTokens).save(any());
    }

    @Test
    void refreshLoadsPersistedUserBeforeIssuingAccessToken() {
        UserRepository users = mock(UserRepository.class);
        UserRoleRepository roles = mock(UserRoleRepository.class);
        EmailVerificationRepository verifications = mock(EmailVerificationRepository.class);
        RefreshTokenRepository refreshTokens = mock(RefreshTokenRepository.class);
        UserBlockRepository blocks = mock(UserBlockRepository.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        JwtService jwtService = mock(JwtService.class);
        VerificationEmailService emailService = mock(VerificationEmailService.class);
        AuditService auditService = mock(AuditService.class);
        OpaqueTokenService opaqueTokens = new OpaqueTokenService();

        User user = new User();
        user.id = UUID.randomUUID();
        user.name = "Test User";
        user.username = "test-user";
        user.email = "test@example.com";
        user.emailVerified = true;
        user.accountStatus = AccountStatus.ACTIVE;
        user.createdAt = Instant.now();

        RefreshToken refreshToken = new RefreshToken();
        refreshToken.user = user;
        refreshToken.tokenHash = opaqueTokens.hash("valid-refresh-token");
        refreshToken.expiresAt = Instant.now().plusSeconds(3600);

        when(refreshTokens.findActiveToken(eq(refreshToken.tokenHash), any(Instant.class)))
                .thenReturn(Optional.of(refreshToken));
        when(blocks.hasActiveBlock(eq(user.id), any(Instant.class))).thenReturn(false);
        when(roles.findAllByUser_Id(user.id)).thenReturn(List.of());
        when(jwtService.createAccessToken(eq(user), eq(Set.of())))
                .thenReturn(new IssuedAccessToken("new-access-token", Instant.now().plusSeconds(900)));
        when(jwtService.refreshTokenTtl()).thenReturn(java.time.Duration.ofDays(30));

        AuthService authService = new AuthService(
                users,
                roles,
                verifications,
                refreshTokens,
                blocks,
                passwordEncoder,
                jwtService,
                emailService,
                opaqueTokens,
                auditService,
                new AuthProperties("http://localhost:3000/verify", "no-reply@meet.local", false));

        AuthTokenResponse response = authService.refresh(
                new RefreshTokenRequest("valid-refresh-token"));

        assertEquals("new-access-token", response.accessToken());
        verify(refreshTokens).save(refreshToken);
    }
}
