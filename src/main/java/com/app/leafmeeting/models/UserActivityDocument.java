package com.app.leafmeeting.models;

import java.time.Instant;
import java.util.Map;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

@Document(collection = "user_activity")
@CompoundIndex(name = "idx_activity_user_time", def = "{'user_id': 1, 'timestamp': -1}")
public class UserActivityDocument {

    @Id
    public String id;

    @Field("user_id")
    public String userId;

    @Field("activity_type")
    public String activityType;

    @Field("session_id")
    public String sessionId;

    public Map<String, Object> device;

    public Instant timestamp;
}
