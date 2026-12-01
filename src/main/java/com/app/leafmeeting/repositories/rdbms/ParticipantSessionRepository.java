package com.app.leafmeeting.repositories.rdbms;

import com.app.leafmeeting.models.ParticipantSession;
import com.app.leafmeeting.constants.enums.MeetingSessionStatus;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ParticipantSessionRepository extends JpaRepository<ParticipantSession, UUID> {

    List<ParticipantSession> findAllByMeetingSession_IdOrderByJoinedAtAsc(UUID meetingSessionId);

    List<ParticipantSession> findAllByParticipant_IdOrderByJoinedAtDesc(UUID participantId);

    List<ParticipantSession> findAllByMeetingSession_IdAndLeftAtIsNull(UUID meetingSessionId);

    List<ParticipantSession> findAllByMeetingSession_Id(UUID meetingSessionId);

    @EntityGraph(attributePaths = {
            "participant",
            "participant.user",
            "meetingSession",
            "meetingSession.meeting"
    })
    List<ParticipantSession> findAllByParticipant_User_IdAndLeftAtIsNullAndMeetingSession_Status(
            UUID userId, MeetingSessionStatus status);

    @EntityGraph(attributePaths = {
            "participant",
            "participant.user",
            "meetingSession",
            "meetingSession.meeting"
    })
    List<ParticipantSession> findAllByParticipant_User_IdAndMeetingSession_Meeting_IdAndLeftAtIsNullAndMeetingSession_Status(
            UUID userId, UUID meetingId, MeetingSessionStatus status);

}
