package com.app.leafmeeting.services;

import java.time.Instant;

public record IssuedAccessToken(String value, Instant expiresAt) {
}
