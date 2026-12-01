package com.app.leafmeeting.middlewares.listeners;

import com.app.leafmeeting.adapters.sfu.SfuRoomClient;
import com.app.leafmeeting.constants.enums.ConnectionStatus;
import com.app.leafmeeting.constants.enums.MeetingSessionStatus;
import com.app.leafmeeting.dtos.RealtimeEvent;
import com.app.leafmeeting.models.ParticipantSession;
import com.app.leafmeeting.repositories.rdbms.ParticipantSessionRepository;
import java.security.Principal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;

@Component
public class WebSocketDisconnectListener {

    private static final Logger log = LoggerFactory.getLogger(WebSocketDisconnectListener.class);
    private static final Pattern PARTICIPANT_TOPIC =
            Pattern.compile("^/topic/meetings/([0-9a-fA-F-]{36})/participants$");

    private final ParticipantSessionRepository participantSessionRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final SfuRoomClient sfuRoomClient;
    private final Map<String, Map<UUID, UUID>> subscriptionsByWebSocketSession = new ConcurrentHashMap<>();

    public WebSocketDisconnectListener(
            ParticipantSessionRepository participantSessionRepository,
            SimpMessagingTemplate messagingTemplate,
            SfuRoomClient sfuRoomClient) {
        this.participantSessionRepository = participantSessionRepository;
        this.messagingTemplate = messagingTemplate;
        this.sfuRoomClient = sfuRoomClient;
    }

    @EventListener
    public void onSubscribe(SessionSubscribeEvent event) {
        SimpMessageHeaderAccessor headers = SimpMessageHeaderAccessor.wrap(event.getMessage());
        String sessionId = headers.getSessionId();
        String destination = headers.getDestination();
        Principal user = event.getUser();
        if (sessionId == null || destination == null || user == null || user.getName() == null) return;

        Matcher matcher = PARTICIPANT_TOPIC.matcher(destination);
        if (!matcher.matches()) return;

        try {
            UUID userId = UUID.fromString(user.getName());
            UUID meetingId = UUID.fromString(matcher.group(1));
            subscriptionsByWebSocketSession
                    .computeIfAbsent(sessionId, ignored -> new ConcurrentHashMap<>())
                    .put(meetingId, userId);
        } catch (IllegalArgumentException exception) {
            log.warn("Ignoring malformed meeting topic subscription {}", destination);
        }
    }

    @EventListener
    @Transactional
    public void onDisconnect(SessionDisconnectEvent event) {
        Map<UUID, UUID> subscriptions = event.getSessionId() == null
                ? Map.of()
                : subscriptionsByWebSocketSession.remove(event.getSessionId());
        if (subscriptions == null || subscriptions.isEmpty()) return;

        Principal user = event.getUser();
        if (user == null || user.getName() == null) {
            return;
        }

        UUID userId;
        try {
            userId = UUID.fromString(user.getName());
        } catch (IllegalArgumentException ex) {
            return;
        }

        log.debug("WebSocket disconnected for user: {}", userId);
        Instant now = Instant.now();
        Set<UUID> meetingIds = subscriptions.entrySet().stream()
                .filter(subscription -> subscriptionsByWebSocketSession.values().stream()
                        .noneMatch(other -> userId.equals(other.get(subscription.getKey()))))
                .map(Map.Entry::getKey)
                .collect(java.util.stream.Collectors.toSet());
        if (meetingIds.isEmpty()) return;

        List<ParticipantSession> activeSessions = meetingIds.stream()
                .flatMap(meetingId -> participantSessionRepository
                        .findAllByParticipant_User_IdAndMeetingSession_Meeting_IdAndLeftAtIsNullAndMeetingSession_Status(
                                userId, meetingId, MeetingSessionStatus.LIVE)
                        .stream())
                .toList();
        List<RealtimeEvent> departureEvents = new ArrayList<>();
        Set<UUID> announcedMeetings = new HashSet<>();
        Map<UUID, UUID> sfuRoomsByMeeting = new ConcurrentHashMap<>();

        for (ParticipantSession session : activeSessions) {
            session.leftAt = now;
            session.connectionStatus = ConnectionStatus.DISCONNECTED;
            participantSessionRepository.save(session);
            log.info("Participant {} disconnected; session {} remains available for reconnect",
                    userId, session.id);

            UUID meetingId = session.meetingSession != null
                    && session.meetingSession.meeting != null
                    ? session.meetingSession.meeting.id
                    : null;
            if (meetingId == null) {
                continue;
            }
            if (session.meetingSession.sfuRoomId != null
                    && session.participant.admissionStatus
                            == com.app.leafmeeting.constants.enums.AdmissionStatus.ADMITTED) {
                try {
                    sfuRoomsByMeeting.put(
                            meetingId, UUID.fromString(session.meetingSession.sfuRoomId));
                } catch (IllegalArgumentException exception) {
                    log.warn("Invalid SFU room ID for meeting {}: {}", meetingId,
                            session.meetingSession.sfuRoomId);
                }
            }
            if (!announcedMeetings.add(meetingId)) {
                continue;
            }

            UUID participantId = session.participant != null ? session.participant.id : null;
            Map<String, Object> participantPayload = participantId == null
                    ? Map.of("userId", userId.toString(), "leftAt", now.toString())
                    : Map.of(
                            "participantId", participantId.toString(),
                            "userId", userId.toString(),
                            "leftAt", now.toString());
            departureEvents.add(new RealtimeEvent(
                    "PARTICIPANT_LEFT",
                    meetingId,
                    userId.toString(),
                    participantPayload,
                    now));
        }

        Runnable afterCommit = () -> {
            sfuRoomsByMeeting.forEach((meetingId, roomId) -> {
                try {
                    sfuRoomClient.leavePeer(roomId, userId.toString());
                } catch (Exception exception) {
                    log.warn("Could not remove disconnected peer {} from SFU room {}: {}",
                            userId, roomId, exception.getMessage());
                }
            });
            departureEvents.forEach(realtimeEvent ->
                    messagingTemplate.convertAndSend(
                            "/topic/meetings/" + realtimeEvent.meetingId() + "/participants",
                            realtimeEvent));
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    afterCommit.run();
                }
            });
        } else {
            afterCommit.run();
        }
    }
}
