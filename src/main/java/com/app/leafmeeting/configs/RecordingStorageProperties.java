package com.app.leafmeeting.configs;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.recordings.storage")
public record RecordingStorageProperties(String location) {

    public RecordingStorageProperties {
        if (location == null || location.isBlank()) {
            throw new IllegalArgumentException("Recording storage location is required");
        }
    }

    public Path locationPath() {
        return Path.of(location).toAbsolutePath().normalize();
    }
}
