-- FDtest platform schema for MySQL 8 (reference for manual initialization).
-- The backend also creates/updates these tables automatically via JPA ddl-auto=update.

CREATE DATABASE IF NOT EXISTS fdtest DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE fdtest;

CREATE TABLE IF NOT EXISTS sys_user (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    username    VARCHAR(64)  NOT NULL,
    password    VARCHAR(100) NOT NULL,
    nickname    VARCHAR(64)  DEFAULT NULL,
    role        VARCHAR(20)  NOT NULL DEFAULT 'USER',
    enabled     TINYINT(1)   NOT NULL DEFAULT 1,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_sys_user_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS audit_log (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    user_id     BIGINT       DEFAULT NULL,
    username    VARCHAR(64)  DEFAULT NULL,
    action      VARCHAR(64)  NOT NULL,
    resource    VARCHAR(64)  DEFAULT NULL,
    method      VARCHAR(16)  DEFAULT NULL,
    path        VARCHAR(256) DEFAULT NULL,
    ip          VARCHAR(64)  DEFAULT NULL,
    success     TINYINT(1)   NOT NULL DEFAULT 1,
    status      INT          DEFAULT NULL,
    cost_ms     BIGINT       DEFAULT NULL,
    detail      VARCHAR(512) DEFAULT NULL,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_audit_log_created_at (created_at),
    KEY idx_audit_log_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS challenge_instance (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    instance_id  VARCHAR(128) NOT NULL,
    user_id      BIGINT       NOT NULL,
    username     VARCHAR(64)  DEFAULT NULL,
    scene_id     VARCHAR(64)  NOT NULL,
    status       VARCHAR(32)  NOT NULL,
    access_url   VARCHAR(512) DEFAULT NULL,
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at   DATETIME     DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_challenge_instance_instance_id (instance_id),
    KEY idx_challenge_instance_user_id (user_id),
    KEY idx_challenge_instance_scene_id (scene_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS challenge_progress (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    user_id         BIGINT       NOT NULL,
    scene_id        VARCHAR(64)  NOT NULL,
    instance_id     VARCHAR(128) DEFAULT NULL,
    solved          TINYINT(1)   NOT NULL DEFAULT 0,
    attempts        INT          NOT NULL DEFAULT 0,
    score           INT          NOT NULL DEFAULT 100,
    agent_completed TINYINT(1)   NOT NULL DEFAULT 0,
    agent_penalty   INT          NOT NULL DEFAULT 0,
    time_spent_seconds BIGINT    NOT NULL DEFAULT 0,
    first_solved_at DATETIME     DEFAULT NULL,
    updated_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_challenge_progress_user_scene (user_id, scene_id),
    KEY idx_challenge_progress_user_id (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
