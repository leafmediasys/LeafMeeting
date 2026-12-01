package com.app.leafmeeting.dtos;

import com.app.leafmeeting.constants.enums.MediaProvider;
import java.time.Instant;
import java.util.UUID;

public record MeetingStartResponse(
        MeetingResponse meeting,
        UUID meetingSessionId,
        String accessToken,
        Instant accessTokenExpiresAt,
        MediaProvider mediaProvider,
        SfuSessionInfo sfuSession) {
}
