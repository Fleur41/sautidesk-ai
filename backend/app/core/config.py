import json
from functools import lru_cache
from typing import Literal
from urllib.parse import parse_qsl, urlencode, urlsplit

from pydantic import AliasChoices, Field, SecretStr, field_validator, model_validator
from pydantic_settings import BaseSettings, SettingsConfigDict

DEV_JWT_SECRET = "dev-only-secret-change-me-dev-only-secret"


class Settings(BaseSettings):
    # Errors must not print the settings: they would put keys in the log.
    model_config = SettingsConfigDict(
        env_file=".env", extra="ignore", hide_input_in_errors=True, populate_by_name=True
    )

    environment: Literal["development", "test", "staging", "production"] = "development"
    log_level: str = "INFO"

    # The https:// address Twilio reaches us on. Webhook signatures are computed over it.
    # Render sets RENDER_EXTERNAL_URL by itself.
    public_base_url: str = Field(
        "http://localhost:8000",
        validation_alias=AliasChoices("PUBLIC_BASE_URL", "RENDER_EXTERNAL_URL"),
    )
    # The built web dashboard, served from the same address as the API. Empty serves only the API.
    web_dir: str = ""
    # The header in which a trusted proxy puts the visitor's address, for the sign-in limit.
    # Leave it empty without such a proxy: visitors could make addresses up.
    client_ip_header: str = ""
    cors_origins: str = "http://localhost:5173"

    database_url: str = "postgresql+asyncpg://sautidesk:sautidesk@localhost:5432/sautidesk"

    jwt_secret: SecretStr = SecretStr(DEV_JWT_SECRET)
    access_token_minutes: int = 30
    refresh_token_days: int = 30
    # Setting this turns on Firebase ID tokens alongside local email/password sign-in.
    firebase_project_id: str = ""
    local_auth_enabled: bool = True

    # Turns on push notifications: the text of the service account's key file from Firebase.
    firebase_service_account: SecretStr = SecretStr("")

    # Both are needed to email password reset links. The sender must be verified at Brevo.
    brevo_api_key: SecretStr = SecretStr("")
    email_from: str = ""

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
    # Erases what was said on calls older than this. 0 keeps it until someone deletes the call.
    transcript_retention_days: int = Field(0, ge=0)

    @field_validator("database_url")
    @classmethod
    def use_asyncpg(cls, value: str) -> str:
        """Accept the address as hosting services show it, which is written for other drivers."""
        for prefix in ("postgres://", "postgresql://"):
            if value.startswith(prefix):
                value = "postgresql+asyncpg://" + value[len(prefix) :]
        address, _, query = value.partition("?")
        options = dict(parse_qsl(query, keep_blank_values=True))
        options.pop("channel_binding", None)
        if "sslmode" in options:
            options["ssl"] = options.pop("sslmode")
        if (urlsplit(address).hostname or "").endswith(".neon.tech"):
            # Neon's pooler breaks prepared statements, and this server keeps its own pool.
            user, at, host = address.rpartition("@")
            address = user + at + host.replace("-pooler.", ".", 1)
        return f"{address}?{urlencode(options)}" if options else address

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
            if self.model_problem:
                raise ValueError(self.model_problem)
        return self

    @property
    def model_problem(self) -> str | None:
        """Why the agent could not answer a call with these settings, if it is plain to see."""
        if self.llm_provider == "anthropic":
            key, name = self.anthropic_api_key, "ANTHROPIC_API_KEY"
        else:
            key, name = self.llm_api_key, "LLM_API_KEY"
            if not self.llm_model:
                return "LLM_MODEL is empty"
            local = ("localhost", "127.0.0.1", "host.docker.internal")
            if urlsplit(self.llm_base_url).hostname in local:
                return None
        value = key.get_secret_value()
        if not value or value.startswith("your_"):
            return f"{name} is not set to a real key"
        return None

    @property
    def can_send_email(self) -> bool:
        return bool(self.brevo_api_key.get_secret_value() and self.email_from)

    @property
    def service_account(self) -> dict | None:
        """The key that lets the server send push notifications, if it is set and complete."""
        try:
            account = json.loads(self.firebase_service_account.get_secret_value())
        except ValueError:
            return None
        needed = ("project_id", "client_email", "private_key")
        return account if isinstance(account, dict) and all(map(account.get, needed)) else None

    @property
    def dashboard_url(self) -> str:
        """Where people open the web dashboard, for links in emails."""
        if self.web_dir or not self.cors_origin_list:
            return self.public_base_url
        return self.cors_origin_list[0].rstrip("/")

    @property
    def websocket_base_url(self) -> str:
        return self.public_base_url.replace("https://", "wss://").replace("http://", "ws://")

    @property
    def cors_origin_list(self) -> list[str]:
        return [o.strip() for o in self.cors_origins.split(",") if o.strip()]


@lru_cache
def get_settings() -> Settings:
    return Settings()
