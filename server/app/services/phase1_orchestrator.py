from __future__ import annotations

import re
from typing import Any, Optional

from loguru import logger

from app.services.llm_client import get_llm_client
from app.services.product_search import get_product_search_service
from app.services.artifact_writer import get_artifact_writer


_EN_RE = re.compile(r"[A-Za-z]")


def _has_english(text: str) -> bool:
    return bool(_EN_RE.search(text or ""))


def _default_followups(category: str, voice_command: str) -> list[str]:
    c = (category or "").lower()
    v = (voice_command or "").lower()
    if "sofa" in c or "沙发" in v:
        return [
            "你是想替换现有沙发，还是新增一套沙发？",
            "你偏好的颜色和风格是什么？",
            "你的空间大概尺寸是多少（长宽高）？",
            "你更看重坐感舒适度、收纳功能还是外观？",
        ]
    return [
        "你希望放在房间的哪个位置？",
        "你偏好的风格和颜色是什么？",
        "你的预算范围大概是多少？",
        "是否有明确尺寸上限（宽/深/高）？",
    ]


def _normalize_intent_language(intent: dict[str, Any], voice_command: str) -> dict[str, Any]:
    if not isinstance(intent, dict):
        return {}

    out = dict(intent)
    category = str(out.get("category") or "")

    followups_raw = out.get("follow_up_questions")
    followups = []
    if isinstance(followups_raw, list):
        for q in followups_raw:
            if not isinstance(q, str):
                continue
            q = q.strip()
            if not q:
                continue
            if not _has_english(q):
                followups.append(q)
    if not followups:
        followups = _default_followups(category, voice_command)
    out["follow_up_questions"] = followups

    rb = out.get("reasoning_brief")
    if not isinstance(rb, str) or _has_english(rb):
        out["reasoning_brief"] = "已结合你的需求与空间场景给出候选商品，可继续补充风格、尺寸和预算以提升匹配度。"

    su = out.get("scene_understanding")
    if isinstance(su, dict):
        su2 = dict(su)
        scene_summary = su2.get("scene_summary")
        if not isinstance(scene_summary, str) or _has_english(scene_summary):
            su2["scene_summary"] = "已识别为客厅软装推荐场景，建议优先关注舒适度、尺寸匹配与风格统一。"
        user_goal = su2.get("user_goal")
        if not isinstance(user_goal, str) or _has_english(user_goal):
            su2["user_goal"] = "提升空间舒适度与整体观感"
        out["scene_understanding"] = su2

    return out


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
            "你是一个室内软装导购与空间理解助手。给定一张房间/摆放位置照片和用户需求，"
            "要结合图片和文本共同理解用户到底想改善什么，而不是只盯着图片中的明确指向物体。\n"
            "请特别处理这些情况：\n"
            "1) 用户没有明确说商品名，只描述效果，例如更温馨、显高级、补空、收纳更强。\n"
            "2) 用户同时给出图片语境和功能需求，例如这个角落太空、沙发区想更舒适。\n"
            "3) 用户会给语音口语化表达，存在省略、模糊、跳跃。\n"
            "输出严格 JSON，不要解释。\n"
            "重要约束：除 search_query 这个 Amazon 检索词可以是英文外，其他所有自然语言字段必须是中文，不能夹杂英文句子。\n"
            "任务：\n"
            "1) 判断最适合推荐的商品品类（category）。\n"
            "2) 给出适合 Amazon 检索的 search_query，优先输出可搜索的英文短语，也可混合尺寸/风格关键词。\n"
            "2.1) 同时给出 search_query_zh，要求是 search_query 的中文表达，用于前端展示。\n"
            "3) 生成结构化 filters，包含 style/color/material/price_range/size_hints/use_case。\n"
            "4) 输出 scene_understanding，描述空间类型、目标摆放区、现有家具、色彩、风格、光照、空间约束和用户真实目标。\n"
            "5) 如果用户需求仍然模糊，给出 follow_up_questions，但不要阻塞当前推荐。\n"
            "JSON schema：\n"
            "{\n"
            "  \"category\": \"floor_lamp/sofa/table/...\",\n"
            "  \"search_query\": \"amazon-searchable phrase\",\n"
            "  \"search_query_zh\": \"用于展示的中文检索词\",\n"
            "  \"filters\": {\n"
            "     \"style\": \"...\",\n"
            "     \"color\": [\"...\"],\n"
            "     \"material\": [\"...\"],\n"
            "     \"price_range_cny\": [min,max],\n"
            "     \"size_hints\": {\"width_cm\": null, \"height_cm\": null, \"depth_cm\": null},\n"
            "     \"use_case\": \"...\"\n"
            "  },\n"
            "  \"scene_understanding\": {\n"
            "     \"room_type\": \"living_room/bedroom/dining/...\",\n"
            "     \"target_zone\": \"corner/by sofa/window side/...\",\n"
            "     \"placement_type\": \"fill_empty_space/replace_existing/complete_a_set/add_function/...\",\n"
            "     \"existing_objects\": [\"...\"],\n"
            "     \"dominant_colors\": [\"...\"],\n"
            "     \"detected_style\": \"...\",\n"
            "     \"lighting\": {\n"
            "        \"brightness\": \"low/medium/high\",\n"
            "        \"temperature\": \"warm/neutral/cool/unknown\",\n"
            "        \"issues\": [\"...\"]\n"
            "     },\n"
            "     \"spatial_constraints\": {\n"
            "        \"max_width_cm\": null,\n"
            "        \"max_height_cm\": null,\n"
            "        \"max_depth_cm\": null,\n"
            "        \"placement\": \"...\",\n"
            "        \"clearance_notes\": \"...\"\n"
            "     },\n"
            "     \"user_goal\": \"...\",\n"
            "     \"scene_summary\": \"...\"\n"
            "  },\n"
            "  \"reasoning_brief\": \"...\",\n"
            "  \"follow_up_questions\": [\"...\"]\n"
            "}\n"
            f"用户需求：{voice_command}"
        )

        try:
            intent = await llm.chat_json(prompt=prompt, image_bytes=(scene_image_bytes or None))
            intent = _normalize_intent_language(intent, voice_command)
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

    scene_understanding = intent.get("scene_understanding", {}) if isinstance(intent, dict) else {}

    analysis = {
        "intent": intent,
        "search_query": search_query,
        "scene_understanding": scene_understanding,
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
        "search_query_zh": intent.get("search_query_zh") or search_query,
        "filters": intent.get("filters", {}),
        "reasoning_brief": intent.get("reasoning_brief"),
        "scene_understanding": scene_understanding,
        "follow_up_questions": intent.get("follow_up_questions", []),
        "candidates": normalized,
        "artifact": artifact_info,
    }
