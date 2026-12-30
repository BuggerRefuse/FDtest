package com.fdtest.platform.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResetPasswordRequest(
        @NotBlank(message = "newPassword is required")
        @Size(min = 6, max = 64, message = "newPassword length must be 6-64")
        String newPassword
) {
}