package com.app.leafmeeting.models;

import com.app.leafmeeting.constants.enums.MeetingStatus;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import org.hibernate.annotations.Check;

@Entity
@Check(constraints = "status IN ('SCHEDULED','LIVE','COMPLETED','CANCELLED','EXPIRED')"
        + " AND (scheduled_end IS NULL OR scheduled_start IS NULL OR scheduled_end > scheduled_start)")
@Table(name = "meetings", indexes = {
        @Index(name = "idx_meetings_host", columnList = "host_user_id, created_at"),
        @Index(name = "idx_meetings_schedule", columnList = "status, scheduled_start")
}, uniqueConstraints = @UniqueConstraint(name = "uq_meetings_code", columnNames = "meeting_code"))
public class Meeting extends BaseUuidEntity {

    @Column(name = "meeting_code", nullable = false, length = 100)
    public String meetingCode;

    @Column(name = "meeting_name", nullable = false, length = 255)
    public String meetingName;

    @Column(name = "description", columnDefinition = "TEXT")
    public String description;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "host_user_id", nullable = false)
    public User host;

    @Column(name = "scheduled_start")
    public Instant scheduledStart;

    @Column(name = "scheduled_end")
    public Instant scheduledEnd;

    @Column(name = "actual_start")
    public Instant actualStart;

    @Column(name = "actual_end")
    public Instant actualEnd;

    @Column(name = "status", nullable = false, length = 30)
    @Enumerated(EnumType.STRING)
    public MeetingStatus status = MeetingStatus.SCHEDULED;

    @Column(name = "allow_registered_only", nullable = false)
    private boolean legacyRegisteredOnly = true;

    @Column(name = "allow_guest_admission", nullable = false)
    private boolean legacyGuestAdmission;

    @Column(name = "max_participants", nullable = false)
    public int maxParticipants = 100;

    @Column(name = "recording_enabled", nullable = false)
    public boolean recordingEnabled = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    public Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }
}
