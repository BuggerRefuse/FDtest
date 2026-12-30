from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", env_file_encoding="utf-8", extra="ignore")

    agent_port: int = 8083

    llm_base_url: str = "https://api.deepseek.com/v1"
    llm_api_key: str = ""
    llm_model: str = "deepseek-chat"
    llm_timeout: float = 60.0

    web_backend_url: str = "http://localhost:8080"
    algo_service_url: str = "http://localhost:8084"
    redis_url: str = "redis://localhost:6379/0"
    internal_event_url: str = ""
    internal_token: str = "fdtest-internal-dev-token"

    # 分级提示阈值：调用 hint 次数 >= max_hint_level 时进入第 3 级（代完成）
    max_hint_level: int = 3


settings = Settings()
