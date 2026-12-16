import os
from pathlib import Path
from pydantic_settings import BaseSettings


class Settings(BaseSettings):
    ai_provider: str = "openai"
    ai_api_key: str = ""
    ai_api_url: str = "https://api.groq.com/openai/v1"
    ai_model: str = "openai/gpt-oss-120b"
    ai_internal_token: str = ""

    # Embeddings: "api" (por defecto, sin modelo en memoria) o "local" (fastembed, ~500 MB de RAM).
    embed_provider: str = "api"
    embed_api_url: str = "https://generativelanguage.googleapis.com/v1beta/openai"
    embed_api_key: str = ""
    embed_model: str = "gemini-embedding-001"
    embed_batch_size: int = 50

    class Config:
        env_file = os.environ.get("ENV_FILE", str(Path(__file__).resolve().parent.parent.parent.parent / ".env"))
        env_prefix = ""
        extra = "ignore"


settings = Settings()
