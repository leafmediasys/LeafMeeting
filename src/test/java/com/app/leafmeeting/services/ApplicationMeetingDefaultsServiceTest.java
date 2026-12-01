package com.app.leafmeeting.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.app.leafmeeting.models.ApplicationConfiguration;
import com.app.leafmeeting.repositories.rdbms.ApplicationConfigurationRepository;
import java.util.List;
import org.junit.jupiter.api.Test;

class ApplicationMeetingDefaultsServiceTest {

    @Test
    void readsTypedValuesAndUsesDefaultsForUnconfiguredKeys() {
        ApplicationConfigurationRepository repository = mock(ApplicationConfigurationRepository.class);
        when(repository.findAllByOrderByConfigKeyAsc()).thenReturn(List.of(
                configuration("meeting.defaults.recordingEnabled", "false"),
                configuration("meeting.defaults.recordingLimitMinutes", "45")));

        var defaults = new ApplicationMeetingDefaultsService(repository).getDefaults();

        assertEquals(false, defaults.recordingEnabled());
        assertEquals(true, defaults.allowChat());
        assertEquals(true, defaults.allowScreenSharing());
        assertEquals(true, defaults.allowParticipantAutoJoin());
        assertEquals(45, defaults.recordingLimitMinutes());
        assertEquals(null, defaults.recordingMaxSizeBytes());
    }

    private ApplicationConfiguration configuration(String key, String value) {
        ApplicationConfiguration configuration = new ApplicationConfiguration();
        configuration.configKey = key;
        configuration.configValue = value;
        return configuration;
    }
}
