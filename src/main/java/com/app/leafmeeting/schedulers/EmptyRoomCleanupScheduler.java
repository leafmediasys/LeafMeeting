package com.app.leafmeeting.schedulers;

import com.app.leafmeeting.constants.enums.MeetingSessionStatus;
import com.app.leafmeeting.models.MeetingSession;
import com.app.leafmeeting.repositories.rdbms.MeetingSessionRepository;
import com.app.leafmeeting.repositories.rdbms.MeetingConfigurationRepository;
import com.app.leafmeeting.repositories.rdbms.ParticipantSessionRepository;
import com.app.leafmeeting.services.MeetingService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled task that closes any LIVE meeting whose active participant
 * count has been zero for longer than the configured grace period.
 *
 * <p>This catches edge-cases where the participant leaves but the
 * WebSocket disconnect listener or REST leave endpoint failed to
 * trigger the meeting close (e.g., connectivity issues, browser crash).
 */
@Component
public class EmptyRoomCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(EmptyRoomCleanupScheduler.class);

    private final MeetingSessionRepository meetingSessionRepository;
    private final ParticipantSessionRepository participantSessionRepository;
    private final MeetingConfigurationRepository meetingConfigurationRepository;
    private final ObjectProvider<MeetingService> meetingServiceProvider;

    @Value("${app.meeting.empty-room-grace-period-minutes}")
    private int gracePeriodMinutes;

    public EmptyRoomCleanupScheduler(
            MeetingSessionRepository meetingSessionRepository,
            ParticipantSessionRepository participantSessionRepository,
            MeetingConfigurationRepository meetingConfigurationRepository,
            ObjectProvider<MeetingService> meetingServiceProvider) {
        this.meetingSessionRepository = meetingSessionRepository;
        this.participantSessionRepository = participantSessionRepository;
        this.meetingConfigurationRepository = meetingConfigurationRepository;
        this.meetingServiceProvider = meetingServiceProvider;
    }

    /**
     * Runs every minute; closes meetings where the room has been empty
     * for at least {@code gracePeriodMinutes} minutes.
     */
    @Scheduled(fixedDelayString = "${app.meeting.empty-room-check-interval-ms}")
    public void closeEmptyRooms() {
        List<MeetingSession> liveSessions =
                meetingSessionRepository.findAllByStatusWithMeeting(MeetingSessionStatus.LIVE);

        if (liveSessions.isEmpty()) return;

        Instant graceCutoff = Instant.now().minus(gracePeriodMinutes, ChronoUnit.MINUTES);

        for (MeetingSession session : liveSessions) {
            if (session.meeting == null || session.meeting.id == null) {
                log.warn("Skipping live meeting session {} with no persisted meeting",
                        session.id);
                continue;
            }

            var meetingConfiguration = meetingConfigurationRepository.findByMeeting_Id(session.meeting.id)
                    .orElse(null);
            if (meetingConfiguration != null
                    && meetingConfiguration.maxDurationMinutes != null
                    && session.startedAt != null
                    && !session.startedAt.plus(meetingConfiguration.maxDurationMinutes, ChronoUnit.MINUTES)
                            .isAfter(Instant.now())) {
                log.info("Meeting duration limit reached: ending meeting {} (session {})",
                        session.meeting.id, session.id);
                meetingServiceProvider.ifAvailable(service -> {
                    try {
                        service.end(session.meeting.id);
                    } catch (Exception ex) {
                        log.warn("Could not end meeting at its duration limit, session {}: {}",
                                session.id, ex.getMessage());
                    }
                });
                continue;
            }

            long activeCount = participantSessionRepository
                    .findAllByMeetingSession_IdAndLeftAtIsNull(session.id)
                    .size();

            if (activeCount == 0) {
                Instant emptySince = participantSessionRepository
                        .findAllByMeetingSession_Id(session.id).stream()
                        .map(participantSession -> participantSession.leftAt)
                        .filter(leftAt -> leftAt != null)
                        .max(Instant::compareTo)
                        .orElse(null);

                if (emptySince != null && emptySince.isBefore(graceCutoff)) {
                    log.info("Empty room cleanup: closing meeting {} (session {})",
                            session.meeting.id, session.id);
                    meetingServiceProvider.ifAvailable(service -> {
                        try {
                            service.end(session.meeting.id);
                        } catch (Exception ex) {
                            log.warn("Could not auto-close empty meeting session {}: {}",
                                    session.id, ex.getMessage());
                        }
                    });
                }
            }
        }
    }
}
