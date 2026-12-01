package com.app.leafmeeting.configs;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.auth")
public record AuthProperties(
        @NotBlank String verificationUrl,
        @NotBlank String mailFrom,
        boolean requireEmailVerification) {
}
