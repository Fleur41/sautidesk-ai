from functools import lru_cache
from typing import Literal

from pydantic import SecretStr, field_validator, model_validator
from pydantic_settings import BaseSettings, SettingsConfigDict

DEV_JWT_SECRET = "dev-only-secret-change-me-dev-only-secret"


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", extra="ignore")

    environment: Literal["development", "test", "staging", "production"] = "development"
    log_level: str = "INFO"

    # The https:// address Twilio reaches us on. Webhook signatures are computed over it.
    public_base_url: str = "http://localhost:8000"
    cors_origins: str = "http://localhost:5173"

    database_url: str = "postgresql+asyncpg://sautidesk:sautidesk@localhost:5432/sautidesk"

    jwt_secret: SecretStr = SecretStr(DEV_JWT_SECRET)
    access_token_minutes: int = 30
    refresh_token_days: int = 30
    # Setting this turns on Firebase ID tokens alongside local email/password sign-in.
    firebase_project_id: str = ""
    local_auth_enabled: bool = True

    twilio_account_sid: str = ""
    twilio_auth_token: SecretStr = SecretStr("")
    twilio_validate_signatures: bool = True

    # "chat" is any OpenAI-style service. The defaults are a free local model run by Ollama.
    llm_provider: Literal["chat", "anthropic"] = "chat"
    llm_base_url: str = "http://localhost:11434/v1"
    llm_api_key: SecretStr = SecretStr("")
    llm_model: str = "sautidesk"
    llm_reasoning_effort: str = "none"  # Empty leaves it out, for services that reject it.

    # Used only when llm_provider is "anthropic".
    anthropic_api_key: SecretStr = SecretStr("")
    agent_model: str = "claude-opus-5-6"
    agent_effort: Literal["low", "medium", "high"] = "low"
    agent_turn_timeout_seconds: float = 25
    max_call_minutes: int = 15

    # Kiswahili goes through Google. If Twilio rejects these values the whole call fails, so
    # KISWAHILI_ENABLED=false is the quick way back to a working English line.
    kiswahili_enabled: bool = True
    kiswahili_voice: str = "sw-KE-Chirp3-HD-Kore"
    kiswahili_speech_model: str = "default"

    run_background_jobs: bool = True

    @field_validator("database_url")
    @classmethod
    def use_asyncpg(cls, value: str) -> str:
        for prefix in ("postgres://", "postgresql://"):
            if value.startswith(prefix):
                return "postgresql+asyncpg://" + value[len(prefix) :]
        return value

    @field_validator("public_base_url")
    @classmethod
    def strip_slash(cls, value: str) -> str:
        return value.rstrip("/")

    @model_validator(mode="after")
    def refuse_unsafe_deployments(self) -> "Settings":
        if self.environment in ("staging", "production"):
            secret = self.jwt_secret.get_secret_value()
            if secret == DEV_JWT_SECRET or len(secret) < 32:
                raise ValueError("JWT_SECRET must be a unique value of at least 32 characters")
            if not self.twilio_validate_signatures:
                raise ValueError("TWILIO_VALIDATE_SIGNATURES cannot be disabled when deployed")
            if not self.public_base_url.startswith("https://"):
                raise ValueError("PUBLIC_BASE_URL must be https:// when deployed")
        return self

    @property
    def websocket_base_url(self) -> str:
        return self.public_base_url.replace("https://", "wss://").replace("http://", "ws://")

    @property
    def cors_origin_list(self) -> list[str]:
        return [o.strip() for o in self.cors_origins.split(",") if o.strip()]


@lru_cache
def get_settings() -> Settings:
    return Settings()
