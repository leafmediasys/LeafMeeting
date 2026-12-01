package com.app.leafmeeting.services;

import com.app.leafmeeting.dtos.MeetingConfigurationRequest;
import com.app.leafmeeting.dtos.MeetingConfigurationResponse;
import com.app.leafmeeting.models.MeetingConfiguration;
import com.app.leafmeeting.repositories.rdbms.MeetingConfigurationRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingRepository;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MeetingConfigurationService {

    private final MeetingConfigurationRepository configurationRepository;
    private final MeetingRepository meetingRepository;

    public MeetingConfigurationService(
            MeetingConfigurationRepository configurationRepository,
            MeetingRepository meetingRepository) {
        this.configurationRepository = configurationRepository;
        this.meetingRepository = meetingRepository;
    }

    @Transactional(readOnly = true)
    public MeetingConfigurationResponse get(UUID meetingId) {
        if (!meetingRepository.existsById(meetingId)) {
            throw notFound("MEETING_NOT_FOUND", "Meeting was not found");
        }
        return configurationRepository.findByMeeting_Id(meetingId)
                .map(this::toResponse)
                .orElseThrow(() -> notFound(
                        "MEETING_CONFIGURATION_NOT_FOUND", "Meeting configuration was not found"));
    }

    @Transactional
    public MeetingConfigurationResponse update(
            UUID meetingId, MeetingConfigurationRequest request) {
        if (allValuesNull(request)) {
            throw new AuthException(
                    HttpStatus.BAD_REQUEST,
                    "EMPTY_MEETING_CONFIGURATION",
                    "At least one meeting configuration value must be provided");
        }

        var meeting = meetingRepository.findById(meetingId)
                .orElseThrow(() -> notFound("MEETING_NOT_FOUND", "Meeting was not found"));
        MeetingConfiguration configuration = configurationRepository.findByMeeting_Id(meetingId)
                .orElseGet(() -> {
                    MeetingConfiguration created = new MeetingConfiguration();
                    created.meeting = meeting;
                    return created;
                });
        if (request.maxDurationMinutes() != null) {
            configuration.maxDurationMinutes = request.maxDurationMinutes();
        }
        if (request.storageLimitBytes() != null) {
            configuration.storageLimitBytes = request.storageLimitBytes();
        }
        if (request.recordingLimitMinutes() != null) {
            configuration.recordingLimitMinutes = request.recordingLimitMinutes();
        }
        if (request.recordingMaxSizeBytes() != null) {
            configuration.recordingMaxSizeBytes = request.recordingMaxSizeBytes();
        }
        if (request.recordingRetentionDays() != null) {
            configuration.recordingRetentionDays = request.recordingRetentionDays();
        }
        if (request.allowScreenSharing() != null) {
            configuration.allowScreenSharing = request.allowScreenSharing();
        }
        if (request.allowChat() != null) {
            configuration.allowChat = request.allowChat();
        }
        if (request.allowParticipantAutoJoin() != null) {
            configuration.allowParticipantAutoJoin = request.allowParticipantAutoJoin();
        }
        return toResponse(configurationRepository.save(configuration));
    }

    private boolean allValuesNull(MeetingConfigurationRequest request) {
        return request.maxDurationMinutes() == null
                && request.storageLimitBytes() == null
                && request.recordingLimitMinutes() == null
                && request.recordingMaxSizeBytes() == null
                && request.recordingRetentionDays() == null
                && request.allowScreenSharing() == null
                && request.allowChat() == null
                && request.allowParticipantAutoJoin() == null;
    }

    private MeetingConfigurationResponse toResponse(MeetingConfiguration configuration) {
        return new MeetingConfigurationResponse(
                configuration.id,
                configuration.meeting.id,
                configuration.maxDurationMinutes,
                configuration.storageLimitBytes,
                configuration.recordingLimitMinutes,
                configuration.recordingMaxSizeBytes,
                configuration.recordingRetentionDays,
                configuration.allowScreenSharing,
                configuration.allowChat,
                configuration.allowParticipantAutoJoin,
                configuration.updatedAt);
    }

    private AuthException notFound(String code, String message) {
        return new AuthException(HttpStatus.NOT_FOUND, code, message);
    }
}
