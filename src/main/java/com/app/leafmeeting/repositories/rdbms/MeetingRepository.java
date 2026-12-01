package com.app.leafmeeting.repositories.rdbms;

import com.app.leafmeeting.constants.enums.MeetingStatus;
import com.app.leafmeeting.models.Meeting;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MeetingRepository extends JpaRepository<Meeting, UUID> {

    Optional<Meeting> findByMeetingCode(String meetingCode);

    @Query("select meeting.host.id from Meeting meeting where meeting.id = :meetingId")
    Optional<UUID> findHostIdById(@Param("meetingId") UUID meetingId);

    boolean existsByIdAndHost_Id(UUID meetingId, UUID hostId);

    boolean existsByMeetingCode(String meetingCode);

    Page<Meeting> findAllByHost_IdOrderByCreatedAtDesc(UUID hostId, Pageable pageable);

    List<Meeting> findAllByStatusOrderByScheduledStartAsc(MeetingStatus status);

    @Query("""
            select meeting from Meeting meeting
            where :query is null
               or lower(meeting.meetingName) like lower(concat('%', :query, '%'))
               or lower(meeting.meetingCode) like lower(concat('%', :query, '%'))
            """)
    Page<Meeting> adminSearch(@Param("query") String query, Pageable pageable);
}
