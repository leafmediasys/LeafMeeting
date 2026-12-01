package com.app.leafmeeting.repositories.rdbms;

import com.app.leafmeeting.constants.enums.RecordingStatus;
import com.app.leafmeeting.models.MeetingRecording;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MeetingRecordingRepository extends JpaRepository<MeetingRecording, UUID> {

    List<MeetingRecording> findAllByMeeting_IdOrderByCreatedAtDesc(UUID meetingId);

    List<MeetingRecording> findAllByMeeting_IdAndRecordingStatusIn(
            UUID meetingId, Collection<RecordingStatus> statuses);

    List<MeetingRecording> findAllByMeeting_IdAndRecordingStatus(
            UUID meetingId, RecordingStatus status);

    List<MeetingRecording> findAllByRecordingStatusAndExpiresAtBefore(
            RecordingStatus status, Instant expiresAt);

    Optional<MeetingRecording> findByIdAndMeeting_Id(UUID recordingId, UUID meetingId);
}
