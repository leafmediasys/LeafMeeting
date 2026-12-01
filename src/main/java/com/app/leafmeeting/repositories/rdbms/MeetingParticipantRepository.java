package com.app.leafmeeting.repositories.rdbms;

import com.app.leafmeeting.constants.enums.AdmissionStatus;
import com.app.leafmeeting.models.MeetingParticipant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MeetingParticipantRepository extends JpaRepository<MeetingParticipant, UUID> {

    @EntityGraph(attributePaths = "user")
    List<MeetingParticipant> findAllByMeeting_Id(UUID meetingId);

    @EntityGraph(attributePaths = "user")
    Page<MeetingParticipant> findAllByMeeting_Id(UUID meetingId, Pageable pageable);

    List<MeetingParticipant> findAllByUser_Id(UUID userId);

    @EntityGraph(attributePaths = "user")
    Optional<MeetingParticipant> findByMeeting_IdAndUser_Id(UUID meetingId, UUID userId);

    @EntityGraph(attributePaths = {"meeting", "user"})
    Optional<MeetingParticipant> findWithUserById(UUID id);

    boolean existsByMeeting_IdAndUser_IdAndAdmissionStatus(
            UUID meetingId, UUID userId, AdmissionStatus admissionStatus);

    boolean existsByMeeting_IdAndUser_Id(UUID meetingId, UUID userId);

    long countByMeeting_Id(UUID meetingId);

    long countByMeeting_IdAndAdmissionStatus(UUID meetingId, AdmissionStatus admissionStatus);
}
