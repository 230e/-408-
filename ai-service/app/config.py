import os
from pathlib import Path

from dotenv import load_dotenv

BASE_DIR = Path(__file__).resolve().parent.parent
load_dotenv(BASE_DIR / ".env")

# HuggingFace 国内镜像：fastembed 首次下载 bge-small-zh-v1.5 向量模型（约 90MB）
os.environ.setdefault("HF_ENDPOINT", os.getenv("HF_ENDPOINT", "https://hf-mirror.com"))


class Settings:
    """AI 服务配置：DeepSeek（OpenAI 兼容端点）+ 共享 JWT secret + MySQL/Redis。"""

    deepseek_api_key: str = os.getenv("DEEPSEEK_API_KEY", "").strip()
    deepseek_base_url: str = os.getenv("DEEPSEEK_BASE_URL", "https://api.deepseek.com").rstrip("/")
    deepseek_model: str = os.getenv("DEEPSEEK_MODEL", "deepseek-chat")

    jwt_secret: str = os.getenv("JWT_SECRET", "kymath-dev-secret-please-override-in-prod-0123456789")
    internal_token: str = os.getenv("INTERNAL_TOKEN", "kymath-internal-dev-token")
    # Java 业务服务地址：AI 回流唯一出口 POST /api/internal/agent/feedback
    app_base_url: str = os.getenv("APP_BASE_URL", "http://127.0.0.1:8081").rstrip("/")

    db_host: str = os.getenv("DB_HOST", "127.0.0.1")
    db_port: int = int(os.getenv("DB_PORT", "3306"))
    db_name: str = os.getenv("DB_NAME", "kymath")
    db_user: str = os.getenv("DB_USERNAME", "root")
    db_password: str = os.getenv("DB_PASSWORD", "root")

    redis_host: str = os.getenv("REDIS_HOST", "127.0.0.1")
    redis_port: int = int(os.getenv("REDIS_PORT", "6379"))

    quota_per_day: int = int(os.getenv("AI_QUOTA_PER_DAY", "30"))
    tau: float = float(os.getenv("AI_TAU", "0.45"))

    prompt_version: str = "v1.2.0"
    corpus_version: str = "v1.0"

    embed_model: str = os.getenv("EMBED_MODEL", "BAAI/bge-small-zh-v1.5")
    qdrant_path: str = str(BASE_DIR / "data" / "qdrant")
    files_dir: Path = BASE_DIR / "data" / "files"
    notes_dir: Path = BASE_DIR / "data" / "files" / "notes"
    corpus_meta_path: Path = BASE_DIR / "data" / "corpus_meta.json"

    # 评估门控阈值（设计 §3.6.19）
    eval_thresholds: dict = {
        "faithfulness": 0.85,
        "answerRelevancy": 0.80,
        "contextPrecision": 0.75,
    }


settings = Settings()
settings.notes_dir.mkdir(parents=True, exist_ok=True)
