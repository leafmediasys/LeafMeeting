package com.app.leafmeeting.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.app.leafmeeting.configs.JwtProperties;
import com.app.leafmeeting.constants.enums.AccountStatus;
import com.app.leafmeeting.constants.enums.UserRoleType;
import com.app.leafmeeting.dtos.UpdateUserRequest;
import com.app.leafmeeting.dtos.UserResponse;
import com.app.leafmeeting.models.RefreshToken;
import com.app.leafmeeting.models.User;
import com.app.leafmeeting.models.UserRole;
import com.app.leafmeeting.repositories.rdbms.EmailVerificationRepository;
import com.app.leafmeeting.repositories.rdbms.RefreshTokenRepository;
import com.app.leafmeeting.repositories.rdbms.UserRepository;
import com.app.leafmeeting.repositories.rdbms.UserRoleRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UserServiceTest {

    @Test
    void changingEmailRequiresVerificationAndRevokesRefreshTokens() {
        UserRepository users = mock(UserRepository.class);
        UserRoleRepository roles = mock(UserRoleRepository.class);
        EmailVerificationRepository verifications = mock(EmailVerificationRepository.class);
        RefreshTokenRepository refreshTokens = mock(RefreshTokenRepository.class);
        VerificationEmailService emailService = mock(VerificationEmailService.class);
        OpaqueTokenService opaqueTokens = new OpaqueTokenService();
        JwtProperties jwtProperties = new JwtProperties(
                "01234567890123456789012345678901",
                "meet",
                Duration.ofMinutes(15),
                Duration.ofDays(30),
                Duration.ofHours(24));

        User user = new User();
        user.id = UUID.randomUUID();
        user.name = "Test User";
        user.username = "test-user";
        user.email = "old@example.com";
        user.emailVerified = true;
        user.accountStatus = AccountStatus.ACTIVE;
        user.createdAt = Instant.now();
        UserRole role = new UserRole();
        role.user = user;
        role.role = UserRoleType.USER;
        RefreshToken refreshToken = new RefreshToken();
        refreshToken.user = user;
        refreshToken.expiresAt = Instant.now().plus(Duration.ofDays(10));

        when(users.findById(user.id)).thenReturn(Optional.of(user));
        when(users.existsByEmailAndIdNot("new@example.com", user.id)).thenReturn(false);
        when(roles.findAllByUser_IdIn(anyCollection())).thenReturn(List.of(role));
        when(refreshTokens.findAllByUser_IdAndRevokedAtIsNullAndExpiresAtAfter(
                        eq(user.id), any(Instant.class)))
                .thenReturn(List.of(refreshToken));

        UserService userService = new UserService(
                users,
                roles,
                verifications,
                refreshTokens,
                emailService,
                opaqueTokens,
                jwtProperties);

        UserResponse response = userService.updateCurrentUser(
                user.id, new UpdateUserRequest(null, "NEW@example.com", null, null));

        assertEquals("new@example.com", response.email());
        assertFalse(response.emailVerified());
        assertEquals(UserRoleType.USER, response.roles().iterator().next());
        assertFalse(refreshToken.revokedAt == null);
        verify(emailService).sendVerificationEmail(
                eq("new@example.com"), eq("Test User"), anyString());
        verify(verifications).save(any());
        verify(refreshTokens).saveAll(anyCollection());
    }
}
