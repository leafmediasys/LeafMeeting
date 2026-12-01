package com.app.leafmeeting.services;

import com.app.leafmeeting.adapters.storage.LocalRecordingStorage;
import com.app.leafmeeting.constants.enums.MeetingSessionStatus;
import com.app.leafmeeting.constants.enums.MeetingStatus;
import com.app.leafmeeting.constants.enums.RecordingStatus;
import org.springframework.core.io.Resource;
import com.app.leafmeeting.dtos.RecordingResponse;
import com.app.leafmeeting.models.MeetingRecording;
import com.app.leafmeeting.repositories.rdbms.MeetingConfigurationRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingParticipantRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingRecordingRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingSessionRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.io.InputStream;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RecordingService {

    private static final Logger log = LoggerFactory.getLogger(RecordingService.class);

    private static final List<RecordingStatus> ACTIVE_STATUSES =
            List.of(RecordingStatus.PENDING, RecordingStatus.RECORDING);

    private final MeetingRecordingRepository recordingRepository;
    private final MeetingRepository meetingRepository;
    private final MeetingSessionRepository meetingSessionRepository;
    private final MeetingConfigurationRepository configurationRepository;
    private final MeetingParticipantRepository participantRepository;
    private final LocalRecordingStorage recordingStorage;

    public RecordingService(
            MeetingRecordingRepository recordingRepository,
            MeetingRepository meetingRepository,
            MeetingSessionRepository meetingSessionRepository,
            MeetingConfigurationRepository configurationRepository,
            MeetingParticipantRepository participantRepository,
            LocalRecordingStorage recordingStorage) {
        this.recordingRepository = recordingRepository;
        this.meetingRepository = meetingRepository;
        this.meetingSessionRepository = meetingSessionRepository;
        this.configurationRepository = configurationRepository;
        this.participantRepository = participantRepository;
        this.recordingStorage = recordingStorage;
    }

    @Transactional(readOnly = true)
    public List<RecordingResponse> list(UUID meetingId) {
        ensureMeetingExists(meetingId);
        return recordingRepository.findAllByMeeting_IdOrderByCreatedAtDesc(meetingId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public RecordingResponse get(UUID recordingId) {
        return recordingRepository.findById(recordingId)
                .map(this::toResponse)
                .orElseThrow(() -> notFound("RECORDING_NOT_FOUND", "Recording was not found"));
    }

    @Transactional
    public RecordingResponse start(UUID meetingId) {
        var meeting = meetingRepository.findById(meetingId)
                .orElseThrow(() -> notFound("MEETING_NOT_FOUND", "Meeting was not found"));
        if (!meeting.recordingEnabled) {
            throw conflict("RECORDING_DISABLED", "Recording is not enabled for this meeting");
        }
        if (meeting.status != MeetingStatus.LIVE) {
            throw conflict("MEETING_NOT_LIVE", "Recording can only start for a live meeting");
        }
        if (!recordingRepository.findAllByMeeting_IdAndRecordingStatusIn(meetingId, ACTIVE_STATUSES).isEmpty()) {
            throw conflict("RECORDING_ALREADY_ACTIVE", "This meeting already has an active recording");
        }
        var session = meetingSessionRepository
                .findFirstByMeeting_IdAndStatusOrderBySessionNumberDesc(
                        meetingId, MeetingSessionStatus.LIVE)
                .orElseThrow(() -> conflict("LIVE_SESSION_NOT_FOUND", "Live meeting session was not found"));

        MeetingRecording recording = new MeetingRecording();
        recording.meeting = meeting;
        recording.meetingSession = session;
        recording.recordingStatus = RecordingStatus.RECORDING;
        recording.startedAt = Instant.now();
        recording.fileSize = 0L;
        recording.durationSeconds = 0;
        recording = recordingRepository.save(recording);

        return toResponse(recording);
    }

    @Transactional
    public RecordingResponse stop(
            UUID meetingId, UUID recordingId, InputStream content, long fileSize, String mimeType) {
        final MeetingRecording recording = findMeetingRecording(meetingId, recordingId);
        if (recording.recordingStatus != RecordingStatus.RECORDING) {
            throw conflict("RECORDING_NOT_ACTIVE", "Only an active recording can be stopped");
        }
        if (content == null || fileSize <= 0) {
            return failStoppedRecording(recording, "Browser returned an empty recording");
        }

        recording.recordingStatus = RecordingStatus.PROCESSING;
        recording.completedAt = Instant.now();
        configurationRepository.findByMeeting_Id(meetingId)
                .map(configuration -> configuration.recordingRetentionDays)
                .filter(days -> days != null)
                .ifPresent(days -> recording.expiresAt = recording.completedAt.plus(days, ChronoUnit.DAYS));
        recordingRepository.save(recording);

        String storageKey = meetingId + "/recordings/" + recordingId + ".webm";
        try {
            recordingStorage.put(storageKey, content);
        } catch (LocalRecordingStorage.RecordingStorageException ex) {
            log.warn("Recording storage failed for meeting {}: {}", meetingId, ex.getMessage());
            return failStoppedRecording(recording, "Recording could not be downloaded or stored");
        }

        String actualMimeType = mimeType == null || mimeType.isBlank() ? "video/webm" : mimeType;
        String fileName = "recording-" + recordingId + ".webm";
        int duration = (int) Math.max(1, ChronoUnit.SECONDS.between(recording.startedAt, recording.completedAt));
        RecordingResponse completed = complete(
                recordingId, storageKey, fileName, actualMimeType, fileSize, duration);
        if (completed.recordingStatus() == RecordingStatus.FAILED) {
            recordingStorage.delete(storageKey);
        }
        return completed;
    }

    private RecordingResponse failStoppedRecording(MeetingRecording recording, String reason) {
        log.warn("Recording {} failed after stop: {}", recording.id, reason);
        recording.recordingStatus = RecordingStatus.FAILED;
        recording.completedAt = recording.completedAt == null ? Instant.now() : recording.completedAt;
        return toResponse(recordingRepository.save(recording));
    }

    @Transactional(readOnly = true)
    public Resource download(UUID recordingId, UUID userId) {
        MeetingRecording recording = recordingRepository.findById(recordingId)
                .orElseThrow(() -> notFound("RECORDING_NOT_FOUND", "Recording was not found"));
        if (recording.recordingStatus != RecordingStatus.READY || recording.storageKey == null) {
            throw conflict("RECORDING_NOT_READY", "Recording is not ready for download");
        }

        boolean isHost = recording.meeting.host != null && recording.meeting.host.id.equals(userId);
        boolean isParticipant = isHost || participantRepository.findByMeeting_IdAndUser_Id(recording.meeting.id, userId).isPresent();
        if (!isParticipant) {
            throw new AuthException(HttpStatus.FORBIDDEN, "FORBIDDEN", "User is not authorized to access this recording");
        }

        return recordingStorage.open(recording.storageKey);
    }

    @Transactional
    public int cleanupExpiredRecordings() {
        Instant now = Instant.now();
        List<MeetingRecording> expired = recordingRepository.findAllByRecordingStatusAndExpiresAtBefore(
                RecordingStatus.READY, now);
        int cleaned = 0;
        for (MeetingRecording rec : expired) {
            try {
                if (rec.storageKey != null) {
                    recordingStorage.delete(rec.storageKey);
                }
            } catch (Exception ex) {
                log.warn("Failed to delete expired recording object {}: {}", rec.storageKey, ex.getMessage());
            }
            rec.recordingStatus = RecordingStatus.DELETED;
            recordingRepository.save(rec);
            cleaned++;
        }
        return cleaned;
    }

    @Transactional
    public RecordingResponse complete(
            UUID recordingId,
            String storageKey,
            String fileName,
            String mimeType,
            long fileSize,
            int durationSeconds) {
        MeetingRecording recording = recordingRepository.findById(recordingId)
                .orElseThrow(() -> notFound("RECORDING_NOT_FOUND", "Recording was not found"));
        if (recording.recordingStatus != RecordingStatus.PROCESSING) {
            throw conflict("RECORDING_NOT_PROCESSING", "Recording must be stopped before it can be completed");
        }
        if (storageKey == null || storageKey.isBlank() || fileSize < 0 || durationSeconds < 0) {
            throw badRequest("INVALID_RECORDING_METADATA", "Completed recording metadata is invalid");
        }
        var configuration = configurationRepository.findByMeeting_Id(recording.meeting.id).orElse(null);
        boolean exceedsMeetingStorage = configuration != null
                && configuration.storageLimitBytes != null
                && exceedsStorageLimit(recording.meeting.id, fileSize, configuration.storageLimitBytes);
        if (configuration != null
                && ((configuration.recordingMaxSizeBytes != null
                                && fileSize > configuration.recordingMaxSizeBytes)
                        || (configuration.recordingLimitMinutes != null
                                && durationSeconds > configuration.recordingLimitMinutes * 60L)
                        || exceedsMeetingStorage)) {
            recording.recordingStatus = RecordingStatus.FAILED;
            return toResponse(recordingRepository.save(recording));
        }

        recording.storageKey = storageKey;
        recording.fileName = fileName;
        recording.mimeType = mimeType;
        recording.fileSize = fileSize;
        recording.durationSeconds = durationSeconds;
        recording.recordingStatus = RecordingStatus.READY;
        return toResponse(recordingRepository.save(recording));
    }

    private boolean exceedsStorageLimit(UUID meetingId, long newFileSize, long limit) {
        long storedBytes = recordingRepository.findAllByMeeting_IdAndRecordingStatus(
                        meetingId, RecordingStatus.READY).stream()
                .mapToLong(recording -> recording.fileSize == null ? 0 : recording.fileSize)
                .reduce(0L, (total, size) -> Long.MAX_VALUE - total < size ? Long.MAX_VALUE : total + size);
        return storedBytes > limit || newFileSize > limit - storedBytes;
    }

    @Transactional
    public RecordingResponse fail(UUID recordingId) {
        MeetingRecording recording = recordingRepository.findById(recordingId)
                .orElseThrow(() -> notFound("RECORDING_NOT_FOUND", "Recording was not found"));
        if (recording.recordingStatus != RecordingStatus.RECORDING
                && recording.recordingStatus != RecordingStatus.PROCESSING) {
            throw conflict("RECORDING_NOT_ACTIVE", "Only an active or processing recording can fail");
        }
        recording.recordingStatus = RecordingStatus.FAILED;
        recording.completedAt = Instant.now();
        return toResponse(recordingRepository.save(recording));
    }

    private MeetingRecording findMeetingRecording(UUID meetingId, UUID recordingId) {
        return recordingRepository.findByIdAndMeeting_Id(recordingId, meetingId)
                .orElseThrow(() -> notFound("RECORDING_NOT_FOUND", "Recording was not found"));
    }

    private void ensureMeetingExists(UUID meetingId) {
        if (!meetingRepository.existsById(meetingId)) {
            throw notFound("MEETING_NOT_FOUND", "Meeting was not found");
        }
    }

    private RecordingResponse toResponse(MeetingRecording recording) {
        return new RecordingResponse(
                recording.id,
                recording.meeting.id,
                recording.meetingSession == null ? null : recording.meetingSession.id,
                recording.recordingStatus,
                recording.startedAt,
                recording.completedAt,
                recording.expiresAt,
                recording.fileSize == null ? 0 : recording.fileSize,
                recording.durationSeconds == null ? 0 : recording.durationSeconds);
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
