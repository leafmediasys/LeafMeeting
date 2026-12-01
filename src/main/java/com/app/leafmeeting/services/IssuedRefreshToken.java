package com.app.leafmeeting.services;

import java.time.Instant;

public record IssuedRefreshToken(String value, Instant expiresAt) {
}
