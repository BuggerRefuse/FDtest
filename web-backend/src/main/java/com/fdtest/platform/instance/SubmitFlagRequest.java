package com.fdtest.platform.instance;

import jakarta.validation.constraints.NotBlank;

public record SubmitFlagRequest(@NotBlank(message = "instanceId is required") String instanceId,
                                @NotBlank(message = "flag is required") String flag) {
}