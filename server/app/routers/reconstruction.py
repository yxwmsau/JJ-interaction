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

    best_subset_score = float("-inf")
    best_round_index = -1
    best_round_seed = None
    best_mv_images = []
    best_selected_generated_indices = []
    best_selected_images = [rgba_bytes]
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

        generated_target = max(0, min(len(mv_images), total_input_views - 1))
        selected_generated_indices = list(range(generated_target))
        selected_images = [rgba_bytes] + [mv_images[idx] for idx in selected_generated_indices]

        if generated_target <= 0:
            selection = {
                "mode": "source-only",
                "selected_indices": [],
                "selected_count": 0,
                "desired_count": 0,
                "source_image_kept": True,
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
                selected_images = [rgba_bytes] + [mv_images[idx] for idx in selected_generated_indices]
                round_subset_score = float(selection.get("subset_score", -1e12))
            except Exception as exc:
                if settings.view_selector_fail_open:
                    logger.warning(f"Round {round_idx}: view selection failed, fail-open enabled: {exc}")
                    selected_generated_indices = list(range(generated_target))
                    selected_images = [rgba_bytes] + [mv_images[idx] for idx in selected_generated_indices]
                    selection = {
                        "mode": "fail-open-exception",
                        "selected_indices": selected_generated_indices,
                        "selected_count": len(selected_generated_indices),
                        "desired_count": generated_target,
                        "source_image_kept": True,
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
                "source_image_kept": True,
                "subset_score": 0.0,
                "scores": [],
                "semantic_backend": "none",
            }
            round_subset_score = 0.0

        selection["source_image_kept"] = True
        selection["input_strategy"] = "source_anchor_plus_generated_selection"
        selection["selected_generated_indices"] = selected_generated_indices
        selection["final_input_order"] = ["source"] + [f"generated:{idx}" for idx in selected_generated_indices]
        selection["round_index"] = round_idx
        selection["round_seed"] = round_seed

        round_summaries.append(
            {
                "round_index": round_idx,
                "round_seed": round_seed,
                "subset_score": round_subset_score,
                "mode": selection.get("mode"),
                "selected_generated_indices": selected_generated_indices,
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
    (selected_dir / "selected_00_source.png").write_bytes(rgba_bytes)
    for rank, original_idx in enumerate(best_selected_generated_indices, start=1):
        (selected_dir / f"selected_{rank:02d}_from_{original_idx:02d}.png").write_bytes(best_mv_images[original_idx])

    input_views_dir = output_root / "lgm_input_views"
    input_views_dir.mkdir(parents=True, exist_ok=True)
    (input_views_dir / "input_00_source.png").write_bytes(rgba_bytes)
    for rank, original_idx in enumerate(best_selected_generated_indices, start=1):
        (input_views_dir / f"input_{rank:02d}_generated_{original_idx:02d}.png").write_bytes(best_mv_images[original_idx])

    logger.info(
        "Selected LGM input views: source, "
        + ", ".join(str(idx) for idx in best_selected_generated_indices)
        + (
            f" (round={best_round_index}, seed={best_round_seed}, "
            f"mode={best_selection['mode']}, backend={best_selection.get('semantic_backend', 'none')})"
        )
    )

    # 3) Gaussian generation from multi-view images
    gs_service = get_gaussian_service()
    await gs_service.generate_gaussians(best_selected_images, output_format="ply", task_id=task_id)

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
