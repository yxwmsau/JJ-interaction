"""Health check router."""
from fastapi import APIRouter
from app.config import settings

router = APIRouter()


@router.get("/health")
async def health_check():
    """Check server health status."""
    return {
        "status": "healthy",
        "service": settings.app_name,
        "device": settings.device,
    }


@router.get("/models/status")
async def models_status():
    """Check loaded models status."""
    return {
        "rmbg": {"model": settings.rmbg_model, "loaded": False},
        "zero123": {"model": settings.zero123_model, "loaded": False},
        "lgm": {"model": settings.lgm_model, "loaded": False},
        "minicpm": {"model": settings.minicpm_model, "loaded": False},
    }
