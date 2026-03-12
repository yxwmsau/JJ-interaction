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

        structured_query = await run_phase1_recommendation(
            scene_image_bytes=image_bytes,
            voice_command=voice_command,
            candidate_limit=5,
        )

        scene_understanding = structured_query.get("scene_understanding", {}) if isinstance(structured_query, dict) else {}
        filters = structured_query.get("filters", {}) if isinstance(structured_query, dict) else {}
        spatial_constraints = scene_understanding.get("spatial_constraints", {}) if isinstance(scene_understanding, dict) else {}
        lighting = scene_understanding.get("lighting", {}) if isinstance(scene_understanding, dict) else {}

        size_hints = filters.get("size_hints", {}) if isinstance(filters, dict) else {}
        space_constraints = {
            "max_width_cm": spatial_constraints.get("max_width_cm") or size_hints.get("width_cm"),
            "max_height_cm": spatial_constraints.get("max_height_cm") or size_hints.get("height_cm"),
            "max_depth_cm": spatial_constraints.get("max_depth_cm") or size_hints.get("depth_cm"),
            "placement": spatial_constraints.get("placement") or scene_understanding.get("target_zone") or "unknown",
            "clearance_notes": spatial_constraints.get("clearance_notes"),
            "room_type": scene_understanding.get("room_type"),
            "user_goal": scene_understanding.get("user_goal"),
        }
        lighting_features = {
            "ambient_type": lighting.get("temperature") or "unknown",
            "brightness": lighting.get("brightness") or "unknown",
            "issues": lighting.get("issues", []),
        }
        style_detected = (
            scene_understanding.get("detected_style")
            or filters.get("style")
            or "unknown"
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
