"""algo-service 配置。

所有配置都可以通过环境变量、algo-service/.env 或仓库根目录 .env 覆盖，命名与
pydantic-settings 的“字段名大写”规则一致（例如 db_host -> DB_HOST）。
"""
from __future__ import annotations

from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict

# config.py 位于 FDtest/algo-service/app/config.py
# parents[0]=app  parents[1]=algo-service  parents[2]=FDtest
PROJECT_ROOT = Path(__file__).resolve().parents[2]


class Settings(BaseSettings):
    model_config = SettingsConfigDict(
        env_file=(".env", "../.env"), env_file_encoding="utf-8", extra="ignore"
    )

    algo_port: int = 8084

    # ---- MySQL：与 web-backend 共用 fdtest 库 ----
    db_host: str = "localhost"
    db_port: int = 3306
    db_name: str = "fdtest"
    db_user: str = "root"
    db_password: str = "123456Zzsnd"

    # ---- Redis：画像缓存 ----
    redis_url: str = "redis://localhost:6379/0"

    # ---- 学习数据来源 ----
    challenges_root: str = str(PROJECT_ROOT / "challenges")
    agent_events_file: str = str(PROJECT_ROOT / "agent-service" / "data" / "agent_events.jsonl")

    # ---- 大模型（OpenAI 兼容接口）----
    llm_base_url: str = "https://api.deepseek.com/v1"
    llm_api_key: str = ""
    llm_model: str = "deepseek-chat"
    llm_timeout: float = 20.0

    # ---- 画像缓存 ----
    profile_cache_ttl_seconds: int = 3600

    @property
    def challenges_dir(self) -> Path:
        path = Path(self.challenges_root)
        return path if path.is_absolute() else (PROJECT_ROOT / path).resolve()

    @property
    def events_file(self) -> Path:
        path = Path(self.agent_events_file)
        return path if path.is_absolute() else (PROJECT_ROOT / path).resolve()


settings = Settings()
