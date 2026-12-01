package com.app.leafmeeting.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.app.leafmeeting.constants.enums.AccountStatus;
import com.app.leafmeeting.constants.enums.AuditAction;
import com.app.leafmeeting.constants.enums.AuditActorRole;
import com.app.leafmeeting.constants.enums.AuditEntityType;
import com.app.leafmeeting.constants.enums.UserRoleType;
import com.app.leafmeeting.models.User;
import com.app.leafmeeting.models.UserRole;
import com.app.leafmeeting.repositories.rdbms.UserRepository;
import com.app.leafmeeting.repositories.rdbms.UserRoleRepository;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

class SuperAdminBootstrapServiceTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final UserRoleRepository userRoleRepository = mock(UserRoleRepository.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final AuditService auditService = mock(AuditService.class);
    private final SuperAdminBootstrapService service =
            new SuperAdminBootstrapService(userRepository, userRoleRepository, passwordEncoder, auditService);

    @Test
    void createsVerifiedSuperAdminAndAuditsCreation() {
        UUID userId = UUID.randomUUID();
        when(userRoleRepository.countByRole(UserRoleType.SUPER_ADMIN)).thenReturn(0L);
        when(userRepository.existsByEmail("admin@example.com")).thenReturn(false);
        when(userRepository.existsByUsername(any())).thenReturn(false);
        when(passwordEncoder.encode("generated-password")).thenReturn("password-hash");
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            saved.id = userId;
            return saved;
        });

        var result = service.bootstrap("Initial Admin", " Admin@Example.com ", "generated-password");

        assertEquals(userId, result.id());
        assertEquals("admin@example.com", result.email());
        assertEquals("Initial Admin", captureSavedUserName());
        verify(userRoleRepository).save(any(UserRole.class));
        verify(auditService).record(
                eq(AuditEntityType.USER),
                eq(userId.toString()),
                eq(AuditAction.CREATED),
                eq(null),
                eq(AuditActorRole.SYSTEM),
                eq(null),
                eq(null),
                eq(null),
                eq(null),
                eq(null),
                eq(Map.of(
                        "roles", List.of("SUPER_ADMIN"),
                        "emailVerified", true)),
                eq(Map.of("changeType", "INITIAL_SUPER_ADMIN_BOOTSTRAP")),
                eq(null));
    }

    @Test
    void preflightRefusesBeforeInteractiveDetailsWhenSuperAdminExists() {
        when(userRoleRepository.countByRole(UserRoleType.SUPER_ADMIN)).thenReturn(1L);

        assertEquals(false, service.isBootstrapAvailable());
    }

    @Test
    void preflightAllowsSetupWhenNoSuperAdminExists() {
        when(userRoleRepository.countByRole(UserRoleType.SUPER_ADMIN)).thenReturn(0L);

        assertEquals(true, service.isBootstrapAvailable());

        verify(userRoleRepository).countByRole(UserRoleType.SUPER_ADMIN);
    }

    @Test
    void refusesWhenAnActiveSuperAdminAlreadyExists() {
        when(userRoleRepository.countByRole(UserRoleType.SUPER_ADMIN)).thenReturn(1L);

        assertThrows(
                IllegalStateException.class,
                () -> service.bootstrap("Initial Admin", "admin@example.com", "generated-password"));
        verify(userRepository, never()).saveAndFlush(any(User.class));
    }

    @Test
    void refusesDuplicateEmail() {
        when(userRoleRepository.countByRole(UserRoleType.SUPER_ADMIN)).thenReturn(0L);
        when(userRepository.existsByEmail("admin@example.com")).thenReturn(true);

        assertThrows(
                IllegalStateException.class,
                () -> service.bootstrap("Initial Admin", "admin@example.com", "generated-password"));
        verify(userRepository, never()).saveAndFlush(any(User.class));
    }

    private String captureSavedUserName() {
        var userCaptor = org.mockito.ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(userCaptor.capture());
        User user = userCaptor.getValue();
        assertEquals("admin@example.com", user.email);
        assertEquals("password-hash", user.passwordHash);
        assertEquals(AccountStatus.ACTIVE, user.accountStatus);
        assertEquals(true, user.emailVerified);
        verify(passwordEncoder).encode("generated-password");
        return user.name;
    }
}
