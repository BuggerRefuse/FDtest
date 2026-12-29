package com.fdtest.platform.instance;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ChallengeInstanceRepository extends JpaRepository<ChallengeInstance, Long> {

    Optional<ChallengeInstance> findByInstanceId(String instanceId);

    List<ChallengeInstance> findByUserIdOrderByCreatedAtDesc(Long userId);
}