package com.fdtest.platform.progress;

import java.time.LocalDateTime;

public record ProgressItemView(String sceneId, boolean solved, int attempts,
                               int score, boolean agentCompleted, int agentPenalty,
                               long timeSpentSeconds, String instanceId,
                               LocalDateTime firstSolvedAt, LocalDateTime updatedAt) {
}