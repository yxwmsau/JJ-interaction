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
from typing import Optional, Dict
from loguru import logger
import io
import httpx
import time
import json
from pathlib import Path
from uuid import uuid4

from app.config import settings

router = APIRouter()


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


class PipelineStatusResponse(BaseModel):
    """流水线状态"""
    task_id: str
    stage: str  # background_removal / multiview_generation / gaussian_generation
    progress: float
    eta_seconds: Optional[int] = None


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
    )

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


@router.post("/generate-3dgs", response_model=ReconstructionResponse)
async def generate_3dgs(
    image: UploadFile = File(..., description="去背后的商品图片（或多视角图）"),
    config: Optional[str] = None,
):
    """
    Phase 2.3: 3D高斯生成 (LGM)

    将多视角图输入LGM，直接回归3D高斯原语参数。
    输出.ply格式的3DGS文件，可直接用于移动端渲染。

    技术: LGM (Large Multi-View Gaussian Model)
    输出: 3DGS .ply文件 (位置/协方差/颜色/不透明度)
    性能: ~5s on A100
    优势: 金属光泽、玻璃通透感、布艺毛绒感表现优异
    """
    from app.services.gaussian_generation import get_gaussian_service

    logger.info(f"Generating 3DGS for: {image.filename}")
    start_time = time.time()

    image_bytes = await image.read()
    task_id = f"gs_{uuid4().hex[:12]}"

    service = get_gaussian_service()
    await service.generate_from_single_image(image_bytes, task_id=task_id)

    processing_time = int((time.time() - start_time) * 1000)
    return ReconstructionResponse(
        task_id=task_id,
        status="completed",
        model_url=f"/api/v1/reconstruction/download/{task_id}?format=ply",
        preview_url=None,
        processing_time_ms=processing_time,
    )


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

    if image is not None:
        logger.info(f"Starting full reconstruction pipeline for: {image.filename}")
        image_bytes = await image.read()
    elif image_url:
        # Server-side download: strip double-proxy if URL points to our own proxy endpoint
        from urllib.parse import urlparse, parse_qs, unquote
        parsed = urlparse(image_url)
        qs = parse_qs(parsed.query)
        real_url = image_url
        if "/api/v1/retrieval/image" in parsed.path and "url" in qs:
            real_url = unquote(qs["url"][0])
        logger.info(f"Starting full reconstruction pipeline via URL: {real_url}")
        try:
            async with httpx.AsyncClient(timeout=30, follow_redirects=True) as client:
                resp = await client.get(real_url, headers={"User-Agent": "Mozilla/5.0"})
                resp.raise_for_status()
                image_bytes = resp.content
        except Exception as e:
            raise HTTPException(status_code=400, detail=f"Failed to download image from URL: {e}")
    else:
        raise HTTPException(status_code=422, detail="Provide either 'image' file or 'image_url'")

    start_time = time.time()
    task_id = f"pipe_{uuid4().hex[:12]}"
    
    # Ensure output directory exists
    output_root = Path(settings.model_base_path) / "outputs" / task_id
    output_root.mkdir(parents=True, exist_ok=True)

    # Save dimensions metadata
    dimensions = {
        "width": width, 
        "height": height, 
        "length": length
    }
    (output_root / "dimensions.json").write_text(json.dumps(dimensions))

    # 1) Background removal
    bg_service = get_background_removal_service()
    rgba_bytes = await bg_service.remove_background(image_bytes)

    # 2) Multi-view generation
    mv_service = get_multiview_service()
    # Zero123++ needs RGBA
    mv_images = await mv_service.generate_views(rgba_bytes, num_views=6)

    # Save multiview images for debugging/inspection
    mv_dir = output_root / "multiview"
    mv_dir.mkdir(parents=True, exist_ok=True)
    for idx, b in enumerate(mv_images):
        (mv_dir / f"view_{idx:02d}.png").write_bytes(b)

    # 3) Gaussian generation
    gs_service = get_gaussian_service()
    await gs_service.generate_gaussians(mv_images, output_format="ply", task_id=task_id)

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
        dimensions=dimensions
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
            raise HTTPException(status_code=404, detail="Model not found")

    media_type = "application/octet-stream"
    if format.lower() == "ply":
        media_type = "application/octet-stream"

    return FileResponse(
        str(output_path),
        media_type=media_type,
        filename=f"model_{task_id}.{format}",
    )
