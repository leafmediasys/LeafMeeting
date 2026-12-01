package com.app.leafmeeting.dtos;

import com.app.leafmeeting.constants.enums.TokenType;
import java.time.Instant;

public record AuthTokenResponse(
        String accessToken,
        String refreshToken,
        TokenType tokenType,
        Instant accessTokenExpiresAt,
        Instant refreshTokenExpiresAt,
        UserResponse user) {
}
