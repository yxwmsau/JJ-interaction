from __future__ import annotations

import asyncio
import json
import re
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Optional
from urllib.parse import parse_qs, unquote, urlparse

import httpx
from loguru import logger

from app.config import settings


INCH_TO_CM = 2.54


@dataclass
class ProductCandidate:
    title: str
    platform: str
    product_url: str
    image_url: Optional[str] = None
    price_cny: Optional[float] = None
    raw: Optional[dict[str, Any]] = None
    width_cm: Optional[float] = None
    height_cm: Optional[float] = None
    depth_cm: Optional[float] = None
    dimension_source: Optional[str] = None
    dimension_confidence: Optional[float] = None


_DIMENSION_3D_RE = re.compile(
    r"(?P<a>\d+(?:\.\d+)?)\s*[x×]\s*(?P<b>\d+(?:\.\d+)?)\s*[x×]\s*(?P<c>\d+(?:\.\d+)?)(?:\s*(?P<unit>cm|centimeters?|inches?|inch|in))?",
    re.IGNORECASE,
)
_DIMENSION_3D_LABELED_RE = re.compile(
    r"(?P<a>\d+(?:\.\d+)?)\s*(?:\"|cm|centimeters?|inches?|inch|in)?\s*(?P<a_axis>[dwhl])\s*[x×]\s*"
    r"(?P<b>\d+(?:\.\d+)?)\s*(?:\"|cm|centimeters?|inches?|inch|in)?\s*(?P<b_axis>[dwhl])\s*[x×]\s*"
    r"(?P<c>\d+(?:\.\d+)?)\s*(?:\"|cm|centimeters?|inches?|inch|in)?\s*(?P<c_axis>[dwhl])",
    re.IGNORECASE,
)
_DIMENSION_2D_RE = re.compile(
    r"(?P<a>\d+(?:\.\d+)?)\s*[x×]\s*(?P<b>\d+(?:\.\d+)?)(?:\s*(?P<unit>cm|centimeters?|inches?|inch|in))?",
    re.IGNORECASE,
)
_NAMED_DIMENSION_RES = {
    "width_cm": re.compile(r"(?:width|wide|宽)\s*[:：]?\s*(?P<v>\d+(?:\.\d+)?)\s*(?P<unit>cm|centimeters?|inches?|inch|in)", re.IGNORECASE),
    "height_cm": re.compile(r"(?:height|高)\s*[:：]?\s*(?P<v>\d+(?:\.\d+)?)\s*(?P<unit>cm|centimeters?|inches?|inch|in)", re.IGNORECASE),
    "depth_cm": re.compile(r"(?:depth|length|deep|深)\s*[:：]?\s*(?P<v>\d+(?:\.\d+)?)\s*(?P<unit>cm|centimeters?|inch|in)", re.IGNORECASE),
}

_ASIN_RE = re.compile(r"/dp/([A-Z0-9]{10})(?:[/?]|$)", re.IGNORECASE)


def _unit_to_cm(value: float, unit: Optional[str]) -> float:
    if not unit:
        return round(value, 2)
    if unit.lower().startswith("in"):
        return round(value * INCH_TO_CM, 2)
    return round(value, 2)


def _infer_common_unit(text: str) -> Optional[str]:
    lowered = (text or "").lower()
    if any(token in lowered for token in ('"', " inches", " inch", " in")):
        return "in"
    if "cm" in lowered or "centimeter" in lowered:
        return "cm"
    return None


def _upgrade_amazon_image(url: Optional[str]) -> Optional[str]:
    if not url:
        return None
    text = str(url).strip()
    if not text:
        return None
    return re.sub(r"\._[^.]+_\.(jpg|jpeg|png|webp)$", r"._SL1600_.\1", text, flags=re.IGNORECASE)


def _extract_price_info(price_block: Any) -> dict[str, Any]:
    if not isinstance(price_block, dict):
        return {}
    value = price_block.get("value")
    currency = price_block.get("currency")
    raw = price_block.get("raw")
    if not isinstance(value, (int, float)):
        value = None
    if not isinstance(currency, str):
        currency = None
    if not isinstance(raw, str):
        raw = None
    return {
        "value": float(value) if value is not None else None,
        "currency": currency,
        "raw": raw,
    }


def extract_dimensions_from_text(text: str) -> dict[str, Any]:
    if not text:
        return {}

    normalized = str(text).replace("，", " ").replace(",", " ")

    match = _DIMENSION_3D_LABELED_RE.search(normalized)
    if match:
        unit = _infer_common_unit(normalized)
        axis_map = {
            match.group("a_axis").lower(): _unit_to_cm(float(match.group("a")), unit),
            match.group("b_axis").lower(): _unit_to_cm(float(match.group("b")), unit),
            match.group("c_axis").lower(): _unit_to_cm(float(match.group("c")), unit),
        }
        return {
            "width_cm": axis_map.get("w"),
            "depth_cm": axis_map.get("d") or axis_map.get("l"),
            "height_cm": axis_map.get("h"),
            "source": "heuristic:dimension_3d_labeled",
            "confidence": 0.9 if unit else 0.78,
        }

    match = _DIMENSION_3D_RE.search(normalized)
    if match:
        unit = match.group("unit")
        return {
            "width_cm": _unit_to_cm(float(match.group("a")), unit),
            "depth_cm": _unit_to_cm(float(match.group("b")), unit),
            "height_cm": _unit_to_cm(float(match.group("c")), unit),
            "source": "heuristic:dimension_3d",
            "confidence": 0.72 if unit else 0.5,
        }

    match = _DIMENSION_2D_RE.search(normalized)
    if match:
        unit = match.group("unit")
        return {
            "width_cm": _unit_to_cm(float(match.group("a")), unit),
            "depth_cm": _unit_to_cm(float(match.group("b")), unit),
            "height_cm": None,
            "source": "heuristic:dimension_2d",
            "confidence": 0.55 if unit else 0.35,
        }

    out: dict[str, Any] = {}
    for key, pattern in _NAMED_DIMENSION_RES.items():
        found = pattern.search(normalized)
        if not found:
            continue
        out[key] = _unit_to_cm(float(found.group("v")), found.group("unit"))

    if out:
        out["source"] = "heuristic:named_dimensions"
        out["confidence"] = 0.45
    return out


def _extract_asin_from_url(url: str) -> str:
    try:
        text = (url or "").strip()
        if not text:
            return ""
        match = _ASIN_RE.search(text)
        if match:
            return match.group(1).upper()
    except Exception:
        pass
    return ""


def _canonical_amazon_dp_url(asin: str, amazon_domain: str) -> str:
    domain = (amazon_domain or "amazon.com").strip()
    if not domain.startswith("amazon."):
        domain = "amazon.com"
    return f"https://www.{domain}/dp/{asin}"


def _normalize_amazon_product_url(raw_url: str, asin: str, amazon_domain: str) -> str:
    asin_norm = (asin or "").strip().upper()
    if re.fullmatch(r"[A-Z0-9]{10}", asin_norm):
        return _canonical_amazon_dp_url(asin_norm, amazon_domain)

    text = (raw_url or "").strip()
    if not text:
        return ""

    try:
        parsed = urlparse(text)
    except Exception:
        parsed = None

    candidate = text

    # Many sponsored results return amazon redirect URLs with real target in `url` query.
    if parsed is not None:
        qs = parse_qs(parsed.query)
        nested = qs.get("url")
        if nested:
            nested_url = unquote(str(nested[0]))
            if nested_url.startswith("/"):
                nested_url = f"https://www.{(amazon_domain or 'amazon.com').strip()}{nested_url}"
            candidate = nested_url or candidate

        # Some endpoints return relay links with /https://www.amazon.com/... embedded in path.
        if "/https://www.amazon." in parsed.path:
            idx = parsed.path.find("/https://")
            if idx >= 0:
                embedded = parsed.path[idx + 1 :]
                candidate = unquote(embedded) or candidate

    asin_from_url = _extract_asin_from_url(candidate)
    if asin_from_url:
        return _canonical_amazon_dp_url(asin_from_url, amazon_domain)

    # As a fallback, keep the resolved candidate if it still points to amazon.
    try:
        host = (urlparse(candidate).hostname or "").lower()
        if "amazon." in host:
            return candidate
    except Exception:
        pass

    return text



class ProductSearchService:
    """Amazon search: Rainforest API, ScraperAPI, or demo."""

    def __init__(self):
        self.provider = (getattr(settings, "product_search_provider", "auto") or "auto").lower()
        self.timeout_s = getattr(settings, "product_search_timeout_s", 20)
        self.rainforest_api_key = getattr(settings, "rainforest_api_key", "")
        self.rainforest_base_url = getattr(settings, "rainforest_base_url", "https://api.rainforestapi.com/request")
        self.amazon_domain = getattr(settings, "rainforest_amazon_domain", "amazon.com")
        self.max_detail_requests = max(1, int(getattr(settings, "rainforest_max_detail_requests", 8)))
        self.scraperapi_key = getattr(settings, "scraperapi_key", "")

    def _has_rainforest(self) -> bool:
        return bool(self.rainforest_api_key)

    def _has_scraperapi(self) -> bool:
        return bool(self.scraperapi_key)


    async def search(self, query: str, *, limit: int = 5) -> list[ProductCandidate]:
        query = (query or "").strip()
        if not query:
            return []

        simplified_query = self._simplify_query(query)

        # 优先 ScraperAPI
        if self.provider == "scraperapi" and self._has_scraperapi():
            try:
                candidates = await self._search_scraperapi(query, limit=max(limit * 2, 8))
                if not candidates and simplified_query and simplified_query != query:
                    candidates = await self._search_scraperapi(simplified_query, limit=max(limit * 2, 8))
                if candidates:
                    await self._enrich_candidates_scraperapi(candidates[: self.max_detail_requests])
                    return self._dedupe_candidates(candidates)[:limit]
            except Exception as e:
                logger.warning(f"ScraperAPI search failed: {e}")
                if simplified_query and simplified_query != query:
                    try:
                        candidates = await self._search_scraperapi(simplified_query, limit=max(limit * 2, 8))
                        if candidates:
                            await self._enrich_candidates_scraperapi(candidates[: self.max_detail_requests])
                            return self._dedupe_candidates(candidates)[:limit]
                    except Exception as e2:
                        logger.warning(f"ScraperAPI simplified-query retry failed: {e2}; falling back to demo results")
                else:
                    logger.warning("ScraperAPI has no usable fallback query; falling back to demo results")

        # Rainforest 兜底
        if self.provider in {"rainforest", "auto"} and self._has_rainforest():
            try:
                candidates = await self._search_rainforest(query, limit=max(limit * 2, 8))
                if candidates:
                    await self._enrich_candidates(candidates[: self.max_detail_requests])
                    return self._dedupe_candidates(candidates)[:limit]
            except Exception as e:
                logger.warning(f"Rainforest search failed: {e}; falling back to cached phase1 artifact")

            cached = self._load_cached_candidates(limit=limit)
            if cached:
                return cached

        if self.provider in {"rainforest", "auto"} and not self._has_rainforest():
            logger.warning("Rainforest API key missing; falling back to cached phase1 artifact")
            cached = self._load_cached_candidates(limit=limit)
            if cached:
                return cached

        return self._demo_candidates(query, limit=limit)

    async def _search_scraperapi(self, query: str, limit: int) -> list[ProductCandidate]:
        url = "https://api.scraperapi.com/structured/amazon/search"
        params = {
            "api_key": self.scraperapi_key,
            "query": query,
        }
        async with httpx.AsyncClient(timeout=self.timeout_s) as client:
            resp = await client.get(url, params=params)
            resp.raise_for_status()
            data = resp.json()
        results = data.get("results") or []
        candidates: list[ProductCandidate] = []
        for item in results:
            if not isinstance(item, dict):
                continue
            title = str(item.get("name") or "").strip()
            raw_product_url = str(item.get("url") or "").strip()
            asin = str(item.get("asin") or "").strip()
            product_url = _normalize_amazon_product_url(raw_product_url, asin, self.amazon_domain)
            if not title or not product_url:
                continue
            price_str = item.get("price_string") or ""
            price = None
            try:
                price = float(price_str.replace("$", "").replace(",", "").strip()) if price_str else None
            except Exception:
                price = None
            dims = extract_dimensions_from_text(title)
            candidates.append(
                ProductCandidate(
                    title=title,
                    platform="amazon",
                    product_url=product_url,
                    image_url=_upgrade_amazon_image(item.get("image")),
                    price_cny=price,
                    raw={
                        "asin": asin,
                        "search_result": item,
                        "price": {"raw": price_str, "value": price},
                        "product_url_raw": raw_product_url,
                        "product_url_canonical": product_url,
                    },
                    width_cm=dims.get("width_cm"),
                    height_cm=dims.get("height_cm"),
                    depth_cm=dims.get("depth_cm"),
                    dimension_source=dims.get("source"),
                    dimension_confidence=dims.get("confidence"),
                )
            )
            if len(candidates) >= limit:
                break
        return candidates

    def _simplify_query(self, query: str) -> str:
        # Keep only core keywords to improve robustness on strict providers.
        cleaned = re.sub(r"[^\w\u4e00-\u9fff\s]", " ", query.lower())
        tokens = [t for t in cleaned.split() if t]
        if not tokens:
            return ""

        stopwords = {
            "with", "for", "and", "the", "a", "an", "to", "of", "in", "on", "room", "living",
            "comfortable", "modern", "design",
        }
        filtered = [t for t in tokens if t not in stopwords]
        core = filtered[:6] if filtered else tokens[:4]
        return " ".join(core).strip()

    async def _scraperapi_product_request(self, asin: str) -> dict[str, Any]:
        url = "https://api.scraperapi.com/structured/amazon/product"
        params = {
            "api_key": self.scraperapi_key,
            "asin": asin,
        }
        async with httpx.AsyncClient(timeout=self.timeout_s) as client:
            response = await client.get(url, params=params)
            response.raise_for_status()
            return response.json()

    async def _enrich_candidates_scraperapi(self, candidates: list[ProductCandidate]) -> None:
        semaphore = asyncio.Semaphore(4)

        async def enrich_one(candidate: ProductCandidate) -> None:
            asin = ""
            if isinstance(candidate.raw, dict):
                asin = str(candidate.raw.get("asin") or "").strip()
            if not asin:
                return

            async with semaphore:
                try:
                    product = await self._scraperapi_product_request(asin)
                except Exception as e:
                    logger.debug(f"ScraperAPI product detail failed for {asin}: {e}")
                    return

            images = product.get("high_res_images") or product.get("images") or []
            if isinstance(images, list):
                first_image = next((img for img in images if isinstance(img, str) and img.strip()), None)
                candidate.image_url = _upgrade_amazon_image(first_image) or candidate.image_url

            if candidate.price_cny is None:
                pricing = str(product.get("pricing") or "").strip()
                if pricing:
                    try:
                        candidate.price_cny = float(pricing.replace("$", "").replace(",", "").strip())
                    except Exception:
                        pass

            dims = self._extract_dimensions_from_scraperapi_product(product)
            if dims:
                candidate.width_cm = dims.get("width_cm", candidate.width_cm)
                candidate.height_cm = dims.get("height_cm", candidate.height_cm)
                candidate.depth_cm = dims.get("depth_cm", candidate.depth_cm)
                candidate.dimension_source = dims.get("source", candidate.dimension_source)
                candidate.dimension_confidence = dims.get("confidence", candidate.dimension_confidence)

            if isinstance(candidate.raw, dict):
                candidate.raw["product_detail"] = {
                    "asin": asin,
                    "product_information": product.get("product_information") or {},
                    "feature_bullets": product.get("feature_bullets") or [],
                    "images": product.get("high_res_images") or product.get("images") or [],
                }

        await asyncio.gather(*(enrich_one(candidate) for candidate in candidates), return_exceptions=True)

    def _extract_dimensions_from_scraperapi_product(self, product: dict[str, Any]) -> dict[str, Any]:
        texts: list[str] = []

        info = product.get("product_information") or {}
        if isinstance(info, dict):
            prioritized_keys = (
                "item_dimensions_d_x_w_x_h",
                "item_dimensions",
                "product_dimensions",
            )
            for key in prioritized_keys:
                value = info.get(key)
                if isinstance(value, str) and value.strip():
                    texts.append(value)

            for key, value in info.items():
                if not isinstance(value, str) or not value.strip():
                    continue
                lowered = str(key).lower()
                if any(token in lowered for token in ("dimension", "width", "height", "depth", "length", "size")):
                    texts.append(value)

        bullets = product.get("feature_bullets") or []
        if isinstance(bullets, list):
            texts.extend([item for item in bullets if isinstance(item, str)])

        description = product.get("full_description")
        if isinstance(description, str) and description.strip():
            texts.append(description)

        seen: set[str] = set()
        for text in texts:
            normalized = text.strip()
            if not normalized or normalized in seen:
                continue
            seen.add(normalized)
            dims = extract_dimensions_from_text(normalized)
            if dims:
                dims["source"] = "scraperapi:product_detail"
                dims["confidence"] = 0.94 if normalized in {
                    str(info.get("item_dimensions_d_x_w_x_h") or "").strip(),
                    str(info.get("item_dimensions") or "").strip(),
                    str(info.get("product_dimensions") or "").strip(),
                } else 0.8
                return dims
        return {}

    def _request_params(self, request_type: str, **extra: Any) -> dict[str, Any]:
        params: dict[str, Any] = {
            "api_key": self.rainforest_api_key,
            "type": request_type,
            "amazon_domain": self.amazon_domain,
            "output": "json",
        }
        params.update({k: v for k, v in extra.items() if v is not None and v != ""})
        return params

    async def _rainforest_request(self, request_type: str, **extra: Any) -> dict[str, Any]:
        params = self._request_params(request_type, **extra)
        async with httpx.AsyncClient(timeout=self.timeout_s, follow_redirects=True) as client:
            response = await client.get(self.rainforest_base_url, params=params)
            response.raise_for_status()
            payload = response.json()
        info = payload.get("request_info") or {}
        if info.get("success") is False:
            raise RuntimeError(payload.get("request_error") or info)
        return payload

    async def _search_rainforest(self, query: str, *, limit: int) -> list[ProductCandidate]:
        payload = await self._rainforest_request("search", search_term=query)
        results = payload.get("search_results") or []
        candidates: list[ProductCandidate] = []

        for item in results:
            if not isinstance(item, dict):
                continue
            if item.get("sponsored"):
                continue

            title = str(item.get("title") or "").strip()
            raw_product_url = str(item.get("link") or "").strip()
            asin = str(item.get("asin") or "").strip()
            product_url = _normalize_amazon_product_url(raw_product_url, asin, self.amazon_domain)
            if not title or not product_url or not asin:
                continue

            price_info = _extract_price_info(item.get("price") or {})
            dims = extract_dimensions_from_text(title)
            candidates.append(
                ProductCandidate(
                    title=title,
                    platform="amazon",
                    product_url=product_url,
                    image_url=_upgrade_amazon_image(item.get("image") or item.get("thumbnail")),
                    price_cny=price_info.get("value"),
                    raw={
                        "asin": asin,
                        "search_result": item,
                        "price": price_info,
                        "product_url_raw": raw_product_url,
                        "product_url_canonical": product_url,
                    },
                    width_cm=dims.get("width_cm"),
                    height_cm=dims.get("height_cm"),
                    depth_cm=dims.get("depth_cm"),
                    dimension_source=dims.get("source"),
                    dimension_confidence=dims.get("confidence"),
                )
            )
            if len(candidates) >= limit:
                break

        return candidates

    async def _enrich_candidates(self, candidates: list[ProductCandidate]) -> None:
        semaphore = asyncio.Semaphore(4)

        async def enrich_one(candidate: ProductCandidate) -> None:
            asin = None
            if isinstance(candidate.raw, dict):
                asin = str(candidate.raw.get("asin") or "").strip()
            if not asin:
                return

            async with semaphore:
                try:
                    payload = await self._rainforest_request("product", asin=asin)
                except Exception as e:
                    logger.debug(f"Rainforest product detail failed for {asin}: {e}")
                    return

            product = payload.get("product") or {}
            if not isinstance(product, dict):
                return

            main_image = product.get("main_image") or {}
            if isinstance(main_image, dict):
                candidate.image_url = _upgrade_amazon_image(main_image.get("link")) or candidate.image_url

            if candidate.price_cny is None:
                price_block = None
                buybox = product.get("buybox_winner") or {}
                if isinstance(buybox, dict):
                    price_block = buybox.get("price")
                if not isinstance(price_block, dict):
                    price_block = product.get("price")
                price_info = _extract_price_info(price_block)
                if price_info.get("value") is not None:
                    candidate.price_cny = price_info.get("value")
                if isinstance(candidate.raw, dict) and price_info:
                    candidate.raw["price"] = price_info

            dims = self._extract_dimensions_from_product(product)
            if dims:
                candidate.width_cm = dims.get("width_cm", candidate.width_cm)
                candidate.height_cm = dims.get("height_cm", candidate.height_cm)
                candidate.depth_cm = dims.get("depth_cm", candidate.depth_cm)
                candidate.dimension_source = dims.get("source", candidate.dimension_source)
                candidate.dimension_confidence = dims.get("confidence", candidate.dimension_confidence)

            if isinstance(candidate.raw, dict):
                candidate.raw["product_detail"] = {
                    "asin": product.get("asin") or asin,
                    "brand": product.get("brand"),
                    "dimensions": product.get("dimensions"),
                    "feature_bullets": product.get("feature_bullets") or [],
                    "specifications": product.get("specifications") or [],
                    "images": [
                        img.get("link")
                        for img in (product.get("images") or [])
                        if isinstance(img, dict) and img.get("link")
                    ],
                }

        await asyncio.gather(*(enrich_one(candidate) for candidate in candidates), return_exceptions=True)

    def _extract_dimensions_from_product(self, product: dict[str, Any]) -> dict[str, Any]:
        texts: list[str] = []

        if isinstance(product.get("dimensions"), str):
            texts.append(product.get("dimensions"))

        specs = product.get("specifications") or []
        if isinstance(specs, list):
            for spec in specs:
                if not isinstance(spec, dict):
                    continue
                name = str(spec.get("name") or "").lower()
                value = str(spec.get("value") or "").strip()
                if not value:
                    continue
                if any(token in name for token in ("dimension", "width", "height", "depth", "length", "size")):
                    texts.append(value)

        bullets = product.get("feature_bullets") or []
        if isinstance(bullets, list):
            texts.extend([item for item in bullets if isinstance(item, str)])

        for text in texts:
            dims = extract_dimensions_from_text(text)
            if dims:
                dims["source"] = "rainforest:product_detail"
                dims["confidence"] = 0.92 if text == product.get("dimensions") else 0.78
                return dims
        return {}

    def _dedupe_candidates(self, candidates: list[ProductCandidate]) -> list[ProductCandidate]:
        out: list[ProductCandidate] = []
        seen_keys: set[str] = set()
        for candidate in candidates:
            asin = ""
            if isinstance(candidate.raw, dict):
                asin = str(candidate.raw.get("asin") or "").strip()
            key = asin or candidate.product_url
            if not key or key in seen_keys:
                continue
            seen_keys.add(key)
            out.append(candidate)
        return out

    def _demo_candidates(self, query: str, *, limit: int) -> list[ProductCandidate]:
        return [
            ProductCandidate(
                title=f"Amazon demo result for {query}",
                platform="amazon",
                product_url="https://www.amazon.com/",
                image_url=None,
                price_cny=None,
                raw={"demo": True},
            )
            for _ in range(limit)
        ]


_service: Optional[ProductSearchService] = None


def get_product_search_service() -> ProductSearchService:
    global _service
    if _service is None:
        _service = ProductSearchService()
    return _service