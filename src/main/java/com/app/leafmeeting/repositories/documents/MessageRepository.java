package com.app.leafmeeting.repositories.documents;

import com.app.leafmeeting.models.MessageDocument;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface MessageRepository extends MongoRepository<MessageDocument, String> {

    List<MessageDocument> findAllByMeetingIdAndDeletedAtIsNullOrderByCreatedAtDesc(
            String meetingId, Pageable pageable);

    List<MessageDocument> findAllByMeetingIdAndDeletedAtIsNullOrderByCreatedAtAsc(
            String meetingId, Pageable pageable);

    long countByMeetingIdAndDeletedAtIsNull(String meetingId);

    List<MessageDocument> findAllBySenderUserIdOrderByCreatedAtDesc(
            String senderUserId, Pageable pageable);
}
