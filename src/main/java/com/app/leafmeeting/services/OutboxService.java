package com.app.leafmeeting.services;

import com.app.leafmeeting.models.OutboxEvent;
import com.app.leafmeeting.repositories.rdbms.OutboxEventRepository;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.context.ApplicationEventPublisher;

@Service
public class OutboxService {

    private static final Logger LOGGER = LoggerFactory.getLogger(OutboxService.class);
    private static final int BATCH_SIZE = 100;

    private final OutboxEventRepository outboxRepository;
    private final ApplicationEventPublisher eventPublisher;

    public OutboxService(
            OutboxEventRepository outboxRepository,
            ApplicationEventPublisher eventPublisher) {
        this.outboxRepository = outboxRepository;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public OutboxEvent enqueue(String aggregateType, String aggregateId, String eventType, String payload) {
        if (aggregateType == null || aggregateType.isBlank()
                || aggregateId == null || aggregateId.isBlank()
                || eventType == null || eventType.isBlank()
                || payload == null || payload.isBlank()) {
            throw new IllegalArgumentException("Outbox aggregate, event type, and payload are required");
        }
        OutboxEvent event = new OutboxEvent();
        event.aggregateType = aggregateType.trim();
        event.aggregateId = aggregateId.trim();
        event.eventType = eventType.trim();
        event.payload = payload;
        return outboxRepository.save(event);
    }

    @Scheduled(fixedDelayString = "${app.outbox.fixed-delay-ms}")
    @Transactional
    public int publishPending() {
        var pendingEvents = outboxRepository.lockPending(PageRequest.of(0, BATCH_SIZE));
        int published = 0;
        for (OutboxEvent event : pendingEvents) {
            try {
                eventPublisher.publishEvent(new OutboxMessage(
                        event.id,
                        event.aggregateType,
                        event.aggregateId,
                        event.eventType,
                        event.payload,
                        event.createdAt));
                event.publishedAt = Instant.now();
                outboxRepository.save(event);
                published++;
            } catch (RuntimeException exception) {
                event.retryCount++;
                outboxRepository.save(event);
                LOGGER.error(
                        "Could not publish outbox event {} (retry {})",
                        event.id,
                        event.retryCount,
                        exception);
            }
        }
        return published;
    }

    public record OutboxMessage(
            java.util.UUID id,
            String aggregateType,
            String aggregateId,
            String eventType,
            String payload,
            Instant createdAt) {
    }
}
