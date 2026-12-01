package com.app.leafmeeting.models;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

@Document(collection = "messages")
@CompoundIndex(name = "idx_message_meeting_created", def = "{'meeting_id': 1, 'created_at': -1}")
@CompoundIndex(name = "idx_message_sender_created", def = "{'sender_user_id': 1, 'created_at': -1}")
public class MessageDocument {

    @Id
    public String id;

    @Field("meeting_id")
    public String meetingId;

    @Field("sender_user_id")
    public String senderUserId;

    @Field("sender_name")
    public String senderName;

    @Field("sender_participant_id")
    public String senderParticipantId;

    @Field("message_type")
    public String messageType;

    public Map<String, Object> content;

    public List<Map<String, Object>> attachments;

    @Field("created_at")
    public Instant createdAt;

    @Field("edited_at")
    public Instant editedAt;

    @Field("deleted_at")
    public Instant deletedAt;
}
