package com.app.leafmeeting.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.app.leafmeeting.models.NotificationDocument;
import com.app.leafmeeting.repositories.documents.NotificationRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationServiceTest {

    @Test
    void markReadUpdatesOnlyTheNotificationOwnedByUser() {
        NotificationRepository repository = mock(NotificationRepository.class);
        String notificationId = "notification-1";
        UUID userId = UUID.randomUUID();
        NotificationDocument notification = new NotificationDocument();
        notification.id = notificationId;
        notification.userId = userId.toString();
        notification.type = "MEETING_INVITATION";
        notification.title = "Invitation";
        notification.message = "You are invited";
        notification.createdAt = Instant.now();

        when(repository.findByIdAndUserId(notificationId, userId.toString()))
                .thenReturn(Optional.of(notification));
        when(repository.save(notification)).thenReturn(notification);

        NotificationService service = new NotificationService(repository);

        var response = service.markRead(notificationId, userId);

        assertTrue(response.read());
        assertEquals(notificationId, response.id());
        verify(repository).save(notification);
    }
}
