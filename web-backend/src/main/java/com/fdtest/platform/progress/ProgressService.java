package com.fdtest.platform.progress;

import com.fdtest.platform.scenario.ScenarioCatalogService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class ProgressService {

    public static final int AGENT_COMPLETE_PENALTY = 20;
    public static final int MAX_SCENE_TIME_PER_REPORT = 4 * 3600;

    private final ChallengeProgressRepository repository;
    private final ScenarioCatalogService catalogService;

    public ProgressService(ChallengeProgressRepository repository, ScenarioCatalogService catalogService) {
        this.repository = repository;
        this.catalogService = catalogService;
    }

    @Transactional
    public boolean recordAttempt(Long userId, String sceneId, String instanceId, boolean passed) {
        ChallengeProgress progress = repository.findByUserIdAndSceneId(userId, sceneId)
                .orElseGet(() -> {
                    ChallengeProgress created = new ChallengeProgress();
                    created.setUserId(userId);
                    created.setSceneId(sceneId);
                    return created;
                });
        progress.setAttempts(progress.getAttempts() + 1);
        progress.setInstanceId(instanceId);
        if (passed) {
            progress.setSolved(true);
            if (progress.getFirstSolvedAt() == null) {
                progress.setFirstSolvedAt(LocalDateTime.now());
            }
        }
        repository.save(progress);
        return passed;
    }

    /**
     * 记录 AI 代完成并扣减该场景得分（同一用户同一场景只扣一次）。
     * 事件由 agent-service 通过 /internal/agent-events 上报，保证画像与进度两端闭环。
     */
    @Transactional
    public int applyAgentCompletionPenalty(Long userId, String sceneId) {
        if (userId == null || sceneId == null || sceneId.isBlank()) {
            return 0;
        }
        ChallengeProgress progress = repository.findByUserIdAndSceneId(userId, sceneId)
                .orElseGet(() -> {
                    ChallengeProgress created = new ChallengeProgress();
                    created.setUserId(userId);
                    created.setSceneId(sceneId);
                    return created;
                });
        if (!progress.isAgentCompleted()) {
            int baseScore = progress.getScore() > 0 ? progress.getScore() : 100;
            progress.setAgentCompleted(true);
            progress.setAgentPenalty(AGENT_COMPLETE_PENALTY);
            progress.setScore(Math.max(0, baseScore - AGENT_COMPLETE_PENALTY));
            repository.save(progress);
        }
        return progress.getScore();
    }

    /**
     * 累计用户在该场景页面的有效停留时长（由前端页面停留埋点上报，单次最多累计 4 小时）。
     */
    @Transactional
    public long addSceneTime(Long userId, String sceneId, int seconds) {
        if (userId == null || sceneId == null || sceneId.isBlank() || seconds <= 0) {
            return 0;
        }
        int boundedSeconds = Math.min(seconds, MAX_SCENE_TIME_PER_REPORT);
        ChallengeProgress progress = repository.findByUserIdAndSceneId(userId, sceneId)
                .orElseGet(() -> {
                    ChallengeProgress created = new ChallengeProgress();
                    created.setUserId(userId);
                    created.setSceneId(sceneId);
                    return created;
                });
        progress.setTimeSpentSeconds(progress.getTimeSpentSeconds() + boundedSeconds);
        repository.save(progress);
        return progress.getTimeSpentSeconds();
    }

    @Transactional(readOnly = true)
    public Set<String> solvedSceneIds(Long userId) {
        return repository.findByUserIdOrderByUpdatedAtDesc(userId).stream()
                .filter(ChallengeProgress::isSolved)
                .map(ChallengeProgress::getSceneId)
                .collect(Collectors.toSet());
    }

    @Transactional(readOnly = true)
    public ProgressSummaryView summary(Long userId) {
        List<ProgressItemView> items = repository.findByUserIdOrderByUpdatedAtDesc(userId).stream()
                .map(progress -> new ProgressItemView(
                        progress.getSceneId(), progress.isSolved(), progress.getAttempts(),
                        progress.getScore(), progress.isAgentCompleted(), progress.getAgentPenalty(),
                        progress.getTimeSpentSeconds(),
                        progress.getInstanceId(), progress.getFirstSolvedAt(), progress.getUpdatedAt()))
                .toList();
        long solvedCount = items.stream().filter(ProgressItemView::solved).count();
        return new ProgressSummaryView(solvedCount, catalogService.list().size(), items);
    }
}