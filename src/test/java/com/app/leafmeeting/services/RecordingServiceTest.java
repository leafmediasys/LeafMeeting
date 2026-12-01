package com.app.leafmeeting.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.app.leafmeeting.adapters.storage.LocalRecordingStorage;
import com.app.leafmeeting.constants.enums.MeetingSessionStatus;
import com.app.leafmeeting.constants.enums.MeetingStatus;
import com.app.leafmeeting.constants.enums.RecordingStatus;
import com.app.leafmeeting.models.Meeting;
import com.app.leafmeeting.models.MeetingConfiguration;
import com.app.leafmeeting.models.MeetingParticipant;
import com.app.leafmeeting.models.MeetingRecording;
import com.app.leafmeeting.models.MeetingSession;
import com.app.leafmeeting.repositories.rdbms.MeetingConfigurationRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingParticipantRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingRecordingRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingSessionRepository;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

class RecordingServiceTest {

    private RecordingService createService(
            MeetingRecordingRepository recordings,
            MeetingRepository meetings,
            MeetingSessionRepository sessions,
            MeetingConfigurationRepository configurations,
            MeetingParticipantRepository participants,
            LocalRecordingStorage storage) {
        return new RecordingService(recordings, meetings, sessions, configurations,
                participants, storage);
    }

    @Test
    void stopStoresUploadedBrowserRecordingLocally() {
        UUID meetingId = UUID.randomUUID();
        UUID recordingId = UUID.randomUUID();
        MeetingRecording recording = new MeetingRecording();
        recording.id = recordingId;
        recording.meeting = liveMeeting(meetingId);
        recording.meetingSession = new MeetingSession();
        recording.recordingStatus = RecordingStatus.RECORDING;
        recording.startedAt = Instant.now().minusSeconds(10);

        MeetingConfiguration configuration = new MeetingConfiguration();
        configuration.recordingRetentionDays = 30;

        MeetingRecordingRepository recordings = mock(MeetingRecordingRepository.class);
        MeetingRepository meetings = mock(MeetingRepository.class);
        MeetingSessionRepository sessions = mock(MeetingSessionRepository.class);
        MeetingConfigurationRepository configurations = mock(MeetingConfigurationRepository.class);
        MeetingParticipantRepository participants = mock(MeetingParticipantRepository.class);
        LocalRecordingStorage storage = mock(LocalRecordingStorage.class);

        when(recordings.findByIdAndMeeting_Id(recordingId, meetingId)).thenReturn(Optional.of(recording));
        when(recordings.findById(recordingId)).thenReturn(Optional.of(recording));
        when(configurations.findByMeeting_Id(meetingId)).thenReturn(Optional.of(configuration));
        when(recordings.save(any(MeetingRecording.class))).thenAnswer(invocation -> invocation.getArgument(0));
        byte[] bytes = {1, 2, 3, 4};
        RecordingService service = createService(recordings, meetings, mock(MeetingSessionRepository.class),
                configurations, participants, storage);
        var response = service.stop(meetingId, recordingId, new ByteArrayInputStream(bytes), bytes.length, "video/webm");

        assertEquals(RecordingStatus.READY, response.recordingStatus());
        verify(storage).put(eq(meetingId + "/recordings/" + recordingId + ".webm"), any(InputStream.class));
    }

    @Test
    void stopReturnsNotFoundWhenRecordingDoesNotBelongToMeeting() {
        UUID meetingId = UUID.randomUUID();
        UUID recordingId = UUID.randomUUID();
        MeetingRecordingRepository recordings = mock(MeetingRecordingRepository.class);
        when(recordings.findByIdAndMeeting_Id(recordingId, meetingId)).thenReturn(Optional.empty());

        RecordingService service = createService(recordings, mock(MeetingRepository.class),
                mock(MeetingSessionRepository.class), mock(MeetingConfigurationRepository.class),
                mock(MeetingParticipantRepository.class), mock(LocalRecordingStorage.class));

        assertThrows(AuthException.class, () ->
                service.stop(meetingId, recordingId, new ByteArrayInputStream(new byte[]{1}), 1, "video/webm"));
    }

    @Test
    void startRejectsRecordingWhenMeetingOptionIsDisabled() {
        UUID meetingId = UUID.randomUUID();
        Meeting meeting = liveMeeting(meetingId);
        meeting.recordingEnabled = false;

        MeetingRecordingRepository recordings = mock(MeetingRecordingRepository.class);
        MeetingRepository meetings = mock(MeetingRepository.class);
        when(meetings.findById(meetingId)).thenReturn(Optional.of(meeting));

        RecordingService service = createService(recordings, meetings, mock(MeetingSessionRepository.class),
                mock(MeetingConfigurationRepository.class), mock(MeetingParticipantRepository.class),
                mock(LocalRecordingStorage.class));

        assertThrows(AuthException.class, () -> service.start(meetingId));
    }

    @Test
    void stopMarksRecordingFailedWhenBrowserDoesNotProvideRecordingFile() {
        UUID meetingId = UUID.randomUUID();
        UUID recordingId = UUID.randomUUID();
        MeetingRecording recording = new MeetingRecording();
        recording.id = recordingId;
        recording.meeting = liveMeeting(meetingId);
        recording.recordingStatus = RecordingStatus.RECORDING;
        recording.startedAt = Instant.now().minusSeconds(10);

        MeetingRecordingRepository recordings = mock(MeetingRecordingRepository.class);
        when(recordings.findByIdAndMeeting_Id(recordingId, meetingId)).thenReturn(Optional.of(recording));
        when(recordings.save(any(MeetingRecording.class))).thenAnswer(invocation -> invocation.getArgument(0));

        RecordingService service = createService(recordings, mock(MeetingRepository.class),
                mock(MeetingSessionRepository.class), mock(MeetingConfigurationRepository.class),
                mock(MeetingParticipantRepository.class), mock(LocalRecordingStorage.class));

        var response = service.stop(meetingId, recordingId, new ByteArrayInputStream(new byte[0]), 0, "video/webm");

        assertEquals(RecordingStatus.FAILED, response.recordingStatus());
        assertEquals(RecordingStatus.FAILED, recording.recordingStatus);
    }

    @Test
    void stopRejectsRecordingThatExceedsMeetingStorageLimit() {
        UUID meetingId = UUID.randomUUID();
        UUID recordingId = UUID.randomUUID();
        MeetingRecording recording = new MeetingRecording();
        recording.id = recordingId;
        recording.meeting = liveMeeting(meetingId);
        recording.recordingStatus = RecordingStatus.RECORDING;
        recording.startedAt = Instant.now().minusSeconds(10);

        MeetingRecording previousRecording = new MeetingRecording();
        previousRecording.fileSize = 8L;
        MeetingConfiguration configuration = new MeetingConfiguration();
        configuration.storageLimitBytes = 10L;
        configuration.recordingMaxSizeBytes = 100L;
        configuration.recordingLimitMinutes = 1;

        MeetingRecordingRepository recordings = mock(MeetingRecordingRepository.class);
        MeetingConfigurationRepository configurations = mock(MeetingConfigurationRepository.class);
        LocalRecordingStorage storage = mock(LocalRecordingStorage.class);
        when(recordings.findByIdAndMeeting_Id(recordingId, meetingId)).thenReturn(Optional.of(recording));
        when(recordings.findById(recordingId)).thenReturn(Optional.of(recording));
        when(recordings.findAllByMeeting_IdAndRecordingStatus(meetingId, RecordingStatus.READY))
                .thenReturn(List.of(previousRecording));
        when(recordings.save(any(MeetingRecording.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(configurations.findByMeeting_Id(meetingId)).thenReturn(Optional.of(configuration));

        RecordingService service = createService(recordings, mock(MeetingRepository.class),
                mock(MeetingSessionRepository.class), configurations,
                mock(MeetingParticipantRepository.class), storage);

        var response = service.stop(
                meetingId, recordingId, new ByteArrayInputStream(new byte[]{1, 2, 3}), 3, "video/webm");

        assertEquals(RecordingStatus.FAILED, response.recordingStatus());
        verify(storage).delete(meetingId + "/recordings/" + recordingId + ".webm");
    }

    @Test
    void downloadReturnsFileOnlyForMeetingParticipant() {
        UUID meetingId = UUID.randomUUID();
        UUID recordingId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        Meeting meeting = liveMeeting(meetingId);
        meeting.host = new com.app.leafmeeting.models.User();
        meeting.host.id = UUID.randomUUID();

        MeetingRecording recording = new MeetingRecording();
        recording.id = recordingId;
        recording.meeting = meeting;
        recording.recordingStatus = RecordingStatus.READY;
        recording.storageKey = meetingId + "/recordings/" + recordingId + ".webm";

        MeetingRecordingRepository recordings = mock(MeetingRecordingRepository.class);
        MeetingParticipantRepository participants = mock(MeetingParticipantRepository.class);
        LocalRecordingStorage storage = mock(LocalRecordingStorage.class);
        when(recordings.findById(recordingId)).thenReturn(Optional.of(recording));
        when(participants.findByMeeting_IdAndUser_Id(meetingId, userId))
                .thenReturn(Optional.of(new MeetingParticipant()));
        when(storage.open(recording.storageKey)).thenReturn(new ByteArrayResource(new byte[]{1}));

        RecordingService service = createService(recordings, mock(MeetingRepository.class),
                mock(MeetingSessionRepository.class), mock(MeetingConfigurationRepository.class),
                participants, storage);

        assertEquals(new ByteArrayResource(new byte[]{1}).getDescription(),
                service.download(recordingId, userId).getDescription());
    }

    @Test
    void downloadRejectsUnauthorizedUser() {
        UUID meetingId = UUID.randomUUID();
        UUID recordingId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        MeetingRecording recording = new MeetingRecording();
        recording.id = recordingId;
        recording.meeting = liveMeeting(meetingId);
        recording.recordingStatus = RecordingStatus.READY;
        recording.storageKey = meetingId + "/recordings/" + recordingId + ".webm";

        MeetingRecordingRepository recordings = mock(MeetingRecordingRepository.class);
        MeetingParticipantRepository participants = mock(MeetingParticipantRepository.class);
        when(recordings.findById(recordingId)).thenReturn(Optional.of(recording));
        when(participants.findByMeeting_IdAndUser_Id(meetingId, userId)).thenReturn(Optional.empty());

        RecordingService service = createService(recordings, mock(MeetingRepository.class),
                mock(MeetingSessionRepository.class), mock(MeetingConfigurationRepository.class),
                participants, mock(LocalRecordingStorage.class));

        assertThrows(AuthException.class, () -> service.download(recordingId, userId));
    }

    @Test
    void cleanupExpiredRecordingsDeletesLocalFileAndMarksDeleted() {
        MeetingRecording recording = new MeetingRecording();
        recording.id = UUID.randomUUID();
        recording.storageKey = "meeting/recordings/expired.webm";
        recording.recordingStatus = RecordingStatus.READY;

        MeetingRecordingRepository recordings = mock(MeetingRecordingRepository.class);
        LocalRecordingStorage storage = mock(LocalRecordingStorage.class);
        when(recordings.findAllByRecordingStatusAndExpiresAtBefore(eq(RecordingStatus.READY), any()))
                .thenReturn(List.of(recording));
        when(recordings.save(any(MeetingRecording.class))).thenAnswer(invocation -> invocation.getArgument(0));

        RecordingService service = createService(recordings, mock(MeetingRepository.class),
                mock(MeetingSessionRepository.class), mock(MeetingConfigurationRepository.class),
                mock(MeetingParticipantRepository.class), storage);

        assertEquals(1, service.cleanupExpiredRecordings());
        verify(storage).delete(recording.storageKey);
        assertEquals(RecordingStatus.DELETED, recording.recordingStatus);
    }

    private Meeting liveMeeting(UUID meetingId) {
        Meeting meeting = new Meeting();
        meeting.id = meetingId;
        meeting.status = MeetingStatus.LIVE;
        meeting.recordingEnabled = true;
        return meeting;
    }
}
