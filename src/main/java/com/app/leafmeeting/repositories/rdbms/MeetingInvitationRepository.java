package com.app.leafmeeting.repositories.rdbms;

import com.app.leafmeeting.models.MeetingInvitation;
import com.app.leafmeeting.constants.enums.InvitationStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MeetingInvitationRepository extends JpaRepository<MeetingInvitation, UUID> {

    Optional<MeetingInvitation> findByInvitationCode(String invitationCode);

    Optional<MeetingInvitation> findByIdAndInvitedUser_Id(UUID invitationId, UUID invitedUserId);

    Optional<MeetingInvitation> findByIdAndInvitedBy_Id(UUID invitationId, UUID invitedById);

    Optional<MeetingInvitation> findByMeeting_IdAndInvitedUser_Id(UUID meetingId, UUID invitedUserId);

    org.springframework.data.domain.Page<MeetingInvitation> findAllByMeeting_Id(
            UUID meetingId, Pageable pageable);

    Page<MeetingInvitation> findAllByInvitedUser_IdAndResponseStatus(
            UUID userId, InvitationStatus responseStatus, Pageable pageable);

    List<MeetingInvitation> findAllByMeeting_Id(UUID meetingId);

    boolean existsByInvitationCode(String invitationCode);
}
