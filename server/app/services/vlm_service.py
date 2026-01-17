"""VLM / Phase-1 Orchestration Service

Competition-oriented behavior:
- Prefer calling an external multimodal LLM API (image + text) when configured.
- Search e-commerce sources and produce 5 candidate products.
- Write artifacts to a fixed folder for downstream modules.

Router contract remains unchanged:
`analyze_environment()` returns a dict containing
  space_constraints, lighting_features, style_detected, structured_query
where `structured_query` is still a dict (we simply add more keys).
"""

from __future__ import annotations

from typing import Any, Dict, Optional

from loguru import logger

from app.services.phase1_orchestrator import run_phase1_recommendation


class VLMService:
    """Phase-1 orchestration service."""

    async def analyze_environment(
        self,
        image_bytes: bytes,
        voice_command: str,
    ) -> Dict[str, Any]:
        logger.info(f"Phase1 analyze+search: {voice_command}")

        # Minimal placeholders; can be upgraded later (e.g. room constraint extraction).
        space_constraints = {
            "max_width_cm": None,
            "max_height_cm": None,
            "placement": "unknown",
        }
        lighting_features = {
            "ambient_type": "unknown",
            "brightness": "unknown",
        }
        style_detected = "unknown"

        structured_query = await run_phase1_recommendation(
            scene_image_bytes=image_bytes,
            voice_command=voice_command,
            candidate_limit=5,
        )

        return {
            "space_constraints": space_constraints,
            "lighting_features": lighting_features,
            "style_detected": style_detected,
            "structured_query": structured_query,
        }

    async def rewrite_query(
        self,
        raw_query: str,
        context: Optional[Dict] = None,
    ) -> Dict[str, Any]:
        # Keep a simple fallback; can be upgraded to external LLM later.
        return {
            "keywords": [raw_query],
            "category": "unknown",
            "filters": context or {},
        }


_service: Optional[VLMService] = None


def get_vlm_service() -> VLMService:
    """获取VLM服务单例"""
    global _service
    if _service is None:
        _service = VLMService()
    return _service
