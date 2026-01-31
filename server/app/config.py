"""
RealityLink Server Configuration
端云协同架构 - 云端配置

技术栈版本: 2025-2026 最新进展
- 单图转3D: Apple SHARP (<1s) / LGM (5s)
- 端侧VLM: FastVLM (85x faster) / MiniCPM-V
- 深度估计: Depth Anything 3 (+23.6%) / DA V2
- GUI Agent: Mobile-Agent-v3 / AutoGLM
"""
from pydantic_settings import BaseSettings, SettingsConfigDict
from pydantic import Field, field_validator
from functools import lru_cache
from typing import Optional, Literal
from pathlib import Path
import os


def _repo_root() -> Path:
    # server/app/config.py -> server/app -> server -> repo
    return Path(__file__).resolve().parents[2]


def _resolve_repo_relative_path(raw: str) -> str:
    """Resolve a repo-relative path string to an absolute path.

    - If `raw` is already absolute, returns it (expanded).
    - If `raw` is relative, treats it as relative to repo root.

    Note: This should only be used for values that are intended to be filesystem paths.
    """

    v = os.path.expandvars(str(raw)).strip()
    if not v:
        return v

    p = Path(v).expanduser()
    if p.is_absolute():
        return str(p)

    return str((_repo_root() / p).resolve())


def _maybe_resolve_local_path_or_keep_id(raw: str) -> str:
    """For settings that may be a local path OR a HF repo id.

    If it looks like an existing local path (absolute or repo-relative), return its
    absolute resolved path; otherwise keep the original string (treat as repo id).
    """

    v = os.path.expandvars(str(raw)).strip()
    if not v:
        return v

    p = Path(v).expanduser()
    if p.is_absolute():
        return str(p) if p.exists() else v

    candidate = _repo_root() / p
    return str(candidate.resolve()) if candidate.exists() else v


def _default_device() -> str:
    try:
        import torch

        if torch.cuda.is_available():
            return "cuda"
        if hasattr(torch.backends, "mps") and torch.backends.mps.is_available():
            return "mps"
        return "cpu"
    except Exception:
        return "cpu"


_DEFAULT_MODEL_BASE = _repo_root() / "models"


class Settings(BaseSettings):
    """Application settings with environment variable support."""

    model_config = SettingsConfigDict(
        # Always prefer <repo>/server/.env so starting uvicorn from repo root still works.
        # Keep a fallback to ".env" for compatibility with existing setups.
        env_file=(str(_repo_root() / "server" / ".env"), ".env"),
        env_file_encoding="utf-8",
        # Allow fields like model_base_path / model_url without warnings.
        protected_namespaces=(),
        # Allow extra fields in .env (e.g. HF_HOME, HF_ENDPOINT) that are consumed by libraries directly
        extra="ignore",
    )

    # Server
    app_name: str = "RealityLink Server"
    debug: bool = True
    host: str = "0.0.0.0"
    port: int = 8000

    # ==================== External LLM API (Vision+Text) ====================
    # Use an OpenAI-compatible endpoint to avoid running local heavyweight VLM.
    # Example:
    #   LLM_BASE_URL=https://api.openai.com
    #   LLM_API_KEY=...
    #   LLM_MODEL=gpt-4o-mini
    llm_base_url: str = Field(default_factory=lambda: os.getenv("LLM_BASE_URL", ""))
    llm_api_key: str = Field(default_factory=lambda: os.getenv("LLM_API_KEY", ""))
    llm_model: str = Field(default_factory=lambda: os.getenv("LLM_MODEL", ""))
    llm_timeout_s: int = Field(default_factory=lambda: int(os.getenv("LLM_TIMEOUT_S", "60")))
    llm_supports_vision: bool = Field(
        default_factory=lambda: os.getenv("LLM_SUPPORTS_VISION", "true").lower() in {"1", "true", "yes"}
    )

    # ==================== Product Search Providers ====================
    # Selection: auto -> official -> serpapi -> demo
    # Values: auto | official | serpapi | demo
    product_search_provider: Literal["auto", "official", "serpapi", "demo"] = Field(
        default_factory=lambda: os.getenv("PRODUCT_SEARCH_PROVIDER", "auto").lower()
        if os.getenv("PRODUCT_SEARCH_PROVIDER")
        else "auto"
    )

    # Recommended for demos: SerpAPI (Google results with thumbnails)
    serpapi_api_key: str = Field(default_factory=lambda: os.getenv("SERPAPI_API_KEY", ""))
    product_search_timeout_s: int = Field(default_factory=lambda: int(os.getenv("PRODUCT_SEARCH_TIMEOUT_S", "20")))

    # ---- Taobao/Tmall (TOP + Taobaoke) ----
    # Gateway: https://gw.api.taobao.com/router/rest
    taobao_gateway_url: str = Field(
        default_factory=lambda: os.getenv("TAOBAO_GATEWAY_URL", "https://gw.api.taobao.com/router/rest")
    )
    taobao_app_key: str = Field(default_factory=lambda: os.getenv("TAOBAO_APP_KEY", ""))
    taobao_app_secret: str = Field(default_factory=lambda: os.getenv("TAOBAO_APP_SECRET", ""))
    # Taobaoke requires an adzone_id to generate promotion/click URLs.
    taobao_adzone_id: str = Field(default_factory=lambda: os.getenv("TAOBAO_ADZONE_ID", ""))

    # ---- JD (JOS / Union Open Platform) ----
    # Gateway (common): https://api.jd.com/routerjson
    jd_gateway_url: str = Field(default_factory=lambda: os.getenv("JD_GATEWAY_URL", "https://api.jd.com/routerjson"))
    jd_app_key: str = Field(default_factory=lambda: os.getenv("JD_APP_KEY", ""))
    jd_app_secret: str = Field(default_factory=lambda: os.getenv("JD_APP_SECRET", ""))
    jd_access_token: str = Field(default_factory=lambda: os.getenv("JD_ACCESS_TOKEN", ""))
    # Optional but commonly required depending on the specific Union API permission.
    jd_site_id: str = Field(default_factory=lambda: os.getenv("JD_SITE_ID", ""))
    jd_position_id: str = Field(default_factory=lambda: os.getenv("JD_POSITION_ID", ""))

    # ==================== Artifacts for Downstream Modules ====================
    # Default is <repo>/outputs (already gitignored)
    artifact_base_dir: str = Field(
        default_factory=lambda: os.getenv(
            "ARTIFACT_BASE_DIR",
            str(_repo_root() / "outputs"),
        )
    )

    # Model Paths (使用项目根目录的绝对路径)
    model_base_path: str = Field(default_factory=lambda: str(_DEFAULT_MODEL_BASE))

    # ==================== Background Removal ====================
    # BiRefNet: 支持2048x2048高分辨率 (已下载测试通过)
    # RMBG-2.0: 需要HuggingFace授权
    birefnet_model: str = Field(default_factory=lambda: str(_DEFAULT_MODEL_BASE / "birefnet"))
    # Prefer local download directory; you can override via env var RMBG_MODEL.
    rmbg_model: str = Field(default_factory=lambda: str(_DEFAULT_MODEL_BASE / "rmbg-2.0"))
    background_removal_engine: Literal["birefnet", "rmbg"] = "birefnet"

    # ==================== 3D Reconstruction ====================
    # LGM方案: Zero123++ + LGM (~8s) (已下载,需GPU)
    # Apple SHARP: 待开源
    reconstruction_engine: Literal["lgm", "sharp"] = "lgm"

    # LGM (已下载)
    zero123_model: str = Field(default_factory=lambda: str(_DEFAULT_MODEL_BASE / "zero123plus-v1.2"))

    # Zero123++ generation defaults (quality/perf trade-offs)
    # - steps: higher => better details, slower
    # - guidance_scale: higher => more faithful/consistent views, can oversharpen
    # - prompt: a light positive prompt helps the text encoder path in many SD-based pipelines
    zero123_num_inference_steps: int = 40
    zero123_guidance_scale: float = 4.0
    zero123_prompt: str = "high quality product photo"
    # Preprocess: crop using alpha bbox (for RMBG/BiRefNet outputs) and pad to square
    zero123_alpha_crop: bool = True
    zero123_alpha_threshold: int = 8
    zero123_crop_padding_ratio: float = 0.15
    # Final per-view size saved to disk / fed to LGM
    zero123_view_size: int = 256

    lgm_model: str = Field(default_factory=lambda: str(_DEFAULT_MODEL_BASE / "lgm"))

    # LGM-main 相关（用于在 server 侧调用 LGM 推理）
    lgm_root: str = Field(default_factory=lambda: str(_DEFAULT_MODEL_BASE / "lgm" / "LGM-main"))
    # LGM checkpoint（默认用我们跑通的 fp16_fixrot）
    lgm_checkpoint: str = Field(
        default_factory=lambda: str(
            _DEFAULT_MODEL_BASE / "lgm" / "LGM-main" / "pretrained" / "model_fp16_fixrot.safetensors"
        )
    )
    # 如果 server 环境没有装齐 LGM 依赖，可指定 LGM 专用 Python 解释器（例如 LGM-main/.conda/lgm/python.exe）
    lgm_python: Optional[str] = None
    # Zero123++ 默认 6 视角，但 LGM 默认吃 4 视角；这里配置选取哪些索引喂给 LGM
    # 例如："0,1,2,3" 或 "0,2,3,5"
    lgm_view_indices: str = "0,1,2,3"

    # Apple SHARP (待开源)
    sharp_model: str = "apple/sharp"

    # ==================== Vision Language Model ====================
    # Qwen2-VL: 阿里开源VLM (已下载测试通过)
    # MiniCPM-V / FastVLM: 需授权
    vlm_engine: Literal["qwen2vl", "minicpm", "fastvlm"] = "qwen2vl"

    # Qwen2-VL (已下载)
    qwen2vl_model: str = Field(default_factory=lambda: str(_DEFAULT_MODEL_BASE / "qwen2-vl-2b"))

    # MiniCPM-V (需授权)
    minicpm_model: str = Field(default_factory=lambda: str(_DEFAULT_MODEL_BASE / "minicpm-v-2.6"))

    # Apple FastVLM (待开源)
    fastvlm_model: str = "apple/FastVLM-1.5B"
    fastvlm_size: Literal["0.5B", "1.5B", "7B"] = "1.5B"

    # ==================== Depth Estimation ====================
    # Depth Anything: 单目深度估计 (已下载测试通过)
    depth_engine: Literal["da3", "da_small", "depth_pro"] = "da3"

    # Depth Anything V3 (preferred)
    depth_model: str = Field(default_factory=lambda: str(_DEFAULT_MODEL_BASE / "depth-anything-v3"))

    # Optional fallback (older downloads)
    depth_model_v2_small: str = Field(default_factory=lambda: str(_DEFAULT_MODEL_BASE / "depth-anything-v2-small"))

    # Repo id (for reference / download scripts)
    depth_anything_3_model: str = "depth-anything/Depth-Anything-V3"

    # Apple Depth Pro (备选)
    depth_pro_model: str = "apple/depth-pro"

    # ==================== GUI Agent ====================
    # GLM-4V-9B: 智谱AI出品，支持GUI理解 (已下载)
    agent_engine: Literal["autoglm", "glm4v", "cogagent"] = "autoglm"

    # AutoGLM-Phone-9B (planned)
    autoglm_model: str = Field(default_factory=lambda: str(_DEFAULT_MODEL_BASE / "autoglm-phone-9b"))

    # GLM-4V (已下载)
    glm4v_model: str = Field(default_factory=lambda: str(_DEFAULT_MODEL_BASE / "glm-4v-9b"))

    # CogAgent (备选)
    cogagent_model: str = "./models/cogagent"

    # Redis Cache
    redis_host: str = "localhost"
    redis_port: int = 6379
    redis_db: int = 0

    # GPU Settings
    device: str = Field(default_factory=_default_device)  # cuda / cpu / mps
    gpu_memory_fraction: float = 0.9

    # 3D Generation Settings
    gaussian_num_points: int = 100000  # 高斯球数量

    # -------------------- Path normalization --------------------
    @field_validator(
        "artifact_base_dir",
        "model_base_path",
        "birefnet_model",
        "rmbg_model",
        "lgm_model",
        "lgm_root",
        "lgm_checkpoint",
        mode="before",
    )
    @classmethod
    def _normalize_repo_relative_paths(cls, v):
        if v is None:
            return v
        if isinstance(v, str):
            return _resolve_repo_relative_path(v)
        return v

    @field_validator("zero123_model", mode="before")
    @classmethod
    def _normalize_zero123_model(cls, v):
        if v is None:
            return v
        if isinstance(v, str):
            # Support either:
            # - local path (absolute or repo-relative)
            # - HF repo id (e.g., sudo-ai/zero123plus-v1.2)
            return _maybe_resolve_local_path_or_keep_id(v)
        return v
    gaussian_output_format: str = "ply"  # ply / splat

    # Performance
    max_concurrent_requests: int = 4
    request_timeout: int = 60

    # (Pydantic v2 uses model_config above)


@lru_cache()
def get_settings() -> Settings:
    """Get cached settings instance."""
    return Settings()


# Export settings instance
settings = get_settings()
