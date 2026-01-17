from __future__ import annotations

import asyncio
import hashlib
import json
import re
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from typing import Any, Optional

import httpx
from loguru import logger

from app.config import settings


@dataclass
class ProductCandidate:
    title: str
    platform: str
    product_url: str
    image_url: Optional[str] = None
    price_cny: Optional[float] = None
    raw: Optional[dict[str, Any]] = None
    # Parsed/estimated dimensions in cm
    width_cm: Optional[float] = None
    height_cm: Optional[float] = None
    depth_cm: Optional[float] = None
    dimension_source: Optional[str] = None
    dimension_confidence: Optional[float] = None


def _normalize_platform(host_or_name: str) -> str:
    s = host_or_name.lower()
    if "taobao" in s:
        return "taobao"
    if "tmall" in s:
        return "tmall"
    if "jd" in s or "jingdong" in s:
        return "jd"
    return host_or_name


_DIM_PATTERNS = [
    # 120x60x75cm / 120×60×75cm
    re.compile(r"(?P<a>\d+(?:\.\d+)?)\s*[x×]\s*(?P<b>\d+(?:\.\d+)?)\s*[x×]\s*(?P<c>\d+(?:\.\d+)?)(?:\s*cm)?", re.IGNORECASE),
    # 120x60cm
    re.compile(r"(?P<a>\d+(?:\.\d+)?)\s*[x×]\s*(?P<b>\d+(?:\.\d+)?)(?:\s*cm)?", re.IGNORECASE),
    # height 75cm
    re.compile(r"(?:高|height)\s*(?P<h>\d+(?:\.\d+)?)\s*cm", re.IGNORECASE),
    # width 60cm
    re.compile(r"(?:宽|width)\s*(?P<w>\d+(?:\.\d+)?)\s*cm", re.IGNORECASE),
    # depth 40cm
    re.compile(r"(?:深|depth)\s*(?P<d>\d+(?:\.\d+)?)\s*cm", re.IGNORECASE),
]


def extract_dimensions_from_text(text: str) -> dict[str, Any]:
    """Heuristic dimension extractor from listing title/snippet.

    This is a fallback when official product spec APIs are unavailable.
    Returns cm values if present.
    """
    if not text:
        return {}

    t = text.replace("，", " ").replace(",", " ")

    m = _DIM_PATTERNS[0].search(t)
    if m:
        a = float(m.group("a"))
        b = float(m.group("b"))
        c = float(m.group("c"))
        # Common convention for furniture: L x W x H (not guaranteed)
        return {
            "width_cm": a,
            "depth_cm": b,
            "height_cm": c,
            "source": "heuristic:title_pattern_3d",
            "confidence": 0.55,
        }

    m = _DIM_PATTERNS[1].search(t)
    if m:
        a = float(m.group("a"))
        b = float(m.group("b"))
        return {
            "width_cm": a,
            "depth_cm": b,
            "height_cm": None,
            "source": "heuristic:title_pattern_2d",
            "confidence": 0.35,
        }

    out: dict[str, Any] = {}
    for pat in _DIM_PATTERNS[2:]:
        mm = pat.search(t)
        if not mm:
            continue
        if "h" in mm.groupdict() and mm.group("h"):
            out["height_cm"] = float(mm.group("h"))
        if "w" in mm.groupdict() and mm.group("w"):
            out["width_cm"] = float(mm.group("w"))
        if "d" in mm.groupdict() and mm.group("d"):
            out["depth_cm"] = float(mm.group("d"))

    if out:
        out["source"] = "heuristic:keyword_cm"
        out["confidence"] = 0.3
    return out


class ProductSearchService:
    """Search products via pluggable providers.

    We avoid hard-coding vendor-specific private APIs. Instead, we support:
    - Official Taobao/Tmall via TOP gateway + Taobaoke APIs (requires keys)
    - Official JD via JOS/Union gateway (requires keys)
    - SerpAPI (recommended for hack/demo): web search with structured results.

    If keys are missing, returns placeholder demo candidates.
    """

    def __init__(self):
        self.serpapi_key = getattr(settings, "serpapi_api_key", "")
        self.timeout_s = getattr(settings, "product_search_timeout_s", 20)

        # Provider selection
        self.provider = (getattr(settings, "product_search_provider", "auto") or "auto").lower()

        # Official Taobao/Tmall (TOP)
        self.taobao_gateway_url = getattr(settings, "taobao_gateway_url", "") or "https://gw.api.taobao.com/router/rest"
        self.taobao_app_key = getattr(settings, "taobao_app_key", "")
        self.taobao_app_secret = getattr(settings, "taobao_app_secret", "")
        self.taobao_adzone_id = getattr(settings, "taobao_adzone_id", "")

        # Official JD (JOS / Union)
        self.jd_gateway_url = getattr(settings, "jd_gateway_url", "") or "https://api.jd.com/routerjson"
        self.jd_app_key = getattr(settings, "jd_app_key", "")
        self.jd_app_secret = getattr(settings, "jd_app_secret", "")
        self.jd_access_token = getattr(settings, "jd_access_token", "")
        self.jd_site_id = getattr(settings, "jd_site_id", "")
        self.jd_position_id = getattr(settings, "jd_position_id", "")

    def _has_serpapi(self) -> bool:
        return bool(self.serpapi_key)

    def _has_taobao(self) -> bool:
        return bool(self.taobao_app_key and self.taobao_app_secret and self.taobao_adzone_id)

    def _has_jd(self) -> bool:
        # access_token may be optional depending on the account/app permission.
        return bool(self.jd_app_key and self.jd_app_secret)

    async def search(self, query: str, *, limit: int = 5) -> list[ProductCandidate]:
        query = (query or "").strip()
        if not query:
            return []

        # Provider order:
        # - official: official only (fallback to demo if not configured)
        # - serpapi: serpapi only (fallback to demo)
        # - demo: demo only
        # - auto: official -> serpapi -> demo

        if self.provider in {"official", "auto"}:
            try:
                official = await self._search_official(query, limit=limit)
                if official:
                    return official
            except Exception as e:
                logger.warning(f"Official search failed: {e}; falling back")

            if self.provider == "official":
                return self._demo_candidates(query, limit=limit)

        if self.provider in {"serpapi", "auto"} and self._has_serpapi():
            try:
                return await self._search_serpapi(query, limit=limit)
            except Exception as e:
                logger.warning(f"SerpAPI search failed: {e}; falling back to demo results")

        return self._demo_candidates(query, limit=limit)

    async def _search_official(self, query: str, *, limit: int) -> list[ProductCandidate]:
        tasks: list[asyncio.Task[list[ProductCandidate]]] = []

        if self._has_taobao():
            tasks.append(asyncio.create_task(self._search_taobao_official(query, limit=limit)))
        if self._has_jd():
            tasks.append(asyncio.create_task(self._search_jd_official(query, limit=limit)))

        if not tasks:
            missing: list[str] = []
            if not self._has_taobao():
                missing.extend(["TAOBAO_APP_KEY", "TAOBAO_APP_SECRET", "TAOBAO_ADZONE_ID"])
            if not self._has_jd():
                missing.extend(["JD_APP_KEY", "JD_APP_SECRET"])
            logger.warning(
                "Official product search selected but credentials are missing; "
                f"cannot query official platforms. Missing (at least): {', '.join(missing) or 'unknown'}"
            )
            return []

        results: list[ProductCandidate] = []
        completed = await asyncio.gather(*tasks, return_exceptions=True)
        for item in completed:
            if isinstance(item, Exception):
                logger.warning(f"One official provider failed: {item}")
                continue
            results.extend(item)

        # De-dup by URL and cap.
        seen: set[str] = set()
        deduped: list[ProductCandidate] = []
        for cand in results:
            url = (cand.product_url or "").strip()
            if not url or url in seen:
                continue
            seen.add(url)
            deduped.append(cand)
            if len(deduped) >= limit:
                break

        return deduped

    def _top_md5_sign(self, params: dict[str, str], secret: str) -> str:
        # TOP MD5: md5(secret + k1v1k2v2... + secret).upper()
        # Excludes empty values.
        items = [(k, v) for k, v in params.items() if k and v and k != "sign"]
        items.sort(key=lambda kv: kv[0])
        buf = secret + "".join([k + v for k, v in items]) + secret
        return hashlib.md5(buf.encode("utf-8")).hexdigest().upper()

    def _gmt8_timestamp(self) -> str:
        tz = timezone(timedelta(hours=8))
        return datetime.now(tz).strftime("%Y-%m-%d %H:%M:%S")

    async def _search_taobao_official(self, query: str, *, limit: int) -> list[ProductCandidate]:
        # Official TOP gateway. We use taobaoke material optional as a robust goods search.
        # Doc reference: TOP signature + gateway: https://gw.api.taobao.com/router/rest
        # Method used (common in Taobao Ke): taobao.tbk.dg.material.optional

        page_size = max(min(limit, 10), 1)

        params: dict[str, str] = {
            "method": "taobao.tbk.dg.material.optional",
            "app_key": str(self.taobao_app_key),
            "timestamp": self._gmt8_timestamp(),
            "format": "json",
            "v": "2.0",
            "sign_method": "md5",
            # business params
            "adzone_id": str(self.taobao_adzone_id),
            "q": query,
            "page_size": str(page_size),
        }

        params["sign"] = self._top_md5_sign(params, self.taobao_app_secret)

        async with httpx.AsyncClient(timeout=self.timeout_s) as client:
            r = await client.post(self.taobao_gateway_url, data=params)
            r.raise_for_status()
            data = r.json()

        # Response shape varies; try to locate item list defensively.
        response_obj = None
        for k, v in (data or {}).items():
            if isinstance(k, str) and k.endswith("_response") and isinstance(v, dict):
                response_obj = v
                break
        response_obj = response_obj or data

        # Typical: response_obj["result_list"]["map_data"] is a list.
        items: list[dict[str, Any]] = []
        result_list = (response_obj or {}).get("result_list") if isinstance(response_obj, dict) else None
        if isinstance(result_list, dict) and isinstance(result_list.get("map_data"), list):
            items = result_list.get("map_data") or []
        elif isinstance((response_obj or {}).get("results"), list):
            items = (response_obj or {}).get("results") or []

        out: list[ProductCandidate] = []
        for it in items:
            if not isinstance(it, dict):
                continue
            title = (it.get("title") or it.get("short_title") or "").strip()
            pict_url = it.get("pict_url") or it.get("small_images") or it.get("item_url")
            if isinstance(pict_url, dict):
                # sometimes small_images: {"string": [..]}
                pict_url = (pict_url.get("string") or [None])[0]

            # Prefer click_url/coupon_share_url if present.
            product_url = (
                it.get("coupon_share_url")
                or it.get("coupon_click_url")
                or it.get("click_url")
                or it.get("item_url")
                or ""
            )
            if not product_url:
                continue

            # user_type: 0=taobao, 1=tmall (commonly)
            platform = "taobao"
            try:
                if str(it.get("user_type") or "").strip() == "1":
                    platform = "tmall"
            except Exception:
                platform = "taobao"

            price: Optional[float] = None
            for key in ("zk_final_price", "final_price", "reserve_price"):
                if it.get(key) is None:
                    continue
                try:
                    price = float(it.get(key))
                    break
                except Exception:
                    continue

            dims = extract_dimensions_from_text(title)

            out.append(
                ProductCandidate(
                    title=title or "商品",
                    platform=platform,
                    product_url=str(product_url),
                    image_url=str(pict_url) if pict_url else None,
                    price_cny=price,
                    raw=it,
                    width_cm=dims.get("width_cm"),
                    height_cm=dims.get("height_cm"),
                    depth_cm=dims.get("depth_cm"),
                    dimension_source=dims.get("source") or "official:taobao_title_heuristic",
                    dimension_confidence=dims.get("confidence"),
                )
            )
            if len(out) >= limit:
                break

        return out

    async def _search_jd_official(self, query: str, *, limit: int) -> list[ProductCandidate]:
        # JD union open platform usually uses JOS gateway style (routerjson) with md5 signature.
        # We keep the request generic and robust; exact required fields depend on account permissions.

        page_size = max(min(limit, 20), 1)
        page_index = 1

        goods_req: dict[str, Any] = {
            "keyword": query,
            "pageIndex": page_index,
            "pageSize": page_size,
        }
        if self.jd_site_id:
            try:
                goods_req["siteId"] = int(str(self.jd_site_id))
            except Exception:
                goods_req["siteId"] = str(self.jd_site_id)
        if self.jd_position_id:
            try:
                goods_req["positionId"] = int(str(self.jd_position_id))
            except Exception:
                goods_req["positionId"] = str(self.jd_position_id)

        param_json = json.dumps({"goodsReqDTO": goods_req}, ensure_ascii=False, separators=(",", ":"))

        params: dict[str, str] = {
            "method": "jd.union.open.goods.query",
            "app_key": str(self.jd_app_key),
            "timestamp": self._gmt8_timestamp(),
            "format": "json",
            "v": "1.0",
            "sign_method": "md5",
            "param_json": param_json,
        }
        if self.jd_access_token:
            params["access_token"] = str(self.jd_access_token)

        params["sign"] = self._top_md5_sign(params, self.jd_app_secret)

        async with httpx.AsyncClient(timeout=self.timeout_s) as client:
            r = await client.post(self.jd_gateway_url, data=params)
            r.raise_for_status()
            data = r.json()

        # Typical: {"jd_union_open_goods_query_response": {"result": "{...}"}}
        response_obj = None
        for k, v in (data or {}).items():
            if isinstance(k, str) and k.endswith("_response") and isinstance(v, dict):
                response_obj = v
                break
        response_obj = response_obj or data

        result_raw = (response_obj or {}).get("result") if isinstance(response_obj, dict) else None
        result_obj: Any = None
        if isinstance(result_raw, str):
            try:
                result_obj = json.loads(result_raw)
            except Exception:
                result_obj = None
        elif isinstance(result_raw, dict):
            result_obj = result_raw

        items = []
        if isinstance(result_obj, dict):
            items = result_obj.get("data") or result_obj.get("result") or []

        out: list[ProductCandidate] = []
        if not isinstance(items, list):
            return out

        for it in items:
            if not isinstance(it, dict):
                continue
            title = (it.get("goodsName") or it.get("skuName") or "").strip()
            product_url = it.get("materialUrl") or it.get("pUrl") or it.get("goodsUrl") or ""
            if not product_url:
                continue

            img = it.get("imgUrl") or it.get("imageUrl")
            if isinstance(img, str) and img and img.startswith("//"):
                img = "https:" + img

            price: Optional[float] = None
            for key in ("unitPrice", "price", "wlUnitPrice"):
                if it.get(key) is None:
                    continue
                try:
                    price = float(it.get(key))
                    break
                except Exception:
                    continue

            dims = extract_dimensions_from_text(title)

            out.append(
                ProductCandidate(
                    title=title or "商品",
                    platform="jd",
                    product_url=str(product_url),
                    image_url=str(img) if img else None,
                    price_cny=price,
                    raw=it,
                    width_cm=dims.get("width_cm"),
                    height_cm=dims.get("height_cm"),
                    depth_cm=dims.get("depth_cm"),
                    dimension_source=dims.get("source") or "official:jd_title_heuristic",
                    dimension_confidence=dims.get("confidence"),
                )
            )
            if len(out) >= limit:
                break

        return out

    async def _search_serpapi(self, query: str, *, limit: int) -> list[ProductCandidate]:
        url = "https://serpapi.com/search.json"
        # Bias toward Chinese e-commerce sources.
        q = f"{query} site:taobao.com OR site:tmall.com OR site:jd.com"
        params = {
            "engine": "google",
            "q": q,
            "api_key": self.serpapi_key,
            "hl": "zh-cn",
            "gl": "cn",
            "num": max(limit * 2, 10),
        }

        async with httpx.AsyncClient(timeout=self.timeout_s) as client:
            r = await client.get(url, params=params)
            r.raise_for_status()
            data = r.json()

        results: list[ProductCandidate] = []
        for item in data.get("organic_results", []) or []:
            link = item.get("link")
            if not link:
                continue
            title = item.get("title") or ""
            source = _normalize_platform(item.get("displayed_link") or link)
            thumb = item.get("thumbnail")

            dims = extract_dimensions_from_text(title)

            results.append(
                ProductCandidate(
                    title=title.strip() or "商品",
                    platform=source,
                    product_url=link,
                    image_url=thumb,
                    raw=item,
                    width_cm=dims.get("width_cm"),
                    height_cm=dims.get("height_cm"),
                    depth_cm=dims.get("depth_cm"),
                    dimension_source=dims.get("source"),
                    dimension_confidence=dims.get("confidence"),
                )
            )
            if len(results) >= limit:
                break

        if len(results) < limit:
            results.extend(self._demo_candidates(query, limit=limit - len(results)))

        return results

    def _demo_candidates(self, query: str, *, limit: int) -> list[ProductCandidate]:
        # Deterministic demo outputs; useful when no search keys are available.
        base = [
            ("taobao", "https://www.taobao.com"),
            ("tmall", "https://www.tmall.com"),
            ("jd", "https://www.jd.com"),
        ]
        out: list[ProductCandidate] = []
        for idx in range(limit):
            platform, home = base[idx % len(base)]
            out.append(
                ProductCandidate(
                    title=f"{query} 推荐候选 {idx + 1}（占位）",
                    platform=platform,
                    product_url=home,
                    image_url=None,
                    price_cny=None,
                    raw={"demo": True},
                    width_cm=None,
                    height_cm=None,
                    depth_cm=None,
                    dimension_source="demo",
                    dimension_confidence=0.0,
                )
            )
        return out


_search_service: Optional[ProductSearchService] = None


def get_product_search_service() -> ProductSearchService:
    global _search_service
    if _search_service is None:
        _search_service = ProductSearchService()
    return _search_service
