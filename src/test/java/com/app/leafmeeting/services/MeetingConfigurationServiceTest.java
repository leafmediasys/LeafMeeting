package com.app.leafmeeting.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.app.leafmeeting.dtos.MeetingConfigurationRequest;
import com.app.leafmeeting.models.Meeting;
import com.app.leafmeeting.models.MeetingConfiguration;
import com.app.leafmeeting.repositories.rdbms.MeetingConfigurationRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MeetingConfigurationServiceTest {

    @Test
    void updateCreatesConfigurationAndPersistsProvidedValues() {
        MeetingConfigurationRepository configurationRepository =
                mock(MeetingConfigurationRepository.class);
        MeetingRepository meetingRepository = mock(MeetingRepository.class);
        UUID meetingId = UUID.randomUUID();
        Meeting meeting = new Meeting();
        meeting.id = meetingId;
        when(meetingRepository.findById(meetingId)).thenReturn(Optional.of(meeting));
        when(configurationRepository.findByMeeting_Id(meetingId)).thenReturn(Optional.empty());
        when(configurationRepository.save(any(MeetingConfiguration.class)))
                .thenAnswer(invocation -> {
                    MeetingConfiguration saved = invocation.getArgument(0);
                    saved.id = UUID.randomUUID();
                    saved.updatedAt = Instant.now();
                    return saved;
                });
        MeetingConfigurationService service = new MeetingConfigurationService(
                configurationRepository, meetingRepository);

        var response = service.update(
                meetingId,
                new MeetingConfigurationRequest(90, 1_000_000L, 60, 500_000L, 30, false, true, false));

        assertEquals(meetingId, response.meetingId());
        assertEquals(90, response.maxDurationMinutes());
        assertEquals(60, response.recordingLimitMinutes());
        assertEquals(false, response.allowScreenSharing());
        assertEquals(false, response.allowParticipantAutoJoin());
        verify(configurationRepository).save(any(MeetingConfiguration.class));
    }

    @Test
    void updateMergesValuesIntoExistingConfiguration() {
        MeetingConfigurationRepository configurationRepository =
                mock(MeetingConfigurationRepository.class);
        MeetingRepository meetingRepository = mock(MeetingRepository.class);
        UUID meetingId = UUID.randomUUID();
        Meeting meeting = new Meeting();
        meeting.id = meetingId;
        MeetingConfiguration configuration = new MeetingConfiguration();
        configuration.id = UUID.randomUUID();
        configuration.meeting = meeting;
        configuration.maxDurationMinutes = 90;
        when(meetingRepository.findById(meetingId)).thenReturn(Optional.of(meeting));
        when(configurationRepository.findByMeeting_Id(meetingId))
                .thenReturn(Optional.of(configuration));
        when(configurationRepository.save(configuration)).thenReturn(configuration);
        MeetingConfigurationService service = new MeetingConfigurationService(
                configurationRepository, meetingRepository);

        var response = service.update(
                meetingId,
                new MeetingConfigurationRequest(null, null, null, null, null, true, null, null));

        assertEquals(90, response.maxDurationMinutes());
        assertEquals(true, response.allowScreenSharing());
        verify(meetingRepository).findById(meetingId);
    }
}
