package com.app.leafmeeting.models;

import com.app.leafmeeting.constants.enums.BlockType;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "user_blocks")
public class UserBlock extends BaseUuidEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    public User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "blocked_by", nullable = false)
    public User blockedBy;

    @Column(name = "reason", columnDefinition = "TEXT")
    public String reason;

    @Column(name = "block_type", nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    public BlockType blockType = BlockType.PERMANENT;

    @Column(name = "expires_at")
    public Instant expiresAt;

    @Column(name = "is_active", nullable = false)
    public boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    public Instant createdAt;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }
}
