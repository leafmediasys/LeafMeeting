package com.app.leafmeeting.dtos;

import com.app.leafmeeting.constants.enums.UserRoleType;
import jakarta.validation.constraints.NotNull;

public record UserRoleUpdateRequest(@NotNull UserRoleType role) {
}
