package com.app.leafmeeting.repositories.rdbms;

import com.app.leafmeeting.models.EmailVerification;
import java.time.Instant;
import java.util.Optional;
import java.util.List;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmailVerificationRepository extends JpaRepository<EmailVerification, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select verification from EmailVerification verification
            where verification.tokenHash = :tokenHash
              and verification.verifiedAt is null
              and verification.expiresAt > :now
            """)
    Optional<EmailVerification> findUsableToken(
            @Param("tokenHash") String tokenHash, @Param("now") Instant now);

    Optional<EmailVerification> findTopByUser_IdOrderByCreatedAtDesc(UUID userId);

    List<EmailVerification> findAllByUser_IdAndVerifiedAtIsNull(UUID userId);
}
