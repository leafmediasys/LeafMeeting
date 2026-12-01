package com.app.leafmeeting.models;

import java.time.Instant;
import java.util.Map;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

@Document(collection = "meeting_events")
@CompoundIndex(name = "idx_event_meeting_time", def = "{'meeting_id': 1, 'event_time': -1}")
public class MeetingEventDocument {

    @Id
    public String id;

    @Field("meeting_id")
    public String meetingId;

    @Field("event_type")
    public String eventType;

    @Field("participant_id")
    public String participantId;

    @Field("performed_by")
    public String performedBy;

    @Field("event_time")
    public Instant eventTime;

    public Map<String, Object> metadata;
}
