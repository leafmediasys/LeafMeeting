package com.app.leafmeeting.dtos;

import java.time.Instant;

public record LogoutResponse(boolean loggedOut, Instant loggedOutAt) {
}
