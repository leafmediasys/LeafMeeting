package com.app.leafmeeting.models;

import com.app.leafmeeting.constants.enums.RecordingStatus;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.Check;

@Entity
@Check(constraints = "recording_status IN ('PENDING','RECORDING','PROCESSING','READY','FAILED','DELETED')")
@Table(name = "meeting_recordings", indexes =
        @Index(name = "idx_recordings_expiry", columnList = "expires_at"))
public class MeetingRecording extends BaseUuidEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "meeting_id", nullable = false)
    public Meeting meeting;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "meeting_session_id")
    public MeetingSession meetingSession;

    @Column(name = "storage_key", length = 500)
    public String storageKey;

    @Column(name = "file_name", length = 255)
    public String fileName;

    @Column(name = "mime_type", length = 100)
    public String mimeType;

    @Column(name = "file_size")
    public Long fileSize = 0L;

    @Column(name = "duration_seconds")
    public Integer durationSeconds = 0;

    @Column(name = "recording_status", nullable = false, length = 30)
    @Enumerated(EnumType.STRING)
    public RecordingStatus recordingStatus = RecordingStatus.PENDING;

    @Column(name = "started_at")
    public Instant startedAt;

    @Column(name = "completed_at")
    public Instant completedAt;

    @Column(name = "expires_at")
    public Instant expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    public Instant createdAt;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }
}
