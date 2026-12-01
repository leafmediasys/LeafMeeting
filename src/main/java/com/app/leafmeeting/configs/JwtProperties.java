package com.app.leafmeeting.configs;

import jakarta.validation.constraints.NotBlank;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.security.jwt")
public record JwtProperties(
        @NotBlank String secret,
        @NotBlank String issuer,
        Duration accessTokenTtl,
        Duration refreshTokenTtl,
        Duration emailVerificationTtl) {

    public JwtProperties {
        requirePositive(accessTokenTtl, "access-token TTL");
        requirePositive(refreshTokenTtl, "refresh-token TTL");
        requirePositive(emailVerificationTtl, "email-verification TTL");
    }

    private static void requirePositive(Duration duration, String name) {
        if (duration != null && (duration.isZero() || duration.isNegative())) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }
}
