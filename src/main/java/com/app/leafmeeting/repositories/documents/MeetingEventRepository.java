package com.app.leafmeeting.repositories.documents;

import com.app.leafmeeting.models.MeetingEventDocument;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface MeetingEventRepository extends MongoRepository<MeetingEventDocument, String> {

    List<MeetingEventDocument> findAllByMeetingIdOrderByEventTimeDesc(
            String meetingId, Pageable pageable);

    List<MeetingEventDocument> findAllByMeetingIdAndEventTypeOrderByEventTimeDesc(
            String meetingId, String eventType, Pageable pageable);
}
