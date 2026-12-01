package com.app.leafmeeting.dtos;

import com.app.leafmeeting.constants.enums.AccountStatus;
import com.app.leafmeeting.constants.enums.UserRoleType;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public record UserResponse(
        UUID id,
        String username,
        String name,
        String email,
        String phone,
        String countryCode,
        boolean emailVerified,
        AccountStatus accountStatus,
        Set<UserRoleType> roles,
        Instant createdAt) {
}
