package com.app.leafmeeting.models;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "meeting_configurations")
public class MeetingConfiguration extends BaseUuidEntity {

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "meeting_id", nullable = false, unique = true)
    public Meeting meeting;

    @Column(name = "max_duration_minutes")
    public Integer maxDurationMinutes;

    @Column(name = "storage_limit_bytes")
    public Long storageLimitBytes;

    @Column(name = "recording_limit_minutes")
    public Integer recordingLimitMinutes;

    @Column(name = "recording_max_size_bytes")
    public Long recordingMaxSizeBytes;

    @Column(name = "recording_retention_days")
    public Integer recordingRetentionDays;

    @Column(name = "allow_screen_sharing")
    public Boolean allowScreenSharing;

    @Column(name = "allow_chat")
    public Boolean allowChat;

    @Column(name = "allow_participant_auto_join")
    public Boolean allowParticipantAutoJoin;

    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt;

    @PrePersist
    @PreUpdate
    void onSave() {
        updatedAt = Instant.now();
    }
}
