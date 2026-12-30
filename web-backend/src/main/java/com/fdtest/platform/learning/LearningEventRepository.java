package com.fdtest.platform.learning;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Collection;
import java.util.List;

public interface LearningEventRepository extends JpaRepository<LearningEvent, Long>, JpaSpecificationExecutor<LearningEvent> {

    boolean existsByEventId(String eventId);

    List<LearningEvent> findByUserIdAndSceneIdAndEventTypeInOrderByCreatedAtAsc(
            Long userId, String sceneId, Collection<String> eventTypes);

    List<LearningEvent> findByUserIdAndEventTypeInOrderByCreatedAtAsc(
            Long userId, Collection<String> eventTypes);
}
