"""
Phase 1: Intent Perception & Multimodal Retrieval Router
意图感知与多模态检索

技术栈:
- Qwen2-VL: 多模态意图理解
- Query Rewrite Agent: 结构化搜索词生成
"""
from fastapi import APIRouter, UploadFile, File, Form, HTTPException
from pydantic import BaseModel
from typing import Optional, List
from loguru import logger

import hashlib

router = APIRouter()


class EnvironmentAnalysisRequest(BaseModel):
    """环境分析请求"""
    voice_command: str  # 用户语音指令
    # image通过multipart上传


class EnvironmentAnalysisResponse(BaseModel):
    """环境分析响应"""
    space_constraints: dict  # 空间约束
    lighting_features: dict  # 光照特征
    style_detected: str  # 检测到的风格
    structured_query: dict  # 结构化搜索词


class ProductSearchRequest(BaseModel):
    """商品检索请求"""
    category: str
    style: Optional[str] = None
    color: Optional[List[str]] = None
    material: Optional[List[str]] = None
    price_range: Optional[tuple] = None
    max_results: int = 5


class ProductItem(BaseModel):
    """商品信息"""
    sku_id: str
    name: str
    price: float
    image_url: str
    source: str  # taobao / jd / etc.
    attributes: dict


class ProductSearchResponse(BaseModel):
    """商品检索响应"""
    products: List[ProductItem]
    total_found: int


@router.post("/analyze", response_model=EnvironmentAnalysisResponse)
async def analyze_environment(
    image: UploadFile = File(..., description="环境照片"),
    voice_command: str = Form(..., description="用户语音指令"),
):
    """
    Phase 1.1: 环境分析与意图理解

    使用Qwen2-VL分析环境照片，结合语音指令生成结构化搜索词。

    流程:
    1. VLM分析环境照片，提取空间约束和光照特征
    2. Query Rewrite Agent结合语音和环境约束生成结构化搜索词

    Example:
    - 输入: 客厅角落照片 + "这里放个落地灯，要那种北欧风的"
    - 输出: {category: "floor_lamp", style: "nordic", color: ["black", "white"]}
    """
    import time
    from app.services.vlm_service import get_vlm_service

    logger.info(f"Analyzing environment with command: {voice_command}")
    start_time = time.time()

    # Read image
    image_bytes = await image.read()
    logger.info(f"Received image: {len(image_bytes)} bytes")

    # Use VLM service
    vlm = get_vlm_service()
    result = await vlm.analyze_environment(image_bytes, voice_command)

    processing_time = int((time.time() - start_time) * 1000)
    logger.info(f"Environment analysis completed in {processing_time}ms")

    return EnvironmentAnalysisResponse(
        space_constraints=result.get("space_constraints", {}),
        lighting_features=result.get("lighting_features", {}),
        style_detected=result.get("style_detected", "unknown"),
        structured_query=result.get("structured_query", {}),
    )


@router.post("/search", response_model=ProductSearchResponse)
async def search_products(request: ProductSearchRequest):
    """
    Phase 1.2: 商品检索

    调用电商API或使用AutoGLM进行图像/关键词检索。

    支持的数据源:
    - 淘宝开放平台
    - 京东开放平台
    - AutoGLM后台检索
    """
    from app.services.product_search import get_product_search_service

    logger.info(f"Searching products: {request.category}")

    parts: list[str] = [request.category]
    if request.style:
        parts.append(request.style)
    if request.color:
        parts.extend(request.color)
    if request.material:
        parts.extend(request.material)
    query = " ".join([p for p in parts if p]).strip()

    service = get_product_search_service()
    candidates = await service.search(query, limit=request.max_results)

    products: list[ProductItem] = []
    for cand in candidates:
        url = (cand.product_url or "").strip()
        sku = hashlib.md5(url.encode("utf-8")).hexdigest()[:12] if url else hashlib.md5(cand.title.encode("utf-8")).hexdigest()[:12]
        products.append(
            ProductItem(
                sku_id=f"{cand.platform}:{sku}",
                name=cand.title,
                price=float(cand.price_cny) if cand.price_cny is not None else 0.0,
                image_url=cand.image_url or "",
                source=cand.platform,
                attributes={
                    "product_url": cand.product_url,
                    "width_cm": cand.width_cm,
                    "height_cm": cand.height_cm,
                    "depth_cm": cand.depth_cm,
                    "dimension_source": cand.dimension_source,
                    "dimension_confidence": cand.dimension_confidence,
                },
            )
        )

    return ProductSearchResponse(products=products, total_found=len(products))


@router.post("/rewrite-query")
async def rewrite_query(
    raw_query: str = Form(..., description="原始用户查询"),
    context: Optional[str] = Form(None, description="环境上下文JSON"),
):
    """
    Query Rewrite Agent

    将用户模糊指令转化为结构化搜索参数。
    """
    logger.info(f"Rewriting query: {raw_query}")

    # TODO: Implement query rewriting logic
    return {
        "original": raw_query,
        "rewritten": {
            "keywords": ["北欧", "落地灯", "黑色"],
            "filters": {"style": "nordic", "color": "black"},
        },
    }
