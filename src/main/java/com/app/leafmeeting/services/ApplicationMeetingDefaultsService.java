package com.app.leafmeeting.services;

import com.app.leafmeeting.dtos.MeetingDefaultsResponse;
import com.app.leafmeeting.repositories.rdbms.ApplicationConfigurationRepository;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class ApplicationMeetingDefaultsService {
    private final ApplicationConfigurationRepository configurationRepository;

    public ApplicationMeetingDefaultsService(ApplicationConfigurationRepository configurationRepository) {
        this.configurationRepository = configurationRepository;
    }

    public MeetingDefaultsResponse getDefaults() {
        Map<String, String> values = configurationRepository.findAllByOrderByConfigKeyAsc().stream()
                .collect(Collectors.toMap(configuration -> configuration.configKey,
                        configuration -> configuration.configValue));
        return new MeetingDefaultsResponse(
                booleanValue(values, "meeting.defaults.recordingEnabled", true),
                booleanValue(values, "meeting.defaults.allowScreenSharing", true),
                booleanValue(values, "meeting.defaults.allowChat", true),
                booleanValue(values, "meeting.defaults.allowParticipantAutoJoin", true),
                integerValue(values, "meeting.defaults.maxDurationMinutes"),
                longValue(values, "meeting.defaults.storageLimitBytes"),
                integerValue(values, "meeting.defaults.recordingLimitMinutes"),
                longValue(values, "meeting.defaults.recordingMaxSizeBytes"),
                integerValue(values, "meeting.defaults.recordingRetentionDays"));
    }

    private boolean booleanValue(Map<String, String> values, String key, boolean fallback) {
        String value = values.get(key);
        if (value == null || "null".equals(value)) {
            return fallback;
        }
        if ("true".equals(value)) {
            return true;
        }
        if ("false".equals(value)) {
            return false;
        }
        throw new IllegalStateException("Application configuration must be a JSON boolean: " + key);
    }

    private Integer integerValue(Map<String, String> values, String key) {
        return numberValue(values, key).map(value -> {
            if (value > Integer.MAX_VALUE) {
                throw new IllegalStateException("Application configuration exceeds the supported range: " + key);
            }
            return value.intValue();
        }).orElse(null);
    }

    private Long longValue(Map<String, String> values, String key) {
        return numberValue(values, key).orElse(null);
    }

    private Optional<Long> numberValue(Map<String, String> values, String key) {
        return Optional.ofNullable(values.get(key))
                .filter(value -> !"null".equals(value))
                .map(value -> {
                    try {
                        long parsed = Long.parseLong(value);
                        if (parsed <= 0) {
                            throw new IllegalStateException("Application configuration must be positive: " + key);
                        }
                        return parsed;
                    } catch (NumberFormatException exception) {
                        throw new IllegalStateException("Application configuration must be a JSON number: " + key, exception);
                    }
                });
    }
}
