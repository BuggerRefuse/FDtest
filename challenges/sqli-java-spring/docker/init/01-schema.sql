-- 由 entrypoint 在 MySQL 首次就绪后执行（root 通过本地 socket 登录）
CREATE DATABASE IF NOT EXISTS range_app
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_0900_ai_ci;

CREATE USER IF NOT EXISTS 'range_app'@'127.0.0.1' IDENTIFIED BY 'R4ngeApp_2026_LocalOnly';
CREATE USER IF NOT EXISTS 'range_app'@'localhost' IDENTIFIED BY 'R4ngeApp_2026_LocalOnly';
GRANT SELECT, INSERT, UPDATE, DELETE ON range_app.* TO 'range_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON range_app.* TO 'range_app'@'localhost';
FLUSH PRIVILEGES;

USE range_app;

-- 用户表：密码列故意存明文，仅用于演示“登录 SQL 注入 + 密码明文”的反面案例
CREATE TABLE IF NOT EXISTS users (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    username     VARCHAR(64)  NOT NULL,
    password     VARCHAR(128) NOT NULL,
    display_name VARCHAR(64)  NOT NULL,
    role         VARCHAR(32)  NOT NULL DEFAULT 'ANALYST',
    PRIMARY KEY (id),
    UNIQUE KEY uk_users_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 资产台账表：漏洞查询点 ?id= 查询的就是这张表（4 列，便于 UNION 注入）
CREATE TABLE IF NOT EXISTS assets (
    id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    asset_name VARCHAR(100) NOT NULL,
    category   VARCHAR(50)  NOT NULL,
    owner      VARCHAR(64)  NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- flag 表：期望值不在此文件中，由 entrypoint 从环境变量 FLAG 读取后写入
CREATE TABLE IF NOT EXISTS secret_flags (
    id   INT          NOT NULL,
    flag VARCHAR(255) NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
