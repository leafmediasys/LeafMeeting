package com.app.leafmeeting.services;

import com.app.leafmeeting.dtos.NotificationResponse;
import com.app.leafmeeting.dtos.PageResponse;
import com.app.leafmeeting.models.NotificationDocument;
import com.app.leafmeeting.repositories.documents.NotificationRepository;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class NotificationService {

    private final NotificationRepository notificationRepository;

    public NotificationService(NotificationRepository notificationRepository) {
        this.notificationRepository = notificationRepository;
    }

    public PageResponse<NotificationResponse> list(UUID userId, int page, int size) {
        String userIdValue = userId.toString();
        PageRequest pageable = PageRequest.of(
                page,
                size,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        List<NotificationDocument> notifications =
                notificationRepository.findAllByUserIdOrderByCreatedAtDesc(userIdValue, pageable);
        long totalElements = notificationRepository.countByUserId(userIdValue);
        int totalPages = (int) Math.ceil((double) totalElements / size);
        return new PageResponse<>(
                notifications.stream().map(this::toResponse).toList(),
                page,
                size,
                totalElements,
                totalPages);
    }

    public NotificationResponse markRead(String notificationId, UUID userId) {
        NotificationDocument notification = notificationRepository
                .findByIdAndUserId(notificationId, userId.toString())
                .orElseThrow(() -> new AuthException(
                        HttpStatus.NOT_FOUND, "NOTIFICATION_NOT_FOUND", "Notification was not found"));
        if (!notification.read) {
            notification.read = true;
            notification.readAt = Instant.now();
            notification = notificationRepository.save(notification);
        }
        return toResponse(notification);
    }

    public NotificationResponse create(
            UUID userId,
            String type,
            String title,
            String message,
            Map<String, Object> reference) {
        if (userId == null || type == null || type.isBlank() || title == null || title.isBlank()
                || message == null || message.isBlank()) {
            throw new AuthException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_NOTIFICATION",
                    "Notification recipient, type, title, and message are required");
        }
        NotificationDocument notification = new NotificationDocument();
        notification.userId = userId.toString();
        notification.type = type.trim();
        notification.title = title.trim();
        notification.message = message.trim();
        notification.reference = reference == null
                ? Map.of()
                : Collections.unmodifiableMap(new HashMap<>(reference));
        notification.read = false;
        notification.createdAt = Instant.now();
        return toResponse(notificationRepository.save(notification));
    }

    private NotificationResponse toResponse(NotificationDocument notification) {
        return new NotificationResponse(
                notification.id,
                notification.userId,
                notification.type,
                notification.title,
                notification.message,
                notification.reference,
                notification.read,
                notification.createdAt,
                notification.readAt);
    }
}
