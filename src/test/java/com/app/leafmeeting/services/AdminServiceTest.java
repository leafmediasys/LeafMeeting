package com.app.leafmeeting.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.app.leafmeeting.constants.enums.AccountStatus;
import com.app.leafmeeting.constants.enums.AuditAction;
import com.app.leafmeeting.constants.enums.AuditActorRole;
import com.app.leafmeeting.constants.enums.AuditEntityType;
import com.app.leafmeeting.constants.enums.UserRoleType;
import com.app.leafmeeting.dtos.ConfigurationUpdateRequest;
import com.app.leafmeeting.dtos.UserRoleUpdateRequest;
import com.app.leafmeeting.models.ApplicationConfiguration;
import com.app.leafmeeting.models.User;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class AdminServiceTest {

    @Test
    void updateUserRoleReplacesRoleAndRecordsAudit() {
        UserRepository userRepository = mock(UserRepository.class);
        UserRoleRepository userRoleRepository = mock(UserRoleRepository.class);
        AuditService auditService = mock(AuditService.class);
        UUID adminId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        User target = new User();
        target.id = targetId;
        UserRole currentRole = new UserRole();
        currentRole.user = target;
        currentRole.role = UserRoleType.USER;
        when(userRoleRepository.existsByUser_IdAndRole(adminId, UserRoleType.SUPER_ADMIN))
                .thenReturn(true);
        when(userRepository.findById(targetId)).thenReturn(Optional.of(target));
        when(userRoleRepository.findAllByUser_Id(targetId)).thenReturn(List.of(currentRole));
        AdminService service = new AdminService(
                userRepository,
                userRoleRepository,
                mock(UserBlockRepository.class),
                mock(RefreshTokenRepository.class),
                mock(MeetingRepository.class),
                mock(MeetingParticipantRepository.class),
                mock(ParticipantSessionRepository.class),
                mock(ApplicationConfigurationRepository.class),
                auditService,
                JsonMapper.builder().build());

        var response = service.updateUserRole(
                targetId, adminId, new UserRoleUpdateRequest(UserRoleType.ADMIN));

        assertEquals(java.util.Set.of(UserRoleType.ADMIN), response.roles());
        verify(userRoleRepository).deleteAllByUser_Id(targetId);
        verify(userRoleRepository).save(any(UserRole.class));
        verify(auditService).record(
                eq(AuditEntityType.USER),
                eq(targetId.toString()),
                eq(AuditAction.UPDATED),
                eq(adminId),
                eq(AuditActorRole.SUPER_ADMIN),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                eq(Map.of("changeType", "USER_ROLE_CHANGED")),
                any());
    }

    @Test
    void updateUserRoleRejectsNonSuperAdmin() {
        UserRoleRepository userRoleRepository = mock(UserRoleRepository.class);
        UUID adminId = UUID.randomUUID();
        when(userRoleRepository.existsByUser_IdAndRole(adminId, UserRoleType.SUPER_ADMIN))
                .thenReturn(false);
        AdminService service = new AdminService(
                mock(UserRepository.class),
                userRoleRepository,
                mock(UserBlockRepository.class),
                mock(RefreshTokenRepository.class),
                mock(MeetingRepository.class),
                mock(MeetingParticipantRepository.class),
                mock(ParticipantSessionRepository.class),
                mock(ApplicationConfigurationRepository.class),
                mock(AuditService.class),
                JsonMapper.builder().build());

        assertThrows(AuthException.class, () -> service.updateUserRole(
                UUID.randomUUID(), adminId, new UserRoleUpdateRequest(UserRoleType.ADMIN)));
    }

    @Test
    void updateConfigurationsUpsertsJsonValuesAndRecordsAudit() {
        UserRepository userRepository = mock(UserRepository.class);
        ApplicationConfigurationRepository configurationRepository =
                mock(ApplicationConfigurationRepository.class);
        AuditService auditService = mock(AuditService.class);
        UUID adminId = UUID.randomUUID();
        User admin = new User();
        admin.id = adminId;
        when(userRepository.findById(adminId)).thenReturn(Optional.of(admin));
        when(configurationRepository.findByConfigKey("feature.flags")).thenReturn(Optional.empty());
        when(configurationRepository.save(any(ApplicationConfiguration.class)))
                .thenAnswer(invocation -> {
                    ApplicationConfiguration saved = invocation.getArgument(0);
                    saved.id = UUID.randomUUID();
                    saved.updatedAt = Instant.now();
                    return saved;
                });
        when(configurationRepository.findAllByOrderByConfigKeyAsc()).thenAnswer(invocation -> {
            ApplicationConfiguration configuration = new ApplicationConfiguration();
            configuration.configKey = "feature.flags";
            configuration.configValue = "{\"chat\":true}";
            configuration.updatedBy = admin;
            configuration.updatedAt = Instant.now();
            return List.of(configuration);
        });
        AdminService service = new AdminService(
                userRepository,
                mock(UserRoleRepository.class),
                mock(UserBlockRepository.class),
                mock(RefreshTokenRepository.class),
                mock(MeetingRepository.class),
                mock(MeetingParticipantRepository.class),
                mock(ParticipantSessionRepository.class),
                configurationRepository,
                auditService,
                JsonMapper.builder().build());

        var response = service.updateConfigurations(
                new ConfigurationUpdateRequest(Map.of("feature.flags", Map.of("chat", true))),
                adminId);

        assertEquals(1, response.size());
        assertEquals("feature.flags", response.getFirst().configKey());
        assertEquals(true, ((Map<?, ?>) response.getFirst().configValue()).get("chat"));
        verify(configurationRepository).save(any(ApplicationConfiguration.class));
        verify(auditService).record(
                org.mockito.ArgumentMatchers.eq(com.app.leafmeeting.constants.enums.AuditEntityType.CONFIGURATION),
                org.mockito.ArgumentMatchers.eq("feature.flags"),
                org.mockito.ArgumentMatchers.eq(com.app.leafmeeting.constants.enums.AuditAction.UPDATED),
                org.mockito.ArgumentMatchers.eq(adminId),
                org.mockito.ArgumentMatchers.eq(com.app.leafmeeting.constants.enums.AuditActorRole.ADMIN),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any());
    }
}
