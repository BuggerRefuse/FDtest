package com.fdtest.platform.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = "username is required")
        @Pattern(regexp = "^[a-zA-Z0-9_]{4,32}$", message = "username must be 4-32 chars of letters, digits or underscore")
        String username,

        @NotBlank(message = "password is required")
        @Size(min = 6, max = 64, message = "password length must be 6-64")
        String password,

        @Size(max = 32, message = "nickname length must be at most 32")
        String nickname
) {
}
