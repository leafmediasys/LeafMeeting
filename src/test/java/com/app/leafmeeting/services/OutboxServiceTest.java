package com.app.leafmeeting.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.app.leafmeeting.models.OutboxEvent;
import com.app.leafmeeting.repositories.rdbms.OutboxEventRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;

class OutboxServiceTest {

    @Test
    void publishPendingPublishesEventAndMarksItPublished() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        OutboxEvent event = pendingEvent();
        when(repository.lockPending(PageRequest.of(0, 100))).thenReturn(List.of(event));
        OutboxService service = new OutboxService(repository, publisher);

        int published = service.publishPending();

        assertEquals(1, published);
        assertEquals("MEETING_CREATED", event.eventType);
        org.junit.jupiter.api.Assertions.assertNotNull(event.publishedAt);
        verify(publisher).publishEvent(any(OutboxService.OutboxMessage.class));
        verify(repository).save(event);
    }

    @Test
    void publishPendingIncrementsRetryCountWhenPublisherFails() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        OutboxEvent event = pendingEvent();
        when(repository.lockPending(PageRequest.of(0, 100))).thenReturn(List.of(event));
        org.mockito.Mockito.doThrow(new IllegalStateException("subscriber failed"))
                .when(publisher)
                .publishEvent(any(OutboxService.OutboxMessage.class));
        OutboxService service = new OutboxService(repository, publisher);

        int published = service.publishPending();

        assertEquals(0, published);
        assertEquals(1, event.retryCount);
        org.junit.jupiter.api.Assertions.assertNull(event.publishedAt);
        verify(repository).save(event);
    }

    private OutboxEvent pendingEvent() {
        OutboxEvent event = new OutboxEvent();
        event.id = UUID.randomUUID();
        event.aggregateType = "Meeting";
        event.aggregateId = UUID.randomUUID().toString();
        event.eventType = "MEETING_CREATED";
        event.payload = "{\"meetingId\":\"example\"}";
        event.createdAt = Instant.now();
        return event;
    }
}
