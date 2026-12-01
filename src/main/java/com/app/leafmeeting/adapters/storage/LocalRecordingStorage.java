package com.app.leafmeeting.adapters.storage;

import com.app.leafmeeting.configs.RecordingStorageProperties;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Component;

@Component
public class LocalRecordingStorage {

    private final Path root;

    public LocalRecordingStorage(RecordingStorageProperties properties) {
        this.root = properties.locationPath();
    }

    public synchronized void put(String relativeKey, byte[] content) {
        put(relativeKey, new ByteArrayInputStream(content));
    }

    public synchronized void put(String relativeKey, InputStream content) {
        Path target = resolve(relativeKey);
        try {
            Files.createDirectories(target.getParent());
            Files.copy(content, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException exception) {
            throw new RecordingStorageException("Could not store meeting recording", exception);
        }
    }

    public synchronized void delete(String relativeKey) {
        try {
            Files.deleteIfExists(resolve(relativeKey));
        } catch (IOException exception) {
            throw new RecordingStorageException("Could not delete meeting recording", exception);
        }
    }

    public Resource open(String relativeKey) {
        Path target = resolve(relativeKey);
        try {
            if (!Files.isRegularFile(target)) {
                throw new RecordingStorageException(
                        "Meeting recording file was not found", new IOException(target.toString()));
            }
            return new UrlResource(target.toUri());
        } catch (IOException exception) {
            throw new RecordingStorageException("Could not open meeting recording", exception);
        }
    }

    private Path resolve(String relativeKey) {
        if (relativeKey == null || relativeKey.isBlank()) {
            throw new IllegalArgumentException("Recording storage key is required");
        }
        Path target = root.resolve(relativeKey).normalize();
        if (!target.startsWith(root)) {
            throw new IllegalArgumentException("Recording storage key is outside the configured storage location");
        }
        return target;
    }

    public static class RecordingStorageException extends RuntimeException {
        public RecordingStorageException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
