package com.app.leafmeeting.models;

import com.app.leafmeeting.constants.enums.UserRoleType;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import org.hibernate.annotations.Check;

@Entity
@Check(constraints = "role IN ('USER','ADMIN','SUPER_ADMIN')")
@Table(name = "user_roles", uniqueConstraints =
        @UniqueConstraint(name = "uq_user_roles_user_role", columnNames = {"user_id", "role"}))
public class UserRole extends BaseUuidEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    public User user;

    @Column(name = "role", nullable = false, length = 30)
    @Enumerated(EnumType.STRING)
    public UserRoleType role;

    @Column(name = "created_at", nullable = false, updatable = false)
    public Instant createdAt;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }
}
