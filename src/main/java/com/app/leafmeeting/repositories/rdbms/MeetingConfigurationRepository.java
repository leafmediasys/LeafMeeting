package com.app.leafmeeting.repositories.rdbms;

import com.app.leafmeeting.models.MeetingConfiguration;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MeetingConfigurationRepository extends JpaRepository<MeetingConfiguration, UUID> {

    Optional<MeetingConfiguration> findByMeeting_Id(UUID meetingId);
}
