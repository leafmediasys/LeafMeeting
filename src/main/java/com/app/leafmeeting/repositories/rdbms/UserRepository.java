package com.app.leafmeeting.repositories.rdbms;

import com.app.leafmeeting.constants.enums.AccountStatus;
import com.app.leafmeeting.models.User;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    Optional<User> findByUsername(String username);

    boolean existsByEmail(String email);

    boolean existsByEmailAndIdNot(String email, UUID id);

    boolean existsByUsername(String username);

    @Query("""
            select user from User user
            where user.accountStatus = :status
              and (
                  lower(user.name) like lower(concat('%', :query, '%'))
                  or lower(user.username) like lower(concat('%', :query, '%'))
                  or lower(user.email) like lower(concat('%', :query, '%'))
              )
            """)
    Page<User> searchByStatusAndQuery(
            @Param("status") AccountStatus status,
            @Param("query") String query,
            Pageable pageable);

    @Query("""
            select user from User user
            where :query is null
               or lower(user.name) like lower(concat('%', :query, '%'))
               or lower(user.username) like lower(concat('%', :query, '%'))
               or lower(user.email) like lower(concat('%', :query, '%'))
            """)
    Page<User> adminSearch(@Param("query") String query, Pageable pageable);
}
