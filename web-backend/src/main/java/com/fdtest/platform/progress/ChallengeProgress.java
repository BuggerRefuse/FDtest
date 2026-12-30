package com.fdtest.platform.progress;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.LocalDateTime;

@Entity
@Table(name = "challenge_progress",
        uniqueConstraints = @UniqueConstraint(name = "uk_challenge_progress_user_scene",
                columnNames = {"user_id", "scene_id"}))
public class ChallengeProgress {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "scene_id", nullable = false, length = 64)
    private String sceneId;

    @Column(name = "instance_id", length = 128)
    private String instanceId;

    @Column(nullable = false)
    private boolean solved = false;

    @Column(nullable = false)
    private int attempts = 0;

    @Column(nullable = false, columnDefinition = "INT NOT NULL DEFAULT 100")
    private int score = 100;

    @Column(name = "agent_completed", nullable = false,
            columnDefinition = "TINYINT(1) NOT NULL DEFAULT 0")
    private boolean agentCompleted = false;

    @Column(name = "agent_penalty", nullable = false,
            columnDefinition = "INT NOT NULL DEFAULT 0")
    private int agentPenalty = 0;

    @Column(name = "time_spent_seconds", nullable = false,
            columnDefinition = "BIGINT NOT NULL DEFAULT 0")
    private long timeSpentSeconds = 0;

    @Column(name = "first_solved_at")
    private LocalDateTime firstSolvedAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    public void onCreate() {
        if (this.updatedAt == null) {
            this.updatedAt = LocalDateTime.now();
        }
    }

    @PreUpdate
    public void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getSceneId() {
        return sceneId;
    }

    public void setSceneId(String sceneId) {
        this.sceneId = sceneId;
    }

    public String getInstanceId() {
        return instanceId;
    }

    public void setInstanceId(String instanceId) {
        this.instanceId = instanceId;
    }

    public boolean isSolved() {
        return solved;
    }

    public void setSolved(boolean solved) {
        this.solved = solved;
    }

    public int getAttempts() {
        return attempts;
    }

    public void setAttempts(int attempts) {
        this.attempts = attempts;
    }

    public int getScore() {
        return score;
    }

    public void setScore(int score) {
        this.score = score;
    }

    public boolean isAgentCompleted() {
        return agentCompleted;
    }

    public void setAgentCompleted(boolean agentCompleted) {
        this.agentCompleted = agentCompleted;
    }

    public int getAgentPenalty() {
        return agentPenalty;
    }

    public void setAgentPenalty(int agentPenalty) {
        this.agentPenalty = agentPenalty;
    }

    public long getTimeSpentSeconds() {
        return timeSpentSeconds;
    }

    public void setTimeSpentSeconds(long timeSpentSeconds) {
        this.timeSpentSeconds = timeSpentSeconds;
    }

    public LocalDateTime getFirstSolvedAt() {
        return firstSolvedAt;
    }

    public void setFirstSolvedAt(LocalDateTime firstSolvedAt) {
        this.firstSolvedAt = firstSolvedAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}