"""
Phase 2: Instant 3D Reconstruction Router
瞬时3D重构

技术栈:
- BiRefNet: 智能去背
- Zero123++ v1.2: 多视角幻觉生成
- LGM: 3D高斯模型生成
"""
from fastapi import APIRouter, UploadFile, File, Form, HTTPException, Request
from fastapi.responses import FileResponse, StreamingResponse
from pydantic import BaseModel, ConfigDict
from typing import Optional, Dict, List
from loguru import logger
import io
import httpx
import json
import time
from pathlib import Path
from uuid import uuid4
import numpy as np
from PIL import Image
from itertools import permutations

from app.config import settings

router = APIRouter()


def _build_dimensions(width: Optional[str], height: Optional[str], length: Optional[str]) -> Dict[str, Optional[str]]:
    return {
        "width": width,
        "height": height,
        "length": length,
    }


def _build_phase3_extra() -> Dict[str, object]:
    return {
        "zero123_steps": settings.zero123_num_inference_steps,
        "zero123_guidance": settings.zero123_guidance_scale,
        "zero123_rounds": settings.zero123_num_rounds,
        "view_selector_enabled": settings.view_selector_enabled,
        "view_selector_num_output_views": settings.view_selector_num_output_views,
        "lgm_view_indices": settings.lgm_view_indices,
        "lgm_use_source_anchor": settings.lgm_use_source_anchor,
        "lgm_dynamic_slot_mapping": settings.lgm_dynamic_slot_mapping,
        "lgm_dynamic_rays_from_selected_views": settings.lgm_dynamic_rays_from_selected_views,
    }


async def _resolve_input_image_bytes(
    image: Optional[UploadFile],
    image_url: Optional[str],
    *,
    log_prefix: str,
) -> tuple[bytes, Optional[str]]:
    if image is not None:
        logger.info(f"{log_prefix} for upload file: {image.filename}")
        return await image.read(), image_url

    if image_url:
        # Server-side download: strip double-proxy if URL points to our own proxy endpoint
        from urllib.parse import urlparse, parse_qs, unquote

        parsed = urlparse(image_url)
        qs = parse_qs(parsed.query)
        real_url = image_url
        if "/api/v1/retrieval/image" in parsed.path and "url" in qs:
            real_url = unquote(qs["url"][0])

        logger.info(f"{log_prefix} via URL: {real_url}")
        try:
            async with httpx.AsyncClient(timeout=30, follow_redirects=True) as client:
                resp = await client.get(real_url, headers={"User-Agent": "Mozilla/5.0"})
                resp.raise_for_status()
                return resp.content, image_url
        except Exception as e:
            raise HTTPException(status_code=400, detail=f"Failed to download image from URL: {e}")

    raise HTTPException(status_code=422, detail="Provide either 'image' file or 'image_url'")


async def _remove_background_for_views(bg_service, views: List[bytes]) -> tuple[List[bytes], int]:
    """Best-effort background removal for generated view images."""
    cleaned: List[bytes] = []
    ok = 0
    for idx, view_bytes in enumerate(views):
        try:
            cleaned.append(await bg_service.remove_background(view_bytes))
            ok += 1
        except Exception as exc:
            logger.warning(f"View background removal failed at idx={idx}, keep raw view: {exc}")
            cleaned.append(view_bytes)
    return cleaned, ok


def _heuristic_embedding_from_image_bytes(image_bytes: bytes) -> np.ndarray:
    img = Image.open(io.BytesIO(image_bytes)).convert("RGB").resize((128, 128), Image.Resampling.BILINEAR)
    rgb = np.asarray(img, dtype=np.float32) / 255.0
    hist_parts: list[np.ndarray] = []
    for c in range(3):
        hist, _ = np.histogram(rgb[..., c], bins=8, range=(0.0, 1.0), density=True)
        hist_parts.append(hist.astype(np.float32))
    feat = np.concatenate(hist_parts, axis=0)
    norm = np.linalg.norm(feat) + 1e-6
    return feat / norm


def _cosine_similarity(a: np.ndarray, b: np.ndarray) -> float:
    return float(np.dot(a, b) / ((np.linalg.norm(a) * np.linalg.norm(b)) + 1e-6))


def _map_generated_indices_to_lgm_slots(
    source_image_bytes: bytes,
    candidate_views: List[bytes],
    selected_indices: List[int],
) -> List[int]:
    """Map dynamic selected views into stable LGM slot order.

    slot0: most source-similar
    slot2: least source-similar among remaining
    slots1/3: fill with remaining by descending source-similarity
    """

    if len(selected_indices) <= 1:
        return selected_indices

    unique_indices = []
    seen = set()
    for idx in selected_indices:
        if idx in seen:
            continue
        seen.add(idx)
        unique_indices.append(idx)

    src_emb = _heuristic_embedding_from_image_bytes(source_image_bytes)
    view_emb = {idx: _heuristic_embedding_from_image_bytes(candidate_views[idx]) for idx in unique_indices}
    sims = {idx: _cosine_similarity(src_emb, emb) for idx, emb in view_emb.items()}

    slot0 = max(unique_indices, key=lambda i: sims[i])
    remaining = [i for i in unique_indices if i != slot0]
    if not remaining:
        return [slot0]

    slot2 = min(remaining, key=lambda i: sims[i])
    remaining = [i for i in remaining if i != slot2]
    remaining = sorted(remaining, key=lambda i: sims[i], reverse=True)

    ordered = [slot0]
    if remaining:
        ordered.append(remaining.pop(0))
    ordered.append(slot2)
    ordered.extend(remaining)

    return ordered[: len(unique_indices)]


def _select_indices_for_fixed_lgm_slots(
    selection: Dict[str, object],
    total_views: int,
    desired_count: int = 4,
) -> tuple[List[int], float]:
    """Pick and order view indices for fixed LGM rays (0/90/180/270).

    The output order directly maps to fixed ray slots 0/90/180/270.
    Returns (ordered_indices, slot_alignment_score).
    """

    if desired_count != 4 or total_views <= 0:
        base = [int(i) for i in list(selection.get("selected_indices", []))[:desired_count]]
        return base, 0.0

    score_items = selection.get("scores") or []
    score_map: Dict[int, float] = {}
    passed: List[int] = []
    for item in score_items:
        try:
            idx = int(item.get("index"))
            score_map[idx] = float(item.get("total_score", 0.0))
            if bool(item.get("passed_semantic", True)) and bool(item.get("passed_geometry", True)):
                passed.append(idx)
        except Exception:
            continue

    # Prefer strong candidates; if insufficient, backfill from selected indices then all scored indices.
    selected = [int(i) for i in selection.get("selected_indices", [])]
    candidates: List[int] = []
    for i in passed:
        if i not in candidates:
            candidates.append(i)
    for i in selected:
        if i not in candidates:
            candidates.append(i)
    for i in sorted(score_map.keys()):
        if i not in candidates:
            candidates.append(i)

    if len(candidates) < desired_count:
        base = selected[:desired_count]
        return base, 0.0

    # Canonical fixed slots in degrees.
    slot_angles = [0.0, 90.0, 180.0, 270.0]
    step = 360.0 / float(total_views)

    def angle_score(view_idx: int, slot_angle: float) -> float:
        view_angle = float(view_idx % total_views) * step
        d = abs(view_angle - slot_angle)
        d = min(d, 360.0 - d)
        # 1 at perfect match, 0 at 180-degree mismatch.
        return max(0.0, 1.0 - d / 180.0)

    best_perm: Optional[tuple[int, ...]] = None
    best_obj = -1e12
    best_align = 0.0

    # Small candidate set in practice (usually 6), brute-force is stable and simple.
    for perm in permutations(candidates, desired_count):
        align_terms = [angle_score(perm[s], slot_angles[s]) for s in range(desired_count)]
        align = float(sum(align_terms) / desired_count)
        qual = float(sum(score_map.get(i, 0.0) for i in perm) / desired_count)
        obj = 0.55 * qual + 0.45 * align
        if obj > best_obj:
            best_obj = obj
            best_perm = perm
            best_align = align

    if best_perm is None:
        base = selected[:desired_count]
        return base, 0.0

    return list(best_perm), best_align


class ReconstructionConfig(BaseModel):
    """3D重构配置"""
    remove_background: bool = True
    num_views: int = 6  # Zero123++生成的视角数
    gaussian_points: int = 100000  # 高斯球数量
    output_format: str = "ply"  # ply / splat


class ReconstructionResponse(BaseModel):
    """3D重构响应"""
    model_config = ConfigDict(protected_namespaces=())
    task_id: str
    status: str
    model_url: Optional[str] = None
    preview_url: Optional[str] = None
    processing_time_ms: Optional[int] = None
    dimensions: Optional[Dict[str, Optional[str]]] = None
    cache_hit: bool = False


class PipelineStatusResponse(BaseModel):
    """流水线状态"""
    task_id: str
    stage: str  # background_removal / multiview_generation / gaussian_generation
    progress: float
    eta_seconds: Optional[int] = None


class CacheCheckResponse(BaseModel):
    model_config = ConfigDict(protected_namespaces=())
    cache_hit: bool
    cache_task_id: Optional[str] = None
    model_url: Optional[str] = None


@router.post("/cache-check", response_model=CacheCheckResponse)
async def check_phase3_cache(
    image: Optional[UploadFile] = File(None, description="原始商品图片"),
    image_url: Optional[str] = Form(None, description="商品图片URL（与image二选一）"),
    width: Optional[str] = Form(None, description="Physical width"),
    height: Optional[str] = Form(None, description="Physical height"),
    length: Optional[str] = Form(None, description="Physical length/depth"),
):
    """Fast cache probe for history-detail UX (no model generation)."""
    from app.services.phase3_cache import get_phase3_cache_service

    image_bytes, _ = await _resolve_input_image_bytes(
        image,
        image_url,
        log_prefix="Checking phase3 cache",
    )
    dimensions = _build_dimensions(width, height, length)

    cache_service = get_phase3_cache_service()
    cache_key = cache_service.build_cache_key(
        image_bytes=image_bytes,
        dimensions=dimensions,
        engine="lgm",
        extra=_build_phase3_extra(),
    )
    cached = cache_service.get_cached_ply(cache_key)
    if cached is None:
        return CacheCheckResponse(cache_hit=False, cache_task_id=cache_key, model_url=None)

    return CacheCheckResponse(
        cache_hit=True,
        cache_task_id=cache_key,
        model_url=f"/api/v1/reconstruction/download/{cache_key}?format=ply",
    )


@router.post("/remove-background")
async def remove_background(
    image: UploadFile = File(..., description="商品图片"),
):
    """
    Phase 2.1: 智能去背 (BiRefNet)

    毫秒级移除背景，获取纯净物体图。
    支持2K高分辨率，半透明材质的Alpha通道保留。

    技术: BiRefNet
    性能: ~100ms on GPU
    """
    from app.services.background_removal import get_background_removal_service

    logger.info(f"Removing background from: {image.filename}")
    start_time = time.time()

    image_bytes = await image.read()

    # Use BiRefNet service
    service = get_background_removal_service()
    result_bytes = await service.remove_background(image_bytes)

    processing_time = int((time.time() - start_time) * 1000)
    logger.info(f"Background removal completed in {processing_time}ms")

    return StreamingResponse(
        io.BytesIO(result_bytes),
        media_type="image/png",
        headers={"X-Processing-Time": f"{processing_time}ms"},
    )


@router.post("/generate-multiview")
async def generate_multiview(
    image: UploadFile = File(..., description="去背后的商品图片"),
    num_views: int = 6,
    guidance_scale: float = settings.zero123_guidance_scale,
    num_inference_steps: int = settings.zero123_num_inference_steps,
    prompt: str = settings.zero123_prompt,
    seed: Optional[int] = None,
):
    """
    Phase 2.2: 多视角幻觉生成 (Zero123++)

    利用Zero123++ v1.2生成物体的6个正交视角图。
    补全背面视角，为3D重建提供多角度信息。

    技术: Zero123++ v1.2 (Multi-view Diffusion)
    输出: 6张正交视角图 (前/后/左/右/上/下)
    性能: ~2s on A100
    """
    from app.services.multiview_generation import get_multiview_service
    from app.services.background_removal import get_background_removal_service

    logger.info(f"Generating {num_views} views for: {image.filename}")
    start_time = time.time()
    image_bytes = await image.read()

    task_id = f"mv_{uuid4().hex[:12]}"
    output_root = Path(settings.model_base_path) / "outputs" / task_id
    output_root.mkdir(parents=True, exist_ok=True)

    service = get_multiview_service()
    views = await service.generate_views(
        image_bytes,
        num_views=num_views,
        guidance_scale=guidance_scale,
        num_inference_steps=num_inference_steps,
        prompt=prompt,
        seed=seed,
    )

    cleaned_views = 0
    if bool(getattr(settings, "zero123_remove_background_for_views", True)) and len(views) > 0:
        bg_service = get_background_removal_service()
        views, cleaned_views = await _remove_background_for_views(bg_service, views)
        logger.info(f"Post-processed generated views background removal: {cleaned_views}/{len(views)}")

    view_entries = []
    for idx, view_bytes in enumerate(views):
        view_path = output_root / f"view_{idx:02d}.png"
        view_path.write_bytes(view_bytes)
        view_entries.append(
            {
                "index": idx,
                "url": f"/api/v1/reconstruction/view/{task_id}/{idx}",
            }
        )

    processing_time = int((time.time() - start_time) * 1000)
    return {
        "task_id": task_id,
        "status": "success",
        "num_views": len(views),
        "background_removed_views": cleaned_views,
        "processing_time_ms": processing_time,
        "views": view_entries,
    }


@router.get("/view/{task_id}/{index}")
async def get_multiview_image(task_id: str, index: int):
    """获取多视角生成的单张图片"""
    view_path = Path(settings.model_base_path) / "outputs" / task_id / f"view_{index:02d}.png"
    if not view_path.exists():
        raise HTTPException(status_code=404, detail="View not found")
    return FileResponse(str(view_path), media_type="image/png")


@router.post("/pipeline", response_model=ReconstructionResponse)
async def full_pipeline(
    request: Request,
    image: Optional[UploadFile] = File(None, description="原始商品图片"),
    image_url: Optional[str] = Form(None, description="商品图片URL（与image二选一）"),
    width: Optional[str] = Form(None, description="Physical width"),
    height: Optional[str] = Form(None, description="Physical height"),
    length: Optional[str] = Form(None, description="Physical length/depth"),
):
    """
    完整3D重构流水线

    一键完成: 去背 -> 多视角生成 -> 3DGS生成
    同时接收商品尺寸信息，用于AR真实比例展示。
    支持上传文件或传入 image_url 由服务器代下载。

    总耗时: ~8s (云端GPU)
    输出: 可直接用于AR渲染的.ply文件
    """
    from app.services.background_removal import get_background_removal_service
    from app.services.multiview_generation import get_multiview_service
    from app.services.gaussian_generation import get_gaussian_service
    from app.services.view_selection import get_view_selection_service
    from app.services.phase3_cache import get_phase3_cache_service

    image_bytes, original_image_url = await _resolve_input_image_bytes(
        image,
        image_url,
        log_prefix="Starting full reconstruction pipeline",
    )

    dimensions = _build_dimensions(width, height, length)

    cache_service = get_phase3_cache_service()
    cache_key = cache_service.build_cache_key(
        image_bytes=image_bytes,
        dimensions=dimensions,
        engine="lgm",
        extra=_build_phase3_extra(),
    )

    cached_ply = cache_service.get_cached_ply(cache_key)
    if cached_ply is not None:
        cache_service.record_hit(cache_key)
        logger.info(f"Phase3 cache hit: key={cache_key}, ply={cached_ply}")
        return ReconstructionResponse(
            task_id=cache_key,
            status="completed_cached",
            model_url=f"/api/v1/reconstruction/download/{cache_key}?format=ply",
            preview_url=None,
            processing_time_ms=1,
            dimensions=dimensions,
            cache_hit=True,
        )

    start_time = time.time()
    task_id = f"pipe_{uuid4().hex[:12]}"
    
    # Ensure output directory exists
    output_root = Path(settings.model_base_path) / "outputs" / task_id
    output_root.mkdir(parents=True, exist_ok=True)

    # Save dimensions metadata
    (output_root / "dimensions.json").write_text(json.dumps(dimensions))

    # 1) Background removal
    bg_service = get_background_removal_service()
    rgba_bytes = await bg_service.remove_background(image_bytes)

    # 2) Multi-round multi-view generation + arbitration
    mv_dir = output_root / "multiview"
    rounds_dir = output_root / "multiview_rounds"
    mv_dir.mkdir(parents=True, exist_ok=True)
    rounds_dir.mkdir(parents=True, exist_ok=True)

    mv_service = get_multiview_service()
    selector = get_view_selection_service() if settings.view_selector_enabled else None

    num_rounds = max(1, int(getattr(settings, "zero123_num_rounds", 1)))
    base_seed = getattr(settings, "zero123_seed_base", None)
    early_stop_subset_score = float(getattr(settings, "zero123_early_stop_subset_score", 0.0))
    total_input_views = max(1, int(getattr(settings, "view_selector_num_output_views", 4)))
    use_source_anchor = bool(getattr(settings, "lgm_use_source_anchor", False))
    generated_target_count = max(0, total_input_views - (1 if use_source_anchor else 0))

    best_subset_score = float("-inf")
    best_round_index = -1
    best_round_seed = None
    best_mv_images = []
    best_selected_generated_indices = []
    best_selected_images = []
    best_selection = None
    round_summaries = []

    for round_idx in range(num_rounds):
        round_seed = (int(base_seed) + round_idx) if base_seed is not None else None
        mv_images = await mv_service.generate_views(
            rgba_bytes,
            num_views=6,
            seed=round_seed,
        )

        if bool(getattr(settings, "zero123_remove_background_for_views", True)) and len(mv_images) > 0:
            mv_images, cleaned_count = await _remove_background_for_views(bg_service, mv_images)
            logger.info(
                f"Round {round_idx}: post-processed generated views background removal "
                f"{cleaned_count}/{len(mv_images)}"
            )

        round_dir = rounds_dir / f"round_{round_idx:02d}"
        round_dir.mkdir(parents=True, exist_ok=True)
        for idx, b in enumerate(mv_images):
            (round_dir / f"view_{idx:02d}.png").write_bytes(b)

        generated_target = max(0, min(len(mv_images), generated_target_count))
        selected_generated_indices = list(range(generated_target))
        if use_source_anchor:
            selected_images = [rgba_bytes] + [mv_images[idx] for idx in selected_generated_indices]
        else:
            selected_images = [mv_images[idx] for idx in selected_generated_indices]

        if generated_target <= 0:
            selection = {
                "mode": "no-generated-views",
                "selected_indices": [],
                "selected_count": 0,
                "desired_count": 0,
                "source_image_kept": use_source_anchor,
                "subset_score": 0.0,
                "scores": [],
                "semantic_backend": "none",
            }
            round_subset_score = 0.0
        elif selector is not None:
            try:
                selection = await selector.select_views(
                    rgba_bytes,
                    mv_images,
                    desired_count=generated_target,
                )
                selected_generated_indices = list(selection["selected_indices"])
                if use_source_anchor:
                    selected_images = [rgba_bytes] + [mv_images[idx] for idx in selected_generated_indices]
                else:
                    selected_images = [mv_images[idx] for idx in selected_generated_indices]
                round_subset_score = float(selection.get("subset_score", -1e12))
            except Exception as exc:
                if settings.view_selector_fail_open:
                    logger.warning(f"Round {round_idx}: view selection failed, fail-open enabled: {exc}")
                    selected_generated_indices = list(range(generated_target))
                    if use_source_anchor:
                        selected_images = [rgba_bytes] + [mv_images[idx] for idx in selected_generated_indices]
                    else:
                        selected_images = [mv_images[idx] for idx in selected_generated_indices]
                    selection = {
                        "mode": "fail-open-exception",
                        "selected_indices": selected_generated_indices,
                        "selected_count": len(selected_generated_indices),
                        "desired_count": generated_target,
                        "source_image_kept": use_source_anchor,
                        "subset_score": -1e12,
                        "scores": [],
                        "semantic_backend": "none",
                        "error": str(exc),
                    }
                    round_subset_score = -1e12
                else:
                    raise
        else:
            selection = {
                "mode": "selector-disabled",
                "selected_indices": selected_generated_indices,
                "selected_count": len(selected_generated_indices),
                "desired_count": generated_target,
                "source_image_kept": use_source_anchor,
                "subset_score": 0.0,
                "scores": [],
                "semantic_backend": "none",
            }
            round_subset_score = 0.0

        # When using fixed LGM rays, re-select and order views by canonical slot angles.
        # This keeps input slots aligned with 0/90/180/270 assumptions.
        slot_alignment_score = 0.0
        if (
            (not use_source_anchor)
            and (generated_target == 4)
            and (not bool(getattr(settings, "lgm_dynamic_rays_from_selected_views", False)))
            and len(mv_images) >= 4
        ):
            slot_indices, slot_alignment_score = _select_indices_for_fixed_lgm_slots(
                selection,
                total_views=len(mv_images),
                desired_count=4,
            )
            if len(slot_indices) == 4 and slot_indices != selected_generated_indices:
                logger.info(
                    f"Round {round_idx}: fixed-ray slot selection "
                    f"{selected_generated_indices} -> {slot_indices} (align={slot_alignment_score:.3f})"
                )
                selected_generated_indices = slot_indices
                selection["selected_indices"] = slot_indices
                selection["selected_count"] = len(slot_indices)

            # Add a small tie-breaker so multi-round search prefers better slot alignment.
            round_subset_score += 0.15 * float(slot_alignment_score)
            selection["fixed_ray_slot_alignment"] = float(slot_alignment_score)

        if (not use_source_anchor) and bool(getattr(settings, "lgm_dynamic_slot_mapping", True)):
            remapped = _map_generated_indices_to_lgm_slots(
                rgba_bytes,
                mv_images,
                selected_generated_indices,
            )
            if remapped != selected_generated_indices:
                logger.info(
                    f"Round {round_idx}: remapped generated view order for LGM slots "
                    f"{selected_generated_indices} -> {remapped}"
                )
            selected_generated_indices = remapped

        if use_source_anchor:
            selected_images = [rgba_bytes] + [mv_images[idx] for idx in selected_generated_indices]
        else:
            selected_images = [mv_images[idx] for idx in selected_generated_indices]

        selection["source_image_kept"] = use_source_anchor
        selection["input_strategy"] = (
            "source_anchor_plus_generated_selection"
            if use_source_anchor
            else "generated_only_selection"
        )
        selection["selected_generated_indices"] = selected_generated_indices
        if use_source_anchor:
            selection["final_input_order"] = ["source"] + [f"generated:{idx}" for idx in selected_generated_indices]
        else:
            selection["final_input_order"] = [f"generated:{idx}" for idx in selected_generated_indices]
        selection["round_index"] = round_idx
        selection["round_seed"] = round_seed
        selection["lgm_dynamic_rays_from_selected_views"] = bool(
            (not use_source_anchor)
            and getattr(settings, "lgm_dynamic_rays_from_selected_views", True)
        )
        if not use_source_anchor:
            selection["lgm_rays_source_indices"] = selected_generated_indices

        round_summaries.append(
            {
                "round_index": round_idx,
                "round_seed": round_seed,
                "subset_score": round_subset_score,
                "fixed_ray_slot_alignment": float(slot_alignment_score),
                "mode": selection.get("mode"),
                "selected_generated_indices": selected_generated_indices,
                "source_anchor_used": use_source_anchor,
                "generated_views_background_removed": bool(
                    getattr(settings, "zero123_remove_background_for_views", True)
                ),
            }
        )

        if round_subset_score > best_subset_score:
            best_subset_score = round_subset_score
            best_round_index = round_idx
            best_round_seed = round_seed
            best_mv_images = mv_images
            best_selected_generated_indices = selected_generated_indices
            best_selected_images = selected_images
            best_selection = selection

        if early_stop_subset_score > 0 and round_subset_score >= early_stop_subset_score:
            logger.info(
                f"Early-stop multi-round generation at round={round_idx}, "
                f"subset_score={round_subset_score:.4f}"
            )
            break

    if best_round_index < 0 or best_selection is None:
        raise RuntimeError("Failed to produce any multi-view candidates")

    # Keep backward-compatible debug folder: write chosen round as canonical multiview.
    for idx, b in enumerate(best_mv_images):
        (mv_dir / f"view_{idx:02d}.png").write_bytes(b)

    best_selection["chosen_round_index"] = best_round_index
    best_selection["chosen_round_seed"] = best_round_seed
    best_selection["round_count"] = len(round_summaries)
    best_selection["candidate_rounds"] = round_summaries
    report_path = output_root / "view_selection_report.json"
    report_path.write_text(json.dumps(best_selection, ensure_ascii=False, indent=2), encoding="utf-8")

    selected_dir = output_root / "selected_views"
    selected_dir.mkdir(parents=True, exist_ok=True)
    if use_source_anchor:
        (selected_dir / "selected_00_source.png").write_bytes(rgba_bytes)
        for rank, original_idx in enumerate(best_selected_generated_indices, start=1):
            (selected_dir / f"selected_{rank:02d}_from_{original_idx:02d}.png").write_bytes(best_mv_images[original_idx])
    else:
        for rank, original_idx in enumerate(best_selected_generated_indices):
            (selected_dir / f"selected_{rank:02d}_from_{original_idx:02d}.png").write_bytes(best_mv_images[original_idx])

    input_views_dir = output_root / "lgm_input_views"
    input_views_dir.mkdir(parents=True, exist_ok=True)
    if use_source_anchor:
        (input_views_dir / "input_00_source.png").write_bytes(rgba_bytes)
        for rank, original_idx in enumerate(best_selected_generated_indices, start=1):
            (input_views_dir / f"input_{rank:02d}_generated_{original_idx:02d}.png").write_bytes(best_mv_images[original_idx])
    else:
        for rank, original_idx in enumerate(best_selected_generated_indices):
            (input_views_dir / f"input_{rank:02d}_generated_{original_idx:02d}.png").write_bytes(best_mv_images[original_idx])

    if use_source_anchor:
        logger.info(
            "Selected LGM input views: source, "
            + ", ".join(str(idx) for idx in best_selected_generated_indices)
            + (
                f" (round={best_round_index}, seed={best_round_seed}, "
                f"mode={best_selection['mode']}, backend={best_selection.get('semantic_backend', 'none')})"
            )
        )
    else:
        logger.info(
            "Selected LGM input views (generated-only): "
            + ", ".join(str(idx) for idx in best_selected_generated_indices)
            + (
                f" (round={best_round_index}, seed={best_round_seed}, "
                f"mode={best_selection['mode']}, backend={best_selection.get('semantic_backend', 'none')})"
            )
        )

    # 3) Gaussian generation from multi-view images
    gs_service = get_gaussian_service()
    source_view_indices_for_rays: Optional[List[int]] = None
    if (not use_source_anchor) and bool(getattr(settings, "lgm_dynamic_rays_from_selected_views", True)):
        source_view_indices_for_rays = list(best_selected_generated_indices)

    await gs_service.generate_gaussians(
        best_selected_images,
        output_format="ply",
        task_id=task_id,
        source_view_indices=source_view_indices_for_rays,
    )

    # Save/refresh phase3 cache copy for fast reuse next time.
    try:
        source_ply = Path(settings.model_base_path) / "outputs" / task_id / f"{task_id}.ply"
        if source_ply.exists():
            cache_service.register_generated(
                cache_key=cache_key,
                source_task_id=task_id,
                source_ply_path=source_ply,
                dimensions=dimensions,
                image_sha256=cache_service.hash_image(image_bytes),
                image_url=original_image_url,
            )
            logger.info(f"Phase3 cache updated: key={cache_key}")
    except Exception as exc:
        logger.warning(f"Phase3 cache register failed: {exc}")

    processing_time = int((time.time() - start_time) * 1000)
    
    # Use static URL slightly preferable for file downloads if mounted, 
    # but we will stick to the download endpoint which is safer/dynamic.
    # We can also expose the metadata via a new endpoint or just return it here.
    
    return ReconstructionResponse(
        task_id=task_id,
        status="completed",
        model_url=f"/api/v1/reconstruction/download/{task_id}?format=ply",
        preview_url=None,
        processing_time_ms=processing_time,
        dimensions=dimensions,
        cache_hit=False,
    )


@router.get("/status/{task_id}", response_model=PipelineStatusResponse)
async def get_pipeline_status(task_id: str):
    """获取3D重构任务状态"""
    logger.info(f"Getting status for task: {task_id}")

    # TODO: Implement task status tracking
    return PipelineStatusResponse(
        task_id=task_id,
        stage="gaussian_generation",
        progress=0.75,
        eta_seconds=2,
    )


@router.get("/download/{task_id}")
async def download_model(task_id: str, format: str = "ply"):
    """
    下载生成的3DGS模型

    格式:
    - ply: 标准PLY格式，包含高斯球参数
    - splat: 优化的移动端格式
    """
    logger.info(f"Downloading model for task: {task_id}, format: {format}")

    output_path = Path(settings.model_base_path) / "outputs" / task_id / f"{task_id}.{format}"
    if not output_path.exists():
        # backwards compatibility: old save path might be outputs/{task_id}.ply
        alt_path = Path(settings.model_base_path) / "outputs" / f"{task_id}.{format}"
        if alt_path.exists():
            output_path = alt_path
        else:
            phase3_path = Path(settings.artifact_base_dir) / "phase3" / task_id / f"model.{format}"
            if phase3_path.exists():
                output_path = phase3_path
            else:
                raise HTTPException(status_code=404, detail="Model not found")

    media_type = "application/octet-stream"
    if format.lower() == "ply":
        media_type = "application/octet-stream"

    return FileResponse(
        str(output_path),
        media_type=media_type,
        filename=f"model_{task_id}.{format}",
    )
