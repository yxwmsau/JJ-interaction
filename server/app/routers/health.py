"""Health check router."""
from fastapi import APIRouter
from app.config import settings
from app.services.llm_client import get_llm_client

router = APIRouter()


@router.get("/health")
async def health_check():
    """Check server health status."""
    llm = get_llm_client()
    return {
        "status": "healthy",
        "service": settings.app_name,
        "device": settings.device,
        "llm_enabled": llm.enabled(),
        "product_search_provider": getattr(settings, "product_search_provider", "auto"),
    }


@router.get("/models/status")
async def models_status():
    """Check loaded models status."""
    return {
        # Implemented services
        "birefnet": {"model": settings.birefnet_model, "loaded": False},
        "qwen2vl": {"model": settings.qwen2vl_model, "loaded": False},

        # Present in config, but not wired end-to-end (yet)
        "rmbg": {"model": settings.rmbg_model, "loaded": False},
        "zero123": {"model": settings.zero123_model, "loaded": False},
        "lgm": {"model": settings.lgm_model, "loaded": False},
        "minicpm": {"model": settings.minicpm_model, "loaded": False},
    }
