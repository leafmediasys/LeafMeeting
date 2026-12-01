package com.app.leafmeeting.repositories.rdbms;

import com.app.leafmeeting.models.MeetingSession;
import com.app.leafmeeting.constants.enums.MeetingSessionStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MeetingSessionRepository extends JpaRepository<MeetingSession, UUID> {

    List<MeetingSession> findAllByMeeting_IdOrderBySessionNumberDesc(UUID meetingId);

    Optional<MeetingSession> findByMeeting_IdAndSessionNumber(UUID meetingId, int sessionNumber);

    Optional<MeetingSession> findFirstByMeeting_IdAndStatusOrderBySessionNumberDesc(
            UUID meetingId, com.app.leafmeeting.constants.enums.MeetingSessionStatus status);

    List<MeetingSession> findAllByStatus(com.app.leafmeeting.constants.enums.MeetingSessionStatus status);

    @Query("""
            select session from MeetingSession session
            join fetch session.meeting
            where session.status = :status
            """)
    List<MeetingSession> findAllByStatusWithMeeting(
            @Param("status") MeetingSessionStatus status);
}
