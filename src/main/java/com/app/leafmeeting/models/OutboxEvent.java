package com.app.leafmeeting.models;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "outbox_events", indexes =
        @Index(name = "idx_outbox_pending", columnList = "published_at, created_at"))
public class OutboxEvent extends BaseUuidEntity {

    @Column(name = "aggregate_type", nullable = false, length = 50)
    public String aggregateType;

    @Column(name = "aggregate_id", nullable = false, length = 100)
    public String aggregateId;

    @Column(name = "event_type", nullable = false, length = 100)
    public String eventType;

    @Column(name = "payload", nullable = false, columnDefinition = "json")
    public String payload;

    @Column(name = "created_at", nullable = false, updatable = false)
    public Instant createdAt;

    @Column(name = "published_at")
    public Instant publishedAt;

    @Column(name = "retry_count", nullable = false)
    public int retryCount;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }
}
