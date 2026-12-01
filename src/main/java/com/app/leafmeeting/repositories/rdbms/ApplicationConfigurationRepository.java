package com.app.leafmeeting.repositories.rdbms;

import com.app.leafmeeting.models.ApplicationConfiguration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ApplicationConfigurationRepository
        extends JpaRepository<ApplicationConfiguration, UUID> {

    Optional<ApplicationConfiguration> findByConfigKey(String configKey);

    @EntityGraph(attributePaths = "updatedBy")
    List<ApplicationConfiguration> findAllByOrderByConfigKeyAsc();
}
