from __future__ import annotations

from typing import Any, Optional

from loguru import logger

from app.services.llm_client import get_llm_client
from app.services.product_search import get_product_search_service
from app.services.artifact_writer import get_artifact_writer


async def run_phase1_recommendation(
    *,
    scene_image_bytes: bytes,
    voice_command: str,
    candidate_limit: int = 5,
) -> dict[str, Any]:
    """Phase 1: intent understanding -> product search -> normalized candidates -> artifacts.

    Returns a dict that can be placed into `structured_query` without changing router schema.
    """

    llm = get_llm_client()

    # 1) Use LLM to interpret intent and produce a concise search query.
    intent: dict[str, Any] = {}
    search_query = voice_command

    if llm.enabled():
        prompt = (
            "你是一个室内导购助手。给定一张房间/摆放位置照片和用户需求，输出严格 JSON。\n"
            "任务：\n"
            "1) 判断用户应该买什么品类的商品（category）。\n"
            "2) 给出可用于电商搜索的中文关键词（search_query），尽量包含风格/颜色/材质/尺寸约束。\n"
            "3) 给出用于过滤的结构化字段（filters），例如 style/color/material/price_range/size_hints。\n"
            "只输出 JSON，不要解释。JSON schema：\n"
            "{\n"
            "  \"category\": \"floor_lamp/sofa/table/...\",\n"
            "  \"search_query\": \"...\",\n"
            "  \"filters\": {\n"
            "     \"style\": \"...\",\n"
            "     \"color\": [\"...\"],\n"
            "     \"material\": [\"...\"],\n"
            "     \"price_range_cny\": [min,max],\n"
            "     \"size_hints\": {\"width_cm\": null, \"height_cm\": null, \"depth_cm\": null}\n"
            "  },\n"
            "  \"reasoning_brief\": \"...\"\n"
            "}\n"
            f"用户需求：{voice_command}"
        )

        try:
            intent = await llm.chat_json(prompt=prompt, image_bytes=(scene_image_bytes or None))
            search_query = (intent.get("search_query") or voice_command).strip()
        except Exception as e:
            logger.warning(f"LLM intent analysis failed; fallback to raw query: {e}")
            intent = {}
            search_query = voice_command

    # 2) Amazon product search with Rainforest detail enrichment.
    searcher = get_product_search_service()
    candidates = await searcher.search(search_query, limit=candidate_limit)

    # 2.5) Dimension extraction (方案A)：从商品标题/文本里抽取尺寸
    # We do a single batched LLM call to avoid N calls.
    if llm.enabled() and candidates:
        titles = [c.title for c in candidates[:candidate_limit]]
        dim_prompt = (
            "你是电商商品信息抽取助手。根据商品标题，尽量推断尺寸(单位cm)。\n"
            "只输出 JSON，不要解释。\n"
            "输入：titles 数组。输出：dims 数组，与 titles 同长度。\n"
            "每个 dims[i] 的 schema：\n"
            "{\n"
            "  \"width_cm\": number|null,\n"
            "  \"height_cm\": number|null,\n"
            "  \"depth_cm\": number|null,\n"
            "  \"confidence\": number,\n"
            "  \"source\": \"llm:title\"\n"
            "}\n"
            f"titles={titles}"
        )
        try:
            dim_json = await llm.chat_json(prompt=dim_prompt, image_bytes=None, max_tokens=500, temperature=0.0)
            dims = dim_json.get("dims") if isinstance(dim_json, dict) else None
            if isinstance(dims, list) and len(dims) == len(titles):
                for idx, d in enumerate(dims):
                    if not isinstance(d, dict):
                        continue
                    c = candidates[idx]
                    # Only fill missing fields to preserve any heuristic/provider-extracted values.
                    if c.width_cm is None and d.get("width_cm") is not None:
                        c.width_cm = d.get("width_cm")
                    if c.height_cm is None and d.get("height_cm") is not None:
                        c.height_cm = d.get("height_cm")
                    if c.depth_cm is None and d.get("depth_cm") is not None:
                        c.depth_cm = d.get("depth_cm")
                    if c.dimension_source in (None, "demo"):
                        c.dimension_source = d.get("source") or "llm:title"
                    if c.dimension_confidence in (None, 0.0):
                        c.dimension_confidence = d.get("confidence")
        except Exception as e:
            logger.debug(f"LLM dimension extraction skipped/failed: {e}")

    # 3) Normalize output shape for downstream modules
    normalized: list[dict[str, Any]] = []
    for c in candidates[:candidate_limit]:
        normalized.append(
            {
                "title": c.title,
                "platform": c.platform,
                "product_url": c.product_url,
                "image_url": c.image_url,
                "price_cny": c.price_cny,
                "dimensions": {
                    "width_cm": c.width_cm,
                    "height_cm": c.height_cm,
                    "depth_cm": c.depth_cm,
                    "source": c.dimension_source,
                    "confidence": c.dimension_confidence,
                },
            }
        )

    analysis = {
        "intent": intent,
        "search_query": search_query,
    }

    # 4) Write artifacts for next modules
    writer = get_artifact_writer()
    artifact_info = await writer.write_phase1(
        scene_image_bytes=scene_image_bytes,
        voice_command=voice_command,
        analysis=analysis,
        candidates=normalized,
    )

    return {
        "category": intent.get("category"),
        "search_query": search_query,
        "filters": intent.get("filters", {}),
        "reasoning_brief": intent.get("reasoning_brief"),
        "candidates": normalized,
        "artifact": artifact_info,
    }
