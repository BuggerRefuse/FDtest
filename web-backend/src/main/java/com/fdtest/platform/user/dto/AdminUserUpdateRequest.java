package com.fdtest.platform.user.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AdminUserUpdateRequest(
        @Pattern(regexp = "USER|ADMIN", message = "role must be USER or ADMIN")
        String role,

        Boolean enabled,

        @Size(max = 32, message = "nickname length must be at most 32")
        String nickname
) {
}