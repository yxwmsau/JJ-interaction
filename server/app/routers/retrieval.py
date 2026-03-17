"""
Phase 1: Intent Perception & Multimodal Retrieval Router
意图感知与多模态检索

技术栈:
- Qwen2-VL: 多模态意图理解
- Query Rewrite Agent: 结构化搜索词生成
"""
from fastapi import APIRouter, UploadFile, File, Form, HTTPException, Request, Header
from pydantic import BaseModel
from typing import Optional, List
from loguru import logger

import hashlib
import ipaddress
from urllib.parse import quote, urlparse

import httpx
from fastapi.responses import Response
from app.routers.auth_common import extract_bearer_token
from app.services.user_store import get_user_store

router = APIRouter()


_ALLOWED_IMAGE_HOST_SUFFIXES = (
    "amazon.com",
    "media-amazon.com",
    "images-amazon.com",
    "ssl-images-amazon.com",
    "images-na.ssl-images-amazon.com",
    "m.media-amazon.com",
)


def _is_safe_image_url(url: str) -> bool:
    try:
        u = urlparse(url)
        if u.scheme not in {"http", "https"}:
            return False
        host = u.hostname
        if not host:
            return False

        # Block local / private IP SSRF.
        try:
            ip = ipaddress.ip_address(host)
            if ip.is_private or ip.is_loopback or ip.is_link_local:
                return False
        except ValueError:
            # Not an IP literal.
            pass

        h = host.lower()
        if h in {"localhost"} or h.startswith("127."):
            return False
        return any(h == suf or h.endswith("." + suf) for suf in _ALLOWED_IMAGE_HOST_SUFFIXES)
    except Exception:
        return False


def _proxy_image_url(request: Request, original_url: str) -> str:
    base = str(request.base_url).rstrip("/")
    return f"{base}/api/v1/retrieval/image?url={quote(original_url, safe='') }"


@router.get("/image", name="proxy_image", include_in_schema=False)
async def proxy_image(url: str):
    """Proxy external images to make mobile clients load reliably.

    We restrict hosts to a small allow-list to avoid SSRF.
    """
    if not url or not _is_safe_image_url(url):
        raise HTTPException(status_code=400, detail="Invalid or unsafe image url")

    host = (urlparse(url).hostname or "").strip()

    def _headers(with_referer: bool) -> dict[str, str]:
        h = {
            "User-Agent": "Mozilla/5.0 (RealityLink image proxy)",
            "Accept": "image/*,*/*;q=0.8",
        }
        if with_referer and host:
            h["Referer"] = f"https://{host}/"
            h["Origin"] = f"https://{host}"
        return h

    async with httpx.AsyncClient(timeout=20, follow_redirects=True) as client:
        r = await client.get(url, headers=_headers(True))
        if r.status_code in (401, 403):
            r = await client.get(url, headers=_headers(False))
        r.raise_for_status()

    content_type = r.headers.get("content-type", "application/octet-stream")
    # Cache in client/CDN for 1 day.
    resp = Response(content=r.content, media_type=content_type)
    resp.headers["Cache-Control"] = "public, max-age=86400"
    return resp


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
    source: str  # amazon / demo
    attributes: dict


class ProductSearchResponse(BaseModel):
    """商品检索响应"""
    products: List[ProductItem]
    total_found: int


@router.post("/analyze", response_model=EnvironmentAnalysisResponse)
async def analyze_environment(
    request: Request,
    image: Optional[UploadFile] = File(None, description="环境照片(可选)"),
    voice_command: str = Form(..., description="用户语音指令"),
    authorization: Optional[str] = Header(default=None),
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
    image_bytes = b""
    if image is not None:
        image_bytes = await image.read()
    logger.info(f"Received image: {len(image_bytes)} bytes")

    # Use VLM service
    vlm = get_vlm_service()
    result = await vlm.analyze_environment(image_bytes, voice_command)

    processing_time = int((time.time() - start_time) * 1000)
    logger.info(f"Environment analysis completed in {processing_time}ms")

    structured = result.get("structured_query", {})
    # Rewrite candidate image_url through proxy for mobile display stability.
    try:
        cands = structured.get("candidates")
        if isinstance(cands, list):
            for c in cands:
                if not isinstance(c, dict):
                    continue
                img = c.get("image_url")
                if isinstance(img, str) and img.strip():
                    c.setdefault("image_url_original", img)
                    c["image_url"] = _proxy_image_url(request, img)
    except Exception:
        pass

    response = EnvironmentAnalysisResponse(
        space_constraints=result.get("space_constraints", {}),
        lighting_features=result.get("lighting_features", {}),
        style_detected=result.get("style_detected", "unknown"),
        structured_query=structured,
    )

    # Best effort: persist user history when authenticated.
    try:
        token = extract_bearer_token(authorization)
        if token:
            user = get_user_store().get_user_by_token(token)
            if user is not None:
                history_candidates: list[dict] = []
                raw_candidates = structured.get("candidates")
                if isinstance(raw_candidates, list):
                    for c in raw_candidates[:5]:
                        if not isinstance(c, dict):
                            continue
                        dims = c.get("dimensions") if isinstance(c.get("dimensions"), dict) else {}
                        history_candidates.append(
                            {
                                "title": c.get("title", ""),
                                "platform": c.get("platform", ""),
                                "image_url": c.get("image_url", ""),
                                "product_url": c.get("product_url", ""),
                                "price_cny": c.get("price_cny"),
                                "dimensions": {
                                    "width_cm": dims.get("width_cm") if isinstance(dims, dict) else None,
                                    "height_cm": dims.get("height_cm") if isinstance(dims, dict) else None,
                                    "depth_cm": dims.get("depth_cm") if isinstance(dims, dict) else None,
                                },
                            }
                        )

                get_user_store().add_history_record(
                    user_id=user.user_id,
                    action_type="analyze",
                    query_text=voice_command,
                    result={
                        "style_detected": response.style_detected,
                        "search_query": structured.get("search_query_zh") or structured.get("search_query", ""),
                        "candidate_count": len(raw_candidates) if isinstance(raw_candidates, list) else 0,
                        "scene_summary": ((structured.get("scene_understanding") or {}).get("scene_summary") if isinstance(structured.get("scene_understanding"), dict) else ""),
                        "candidates": history_candidates,
                    },
                )
    except Exception:
        pass

    return response


@router.post("/search", response_model=ProductSearchResponse)
async def search_products(req: Request, request: ProductSearchRequest):
    """
    Phase 1.2: 商品检索

    调用电商API或使用AutoGLM进行图像/关键词检索。

    支持的数据源:
    - Amazon (Rainforest API)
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
                    "price_currency": (cand.raw or {}).get("price", {}).get("currency") if isinstance(cand.raw, dict) else None,
                    "price_raw": (cand.raw or {}).get("price", {}).get("raw") if isinstance(cand.raw, dict) else None,
                    "width_cm": cand.width_cm,
                    "height_cm": cand.height_cm,
                    "depth_cm": cand.depth_cm,
                    "dimension_source": cand.dimension_source,
                    "dimension_confidence": cand.dimension_confidence,
                },
            )
        )

    # Persist search result as Phase-1 artifact for downstream modules (no schema changes).
    try:
        from app.services.artifact_writer import get_artifact_writer

        writer = get_artifact_writer()
        artifact_info = await writer.write_search(
            query=query,
            request_payload=request.model_dump(),
            response_payload={
                "products": [p.model_dump() for p in products],
                "total_found": len(products),
            },
        )
        for p in products:
            try:
                p.attributes["artifact_dir"] = artifact_info.get("artifact_dir")
                p.attributes["artifact_event_id"] = artifact_info.get("event_id")
            except Exception:
                continue
    except Exception:
        # Best-effort only; never fail the API call.
        pass

    # Rewrite image_url through proxy for Android reliability while preserving original.
    try:
        # NOTE: Do this AFTER artifact writing so artifacts keep the original URL.
        for p in products:
            img = (p.image_url or "").strip()
            if not img:
                continue
            p.attributes.setdefault("image_url_original", img)
            p.image_url = _proxy_image_url(req, img)
    except Exception:
        pass

    response = ProductSearchResponse(products=products, total_found=len(products))

    # Best effort: persist user history when authenticated.
    try:
        token = extract_bearer_token(req.headers.get("Authorization"))
        if token:
            user = get_user_store().get_user_by_token(token)
            if user is not None:
                history_candidates: list[dict] = []
                for p in response.products[:5]:
                    history_candidates.append(
                        {
                            "title": p.name,
                            "platform": p.source,
                            "image_url": p.image_url,
                            "product_url": p.attributes.get("product_url") if isinstance(p.attributes, dict) else "",
                            "price_cny": p.price,
                            "dimensions": {
                                "width_cm": p.attributes.get("width_cm") if isinstance(p.attributes, dict) else None,
                                "height_cm": p.attributes.get("height_cm") if isinstance(p.attributes, dict) else None,
                                "depth_cm": p.attributes.get("depth_cm") if isinstance(p.attributes, dict) else None,
                            },
                        }
                    )

                get_user_store().add_history_record(
                    user_id=user.user_id,
                    action_type="search",
                    query_text=query,
                    result={
                        "total_found": response.total_found,
                        "top_titles": [p.name for p in response.products[:3]],
                        "search_query": query,
                        "candidates": history_candidates,
                    },
                )
    except Exception:
        pass

    return response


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
