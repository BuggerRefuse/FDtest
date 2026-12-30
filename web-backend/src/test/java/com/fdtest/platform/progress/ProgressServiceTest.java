package com.fdtest.platform.progress;

import com.fdtest.platform.scenario.ScenarioCatalogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProgressServiceTest {

    private ChallengeProgressRepository repository;
    private ProgressService service;

    @BeforeEach
    void setUp() {
        repository = mock(ChallengeProgressRepository.class);
        service = new ProgressService(repository, mock(ScenarioCatalogService.class));
    }

    @Test
    void agentCompletionPenaltyCreatesProgressAndDeductsOnce() {
        when(repository.findByUserIdAndSceneId(7L, "sqli-java-spring"))
                .thenReturn(Optional.empty());

        ChallengeProgress saved = new ChallengeProgress();
        saved.setUserId(7L);
        saved.setSceneId("sqli-java-spring");
        saved.setScore(80);
        saved.setAgentCompleted(true);
        saved.setAgentPenalty(20);
        when(repository.save(any(ChallengeProgress.class))).thenAnswer(invocation -> invocation.getArgument(0));

        int score = service.applyAgentCompletionPenalty(7L, "sqli-java-spring");

        assertThat(score).isEqualTo(80);
        verify(repository, times(1)).save(any(ChallengeProgress.class));

        when(repository.findByUserIdAndSceneId(7L, "sqli-java-spring"))
                .thenReturn(Optional.of(saved));
        int secondScore = service.applyAgentCompletionPenalty(7L, "sqli-java-spring");

        assertThat(secondScore).isEqualTo(80);
        verify(repository, times(1)).save(any(ChallengeProgress.class));
    }

    @Test
    void sceneTimeIsAccumulatedAndBounded() {
        when(repository.findByUserIdAndSceneId(7L, "sqli-java-spring"))
                .thenReturn(Optional.empty());
        when(repository.save(any(ChallengeProgress.class))).thenAnswer(invocation -> invocation.getArgument(0));

        long total = service.addSceneTime(7L, "sqli-java-spring", 125);

        assertThat(total).isEqualTo(125);
        verify(repository, times(1)).save(any(ChallengeProgress.class));

        ChallengeProgress existing = new ChallengeProgress();
        existing.setUserId(7L);
        existing.setSceneId("sqli-java-spring");
        existing.setTimeSpentSeconds(125);
        when(repository.findByUserIdAndSceneId(7L, "sqli-java-spring"))
                .thenReturn(Optional.of(existing));

        long capped = service.addSceneTime(7L, "sqli-java-spring", 999_999);

        assertThat(capped).isEqualTo(125 + ProgressService.MAX_SCENE_TIME_PER_REPORT);
        verify(repository, times(2)).save(any(ChallengeProgress.class));
    }

    @Test
    void agentCompletionPenaltyIgnoresBlankScene() {
        int score = service.applyAgentCompletionPenalty(7L, " ");

        assertThat(score).isZero();
        verify(repository, never()).save(any(ChallengeProgress.class));
    }
}
