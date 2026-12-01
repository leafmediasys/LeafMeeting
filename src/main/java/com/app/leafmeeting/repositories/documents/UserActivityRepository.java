package com.app.leafmeeting.repositories.documents;

import com.app.leafmeeting.models.UserActivityDocument;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface UserActivityRepository extends MongoRepository<UserActivityDocument, String> {

    List<UserActivityDocument> findAllByUserIdOrderByTimestampDesc(String userId, Pageable pageable);

    List<UserActivityDocument> findAllByUserIdAndActivityTypeOrderByTimestampDesc(
            String userId, String activityType, Pageable pageable);
}
