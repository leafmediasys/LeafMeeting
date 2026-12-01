package com.app.leafmeeting.repositories.documents;

import com.app.leafmeeting.models.NotificationDocument;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface NotificationRepository extends MongoRepository<NotificationDocument, String> {

    Optional<NotificationDocument> findByIdAndUserId(String id, String userId);

    List<NotificationDocument> findAllByUserIdOrderByCreatedAtDesc(String userId, Pageable pageable);

    List<NotificationDocument> findAllByUserIdAndReadFalseOrderByCreatedAtDesc(
            String userId, Pageable pageable);

    long countByUserIdAndReadFalse(String userId);

    long countByUserId(String userId);
}
