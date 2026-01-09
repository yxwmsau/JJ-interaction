"""
RealityLink Server Configuration
端云协同架构 - 云端配置

技术栈版本: 2025-2026 最新进展
- 单图转3D: Apple SHARP (<1s) / LGM (5s)
- 端侧VLM: FastVLM (85x faster) / MiniCPM-V
- 深度估计: Depth Anything 3 (+23.6%) / DA V2
- GUI Agent: Mobile-Agent-v3 / AutoGLM
"""
from pydantic_settings import BaseSettings
from functools import lru_cache
from typing import Optional, Literal
import os


class Settings(BaseSettings):
    """Application settings with environment variable support."""

    # Server
    app_name: str = "RealityLink Server"
    debug: bool = True
    host: str = "0.0.0.0"
    port: int = 8000

    # Model Paths (使用项目根目录的绝对路径)
    model_base_path: str = "/Users/boannn/codes/3d_ar_agent/models"

    # ==================== Background Removal ====================
    # BiRefNet: 支持2048x2048高分辨率 (已下载测试通过)
    # RMBG-2.0: 需要HuggingFace授权
    birefnet_model: str = "/Users/boannn/codes/3d_ar_agent/models/birefnet"
    rmbg_model: str = "briaai/RMBG-2.0"  # 需授权
    background_removal_engine: Literal["birefnet", "rmbg"] = "birefnet"

    # ==================== 3D Reconstruction ====================
    # LGM方案: Zero123++ + LGM (~8s) (已下载,需GPU)
    # Apple SHARP: 待开源
    reconstruction_engine: Literal["lgm", "sharp"] = "lgm"

    # LGM (已下载)
    zero123_model: str = "/Users/boannn/codes/3d_ar_agent/models/zero123plus-v1.2"
    lgm_model: str = "/Users/boannn/codes/3d_ar_agent/models/lgm"

    # Apple SHARP (待开源)
    sharp_model: str = "apple/sharp"

    # ==================== Vision Language Model ====================
    # Qwen2-VL: 阿里开源VLM (已下载测试通过)
    # MiniCPM-V / FastVLM: 需授权
    vlm_engine: Literal["qwen2vl", "minicpm", "fastvlm"] = "qwen2vl"

    # Qwen2-VL (已下载)
    qwen2vl_model: str = "/Users/boannn/codes/3d_ar_agent/models/qwen2-vl-2b"

    # MiniCPM-V (需授权)
    minicpm_model: str = "openbmb/MiniCPM-V-2_6"

    # Apple FastVLM (待开源)
    fastvlm_model: str = "apple/FastVLM-1.5B"
    fastvlm_size: Literal["0.5B", "1.5B", "7B"] = "1.5B"

    # ==================== Depth Estimation ====================
    # Depth Anything: 单目深度估计 (已下载测试通过)
    depth_engine: Literal["da_small", "da3", "depth_pro"] = "da_small"

    # Depth Anything Small (已下载)
    depth_model: str = "/Users/boannn/codes/3d_ar_agent/models/depth-anything-small-hf"

    # Depth Anything V3 (待开源)
    depth_anything_3_model: str = "depth-anything/Depth-Anything-V3"

    # Apple Depth Pro (备选)
    depth_pro_model: str = "apple/depth-pro"

    # ==================== GUI Agent ====================
    # GLM-4V-9B: 智谱AI出品，支持GUI理解 (已下载)
    agent_engine: Literal["glm4v", "cogagent"] = "glm4v"

    # GLM-4V (已下载)
    glm4v_model: str = "/Users/boannn/codes/3d_ar_agent/models/glm-4v-9b"

    # CogAgent (备选)
    cogagent_model: str = "./models/cogagent"

    # Redis Cache
    redis_host: str = "localhost"
    redis_port: int = 6379
    redis_db: int = 0

    # GPU Settings
    device: str = "mps"  # cuda / cpu / mps (Mac使用mps)
    gpu_memory_fraction: float = 0.9

    # 3D Generation Settings
    gaussian_num_points: int = 100000  # 高斯球数量
    gaussian_output_format: str = "ply"  # ply / splat

    # Performance
    max_concurrent_requests: int = 4
    request_timeout: int = 60

    class Config:
        env_file = ".env"
        env_file_encoding = "utf-8"


@lru_cache()
def get_settings() -> Settings:
    """Get cached settings instance."""
    return Settings()


# Export settings instance
settings = get_settings()
