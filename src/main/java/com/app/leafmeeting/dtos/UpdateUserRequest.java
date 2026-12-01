package com.app.leafmeeting.dtos;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;

public record UpdateUserRequest(
        @Size(max = 150) String name,
        @Email @Size(max = 255) String email,
        @Size(max = 25) String phone,
        @Size(max = 10) String countryCode) {
}
