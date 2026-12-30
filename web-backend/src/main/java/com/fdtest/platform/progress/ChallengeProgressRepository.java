package com.fdtest.platform.progress;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ChallengeProgressRepository extends JpaRepository<ChallengeProgress, Long> {

    Optional<ChallengeProgress> findByUserIdAndSceneId(Long userId, String sceneId);

    List<ChallengeProgress> findByUserIdOrderByUpdatedAtDesc(Long userId);

    long countByUserIdAndSolvedTrue(Long userId);

    long countBySolvedTrue();
}