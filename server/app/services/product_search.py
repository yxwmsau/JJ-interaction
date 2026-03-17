from __future__ import annotations

import asyncio
import json
import re
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Optional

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
_DIMENSION_2D_RE = re.compile(
    r"(?P<a>\d+(?:\.\d+)?)\s*[x×]\s*(?P<b>\d+(?:\.\d+)?)(?:\s*(?P<unit>cm|centimeters?|inches?|inch|in))?",
    re.IGNORECASE,
)
_NAMED_DIMENSION_RES = {
    "width_cm": re.compile(r"(?:width|wide|宽)\s*[:：]?\s*(?P<v>\d+(?:\.\d+)?)\s*(?P<unit>cm|centimeters?|inches?|inch|in)", re.IGNORECASE),
    "height_cm": re.compile(r"(?:height|高)\s*[:：]?\s*(?P<v>\d+(?:\.\d+)?)\s*(?P<unit>cm|centimeters?|inches?|inch|in)", re.IGNORECASE),
    "depth_cm": re.compile(r"(?:depth|length|deep|深)\s*[:：]?\s*(?P<v>\d+(?:\.\d+)?)\s*(?P<unit>cm|centimeters?|inch|in)", re.IGNORECASE),
}


def _unit_to_cm(value: float, unit: Optional[str]) -> float:
    if not unit:
        return round(value, 2)
    if unit.lower().startswith("in"):
        return round(value * INCH_TO_CM, 2)
    return round(value, 2)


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


class ProductSearchService:
    """Amazon-only search backed by Rainforest API."""

    def __init__(self):
        self.provider = (getattr(settings, "product_search_provider", "auto") or "auto").lower()
        self.timeout_s = getattr(settings, "product_search_timeout_s", 20)
        self.rainforest_api_key = getattr(settings, "rainforest_api_key", "")
        self.rainforest_base_url = getattr(settings, "rainforest_base_url", "https://api.rainforestapi.com/request")
        self.amazon_domain = getattr(settings, "rainforest_amazon_domain", "amazon.com")
        self.max_detail_requests = max(1, int(getattr(settings, "rainforest_max_detail_requests", 8)))
        self.rainforest_fallback_artifact_dir = (
            getattr(settings, "rainforest_fallback_artifact_dir", "") or ""
        ).strip()

    def _has_rainforest(self) -> bool:
        return bool(self.rainforest_api_key)

    async def search(self, query: str, *, limit: int = 5) -> list[ProductCandidate]:
        query = (query or "").strip()
        if not query:
            return []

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

    def _fallback_artifact_dir(self) -> Path:
        if self.rainforest_fallback_artifact_dir:
            return Path(self.rainforest_fallback_artifact_dir)
        # server/app/services/product_search.py -> ... -> repo root
        return Path(__file__).resolve().parents[3] / "outputs" / "phase1" / "20260315T063150Z_39ef2f5ed6767cc7"

    def _load_cached_candidates(self, *, limit: int) -> list[ProductCandidate]:
        artifact_dir = self._fallback_artifact_dir()
        rec_path = artifact_dir / "recommendations.json"
        if not rec_path.exists():
            logger.warning(f"Cached phase1 artifact missing: {rec_path}")
            return []

        try:
            payload = json.loads(rec_path.read_text(encoding="utf-8"))
        except Exception as e:
            logger.warning(f"Failed to load cached phase1 artifact {rec_path}: {e}")
            return []

        items = payload.get("candidates") if isinstance(payload, dict) else None
        if not isinstance(items, list):
            logger.warning(f"Cached phase1 artifact has invalid candidates format: {rec_path}")
            return []

        candidates: list[ProductCandidate] = []
        for item in items:
            if not isinstance(item, dict):
                continue

            title = str(item.get("title") or "").strip()
            product_url = str(item.get("product_url") or "").strip()
            if not title or not product_url:
                continue

            dims = item.get("dimensions") if isinstance(item.get("dimensions"), dict) else {}
            price = item.get("price_cny")
            price_value = float(price) if isinstance(price, (int, float)) else None

            candidates.append(
                ProductCandidate(
                    title=title,
                    platform=str(item.get("platform") or "amazon").strip() or "amazon",
                    product_url=product_url,
                    image_url=(str(item.get("image_url") or "").strip() or None),
                    price_cny=price_value,
                    raw={
                        "cached": True,
                        "cached_artifact": str(rec_path),
                        "local_image_path": item.get("local_image_path"),
                    },
                    width_cm=dims.get("width_cm") if isinstance(dims.get("width_cm"), (int, float)) else None,
                    height_cm=dims.get("height_cm") if isinstance(dims.get("height_cm"), (int, float)) else None,
                    depth_cm=dims.get("depth_cm") if isinstance(dims.get("depth_cm"), (int, float)) else None,
                    dimension_source=(str(dims.get("source") or "").strip() or "cached:phase1"),
                    dimension_confidence=dims.get("confidence") if isinstance(dims.get("confidence"), (int, float)) else None,
                )
            )
            if len(candidates) >= limit:
                break

        if candidates:
            logger.info(f"Loaded {len(candidates)} candidates from cached phase1 artifact: {artifact_dir}")
        return candidates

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
            product_url = str(item.get("link") or "").strip()
            asin = str(item.get("asin") or "").strip()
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
                    raw={"asin": asin, "search_result": item, "price": price_info},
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