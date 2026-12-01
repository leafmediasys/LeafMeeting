package com.app.leafmeeting.models;

import com.app.leafmeeting.constants.enums.AdmissionStatus;
import com.app.leafmeeting.constants.enums.InvitationStatus;
import com.app.leafmeeting.constants.enums.ParticipantRole;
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
@Table(name = "meeting_participants", indexes = {
        @Index(name = "uq_meeting_registered_participant", columnList = "meeting_id, user_id", unique = true),
        @Index(name = "idx_participants_user", columnList = "user_id, meeting_id")
})
public class MeetingParticipant extends BaseUuidEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "meeting_id", nullable = false)
    public Meeting meeting;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    public User user;

    @Column(name = "participant_role", nullable = false, length = 30)
    @Enumerated(EnumType.STRING)
    public ParticipantRole participantRole = ParticipantRole.PARTICIPANT;

    @Column(name = "invitation_status", nullable = false, length = 30)
    @Enumerated(EnumType.STRING)
    public InvitationStatus invitationStatus = InvitationStatus.PENDING;

    @Column(name = "admission_status", nullable = false, length = 30)
    @Enumerated(EnumType.STRING)
    public AdmissionStatus admissionStatus = AdmissionStatus.WAITING;

    @Column(name = "host_admitted")
    public Boolean hostAdmitted = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    public Instant createdAt;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }
}
