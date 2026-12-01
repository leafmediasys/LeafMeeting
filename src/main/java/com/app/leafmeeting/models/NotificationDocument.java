package com.app.leafmeeting.models;

import java.time.Instant;
import java.util.Map;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

@Document(collection = "notifications")
@CompoundIndex(name = "idx_notification_user_created", def = "{'user_id': 1, 'created_at': -1}")
@CompoundIndex(name = "idx_notification_user_read", def = "{'user_id': 1, 'read': 1}")
public class NotificationDocument {

    @Id
    public String id;

    @Field("user_id")
    public String userId;

    public String type;

    public String title;

    public String message;

    public Map<String, Object> reference;

    public boolean read;

    @Field("created_at")
    public Instant createdAt;

    @Field("read_at")
    public Instant readAt;
}
