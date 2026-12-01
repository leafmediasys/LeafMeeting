package com.app.leafmeeting.services;

import com.app.leafmeeting.dtos.MediaSignalingCommand;
import com.app.leafmeeting.dtos.RealtimeEvent;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class MediaService {

    public RealtimeEvent relaySignaling(
            UUID meetingId, UUID senderId, MediaSignalingCommand command) {
        Map<String, Object> payload = command.payload() == null ? Map.of() : command.payload();
        return new RealtimeEvent(
                command.signalType(),
                meetingId,
                senderId.toString(),
                Map.of(
                        "recipientUserId", command.recipientUserId().toString(),
                        "data", payload),
                Instant.now());
    }
}
