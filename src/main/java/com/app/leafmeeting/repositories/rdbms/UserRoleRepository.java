package com.app.leafmeeting.repositories.rdbms;

import com.app.leafmeeting.constants.enums.UserRoleType;
import com.app.leafmeeting.constants.enums.AccountStatus;
import com.app.leafmeeting.models.UserRole;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRoleRepository extends JpaRepository<UserRole, UUID> {

    @EntityGraph(attributePaths = "user")
    List<UserRole> findAllByUser_Id(UUID userId);

    @EntityGraph(attributePaths = "user")
    List<UserRole> findAllByUser_IdIn(Collection<UUID> userIds);

    boolean existsByUser_IdAndRole(UUID userId, UserRoleType role);

    long countByRole(UserRoleType role);

    long countByRoleAndUser_AccountStatus(UserRoleType role, AccountStatus accountStatus);

    void deleteAllByUser_Id(UUID userId);
}
