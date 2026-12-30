-- 用户画像数据表（algo-service 启动时会自动执行同样的建表语句，本文件供文档/报告引用）
-- 库：fdtest（与 web-backend 共用）
CREATE TABLE IF NOT EXISTS user_profile (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    user_id      BIGINT       NOT NULL COMMENT '平台用户 ID（sys_user.id）',
    profile_json LONGTEXT     NOT NULL COMMENT '结构化画像 JSON（Pydantic 校验后的完整结果）',
    fingerprint  VARCHAR(64)  NOT NULL COMMENT '生成时的学习数据指纹，用于缓存失效判断',
    source       VARCHAR(16)  NOT NULL COMMENT 'llm 或 fallback',
    model        VARCHAR(64)  NULL     COMMENT '大模型名称或 rule-based-v1',
    generated_at DATETIME     NOT NULL COMMENT '画像生成时间',
    expires_at   DATETIME     NOT NULL COMMENT '缓存过期时间（TTL）',
    updated_at   DATETIME     NOT NULL COMMENT '最近写入时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_profile_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Redis 一级缓存键：algo:profile:{userId}（值为 profile JSON，TTL = PROFILE_CACHE_TTL_SECONDS）