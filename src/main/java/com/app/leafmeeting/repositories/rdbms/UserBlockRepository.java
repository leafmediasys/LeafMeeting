package com.app.leafmeeting.repositories.rdbms;

import com.app.leafmeeting.models.UserBlock;
import java.util.List;
import java.util.UUID;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserBlockRepository extends JpaRepository<UserBlock, UUID> {

    List<UserBlock> findAllByUser_IdAndActiveTrue(UUID userId);

    List<UserBlock> findAllByUser_IdAndActiveTrueAndExpiresAtAfter(UUID userId, Instant now);

    boolean existsByUser_IdAndActiveTrue(UUID userId);

    @Query("""
            select case when count(block) > 0 then true else false end
            from UserBlock block
            where block.user.id = :userId
              and block.active = true
              and (block.expiresAt is null or block.expiresAt > :now)
            """)
    boolean hasActiveBlock(@Param("userId") UUID userId, @Param("now") Instant now);
}
