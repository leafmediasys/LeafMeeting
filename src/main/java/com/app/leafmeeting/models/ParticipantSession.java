package com.app.leafmeeting.models;

import com.app.leafmeeting.constants.enums.ConnectionStatus;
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

@Entity
@Table(name = "participant_sessions", indexes =
        @Index(name = "idx_participant_sessions", columnList = "meeting_session_id, joined_at"))
public class ParticipantSession extends BaseUuidEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "meeting_session_id", nullable = false)
    public MeetingSession meetingSession;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "participant_id", nullable = false)
    public MeetingParticipant participant;

    @Column(name = "joined_at", nullable = false, updatable = false)
    public Instant joinedAt;

    @Column(name = "left_at")
    public Instant leftAt;

    @Column(name = "ip_address", length = 45)
    public String ipAddress;

    @Column(name = "user_agent", columnDefinition = "TEXT")
    public String userAgent;

    @Column(name = "device_type", length = 50)
    public String deviceType;

    @Column(name = "connection_status", length = 30)
    @Enumerated(EnumType.STRING)
    public ConnectionStatus connectionStatus = ConnectionStatus.CONNECTED;

    @Column(name = "created_at", nullable = false, updatable = false)
    public Instant createdAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        joinedAt = now;
        createdAt = now;
    }
}
