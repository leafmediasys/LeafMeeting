package com.app.leafmeeting.models;

import com.app.leafmeeting.constants.enums.MeetingSessionStatus;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

@Entity
@Table(name = "meeting_sessions", uniqueConstraints = @UniqueConstraint(
        name = "uq_meeting_session_number", columnNames = {"meeting_id", "session_number"}))
public class MeetingSession extends BaseUuidEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "meeting_id", nullable = false)
    public Meeting meeting;

    @Column(name = "session_number", nullable = false)
    public int sessionNumber = 1;

    @Column(name = "started_at")
    public Instant startedAt;

    @Column(name = "ended_at")
    public Instant endedAt;

    @Column(name = "status", nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    public MeetingSessionStatus status = MeetingSessionStatus.CREATED;

    /** SFU room UUID assigned when this session is started. Null if SFU is unavailable. */
    @Column(name = "sfu_room_id", length = 36)
    public String sfuRoomId;

    /** HTTP endpoint of the SFU node that owns this room (e.g. http://sfu-node:8080). */
    @Column(name = "sfu_endpoint", length = 500)
    public String sfuEndpoint;
}
