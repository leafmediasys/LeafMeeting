package com.app.leafmeeting.models;

import com.app.leafmeeting.constants.enums.InvitationStatus;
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
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import org.hibernate.annotations.Check;

@Entity
@Check(constraints = "response_status IN ('PENDING','ACCEPTED','REJECTED','CANCELLED')")
@Table(name = "meeting_invitations",
        indexes = @Index(name = "idx_invitations_user", columnList = "invited_user_id, response_status"),
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_meeting_invitation_code", columnNames = "invitation_code"),
                @UniqueConstraint(name = "uq_meeting_invitation_user",
                        columnNames = {"meeting_id", "invited_user_id"})
        })
public class MeetingInvitation extends BaseUuidEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "meeting_id", nullable = false)
    public Meeting meeting;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "invited_by", nullable = false)
    public User invitedBy;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "invited_user_id", nullable = false)
    public User invitedUser;

    @Column(name = "invitation_code", nullable = false, length = 100)
    public String invitationCode;

    @Column(name = "response_status", nullable = false, length = 30)
    @Enumerated(EnumType.STRING)
    public InvitationStatus responseStatus = InvitationStatus.PENDING;

    @Column(name = "sent_at", nullable = false, updatable = false)
    public Instant sentAt;

    @Column(name = "responded_at")
    public Instant respondedAt;

    @PrePersist
    void onCreate() {
        sentAt = Instant.now();
    }
}
