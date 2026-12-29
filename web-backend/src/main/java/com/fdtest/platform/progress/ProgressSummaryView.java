package com.fdtest.platform.progress;

import java.util.List;

public record ProgressSummaryView(long solvedCount, int totalScenarios, List<ProgressItemView> items) {
}