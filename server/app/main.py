"""
RealityLink Cloud Server - Main Application Entry
基于检索增强与端侧3D重构的下一代混合现实导购智能体

Architecture:
- Phase 1: Intent Perception & Retrieval (意图感知与多模态检索)
- Phase 2: Instant 3D Reconstruction (瞬时3D重构)
- Phase 3: AR Compositing & Rendering (虚实融合与渲染) - 端侧
- Phase 4: Agentic Execution (代理执行)
"""
from contextlib import asynccontextmanager
from fastapi import FastAPI
from fastapi import Response
from fastapi.middleware.cors import CORSMiddleware
from fastapi.staticfiles import StaticFiles
from pathlib import Path
from loguru import logger
import sys

from app.config import settings
from app.routers import retrieval, reconstruction, agent, health, asr, auth, history
from app.services.user_store import get_user_store


# Configure logging
logger.remove()
logger.add(
    sys.stdout,
    format="<green>{time:YYYY-MM-DD HH:mm:ss}</green> | <level>{level: <8}</level> | <cyan>{name}</cyan>:<cyan>{function}</cyan>:<cyan>{line}</cyan> - <level>{message}</level>",
    level="DEBUG" if settings.debug else "INFO",
)


@asynccontextmanager
async def lifespan(app: FastAPI):
    """Application lifespan manager for startup/shutdown events."""
    # Startup
    logger.info("=" * 60)
    logger.info(f"Starting {settings.app_name}")
    logger.info(f"Device: {settings.device}")
    logger.info("=" * 60)

    # Initialize model services (lazy loading)
    logger.info("Initializing services...")
    get_user_store().init_db()
    logger.info("User database initialized")

    yield

    # Shutdown
    logger.info("Shutting down services...")
    logger.info(f"{settings.app_name} stopped")


# Create FastAPI application
app = FastAPI(
    title=settings.app_name,
    description="""
    RealityLink - 混合现实导购智能体云端服务

    ## 核心功能模块

    ### Phase 1: 意图感知与多模态检索
    - `/api/v1/retrieval/analyze` - VLM环境分析
    - `/api/v1/retrieval/search` - 商品检索

    ### Phase 2: 瞬时3D重构
    - `/api/v1/reconstruction/remove-background` - 智能去背 (BiRefNet ✅)
    - `/api/v1/reconstruction/generate-multiview` - 多视角生成 (Zero123++ ✅)
    - `/api/v1/reconstruction/pipeline` - 完整3D重构流水线 (BiRefNet → Zero123++ → LGM ✅)

    ### Phase 4: 代理执行
    - `/api/v1/agent/execute` - 代理执行 (⚠️部分能力为占位)

    ## 技术栈
    - Qwen2-VL: 视觉语言模型 (VLM)
    - BiRefNet: 背景移除
    - Zero123++ v1.2: 多视角生成
    - LGM: 3D高斯模型生成
    - Open-AutoGLM: GUI自动化代理
    """,
    version="0.1.0",
    lifespan=lifespan,
)

# CORS middleware for mobile client
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

# Register routers
app.include_router(health.router, prefix="/api/v1", tags=["Health"])
app.include_router(retrieval.router, prefix="/api/v1/retrieval", tags=["Phase 1: Retrieval"])
app.include_router(reconstruction.router, prefix="/api/v1/reconstruction", tags=["Phase 2: 3D Reconstruction"])
app.include_router(agent.router, prefix="/api/v1/agent", tags=["Phase 4: Agent"])
app.include_router(asr.router, prefix="/api/v1/asr", tags=["ASR: 语音转文字"])
app.include_router(auth.router, prefix="/api/v1/auth", tags=["Auth: 用户认证"])
app.include_router(history.router, prefix="/api/v1/history", tags=["History: 历史记录"])

# Mount outputs for static access (e.g. for AR models)
outputs_dir = Path(settings.model_base_path) / "outputs"
outputs_dir.mkdir(parents=True, exist_ok=True)
app.mount("/outputs", StaticFiles(directory=str(outputs_dir)), name="outputs")


@app.get("/favicon.ico", include_in_schema=False)
async def favicon():
    # Browsers request this automatically; return 204 to avoid noisy 404 logs.
    return Response(status_code=204)


@app.get("/")
async def root():
    """Root endpoint with API information."""
    return {
        "name": settings.app_name,
        "version": "0.1.0",
        "status": "running",
        "docs": "/docs",
        "phases": {
            "phase1": "Intent Perception & Retrieval",
            "phase2": "Instant 3D Reconstruction",
            "phase3": "AR Compositing (Mobile)",
            "phase4": "Agentic Execution",
        },
    }


if __name__ == "__main__":
    import uvicorn

    uvicorn.run(
        "app.main:app",
        host=settings.host,
        port=settings.port,
        reload=settings.debug,
    )
