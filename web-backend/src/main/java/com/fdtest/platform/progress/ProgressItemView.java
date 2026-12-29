package com.fdtest.platform.progress;

import java.time.LocalDateTime;

public record ProgressItemView(String sceneId, boolean solved, int attempts,
                               String instanceId, LocalDateTime firstSolvedAt,
                               LocalDateTime updatedAt) {
}