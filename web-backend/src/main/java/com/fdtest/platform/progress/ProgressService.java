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
                        progress.getInstanceId(), progress.getFirstSolvedAt(), progress.getUpdatedAt()))
                .toList();
        long solvedCount = items.stream().filter(ProgressItemView::solved).count();
        return new ProgressSummaryView(solvedCount, catalogService.list().size(), items);
    }
}