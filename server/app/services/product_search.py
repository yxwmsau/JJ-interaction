from __future__ import annotations

import asyncio
import hashlib
import json
import re
import io
import html as html_lib
from urllib.parse import urlparse
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from typing import Any, Optional

import httpx
from loguru import logger
from PIL import Image, ImageFilter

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
                    await self._enrich_candidates(official[:limit])
                    return official
            except Exception as e:
                logger.warning(f"Official search failed: {e}; falling back")

            if self.provider == "official":
                return self._demo_candidates(query, limit=limit)

        if self.provider in {"serpapi", "auto"} and self._has_serpapi():
            try:
                serp = await self._search_serpapi(query, limit=limit)
                # Enrich more than `limit` so we can filter out pages that don't yield usable images.
                await self._enrich_candidates(serp)

                def _norm_image_key(u: str) -> str:
                    s = (u or "").strip()
                    if not s:
                        return ""
                    if s.startswith("//"):
                        s = "https:" + s
                    # Strip query/fragment so cache-busters don't defeat dedup.
                    try:
                        p = urlparse(s)
                        s = p._replace(query="", fragment="").geturl()
                    except Exception:
                        pass
                    return s

                # If we still have too few usable images OR too many duplicates, expand from a JD item gallery:
                # duplicate a JD candidate with multiple distinct 360buyimg images.
                with_img_now = [c for c in serp if isinstance(c.image_url, str) and c.image_url.strip()]
                uniq_img_now = {
                    _norm_image_key(str(c.image_url))
                    for c in with_img_now
                    if isinstance(c.image_url, str) and _norm_image_key(c.image_url)
                }
                need_more = len(with_img_now) < limit
                too_many_dups = len(with_img_now) >= limit and len(uniq_img_now) < min(limit, len(with_img_now))
                if need_more or too_many_dups:
                    try:
                        need = max(limit - len(uniq_img_now), 0)
                        if need > 0:
                            extras = await self._expand_jd_gallery_candidates(serp, need)
                            if extras:
                                serp.extend(extras)
                    except Exception:
                        pass

                with_img = [c for c in serp if isinstance(c.image_url, str) and c.image_url.strip()]
                if with_img:
                    # Deduplicate by product URL + image URL to avoid returning the same photo repeatedly.
                    dedup: list[ProductCandidate] = []
                    seen_product_urls: set[str] = set()
                    seen_image_urls: set[str] = set()
                    for c in with_img:
                        pu = (c.product_url or "").strip()
                        ik = _norm_image_key(str(c.image_url or ""))
                        if not pu or pu in seen_product_urls:
                            continue
                        if not ik or ik in seen_image_urls:
                            continue
                        seen_product_urls.add(pu)
                        seen_image_urls.add(ik)
                        dedup.append(c)

                    # Prefer returning only items that have images; if too few, pad by duplicating
                    # the best image-bearing candidates so artifacts always include 5 real images.
                    out: list[ProductCandidate] = list(dedup)
                    if len(out) < limit:
                        i = 0
                        while len(out) < limit and dedup:
                            src = dedup[i % len(dedup)]
                            out.append(
                                ProductCandidate(
                                    title=(src.title or "商品").strip(),
                                    platform=(src.platform or "jd"),
                                    product_url=src.product_url,
                                    image_url=src.image_url,
                                    price_cny=src.price_cny,
                                    raw={"fallback": "pad_duplicate", "from": src.product_url},
                                    width_cm=src.width_cm,
                                    height_cm=src.height_cm,
                                    depth_cm=src.depth_cm,
                                    dimension_source=src.dimension_source,
                                    dimension_confidence=src.dimension_confidence,
                                )
                            )
                            i += 1
                    return out[:limit]
                return serp[:limit]
            except Exception as e:
                logger.warning(f"SerpAPI search failed: {e}; falling back to demo results")

        return self._demo_candidates(query, limit=limit)

    async def _expand_jd_gallery_candidates(self, candidates: list[ProductCandidate], need: int) -> list[ProductCandidate]:
        """If we can't find enough distinct products with images, pull multiple gallery images from a JD item page.

        This guarantees we can still write real product photos to artifacts/products for downstream 3D modules.
        """

        if need <= 0:
            return []

        # Prefer an existing JD item candidate.
        base: Optional[ProductCandidate] = None
        for c in candidates:
            u = (c.product_url or "").strip().lower()
            if "item.jd.com" in u and u.endswith(".html"):
                base = c
                break
        if base is None:
            return []

        product_url = (base.product_url or "").strip()
        if not product_url:
            return []

        pat = re.compile(r"(https?:)?//img\d+\.360buyimg\.com/[^\s\"']+\.(?:jpg|jpeg|png|webp)", re.IGNORECASE)

        def _jd_upgrade_size(u: str) -> str:
            s = (u or "").strip()
            if s.startswith("//"):
                s = "https:" + s
            # Upgrade common JD size variants to a larger one for modeling.
            s = re.sub(r"/s\d+x\d+_", "/s720x720_", s, flags=re.IGNORECASE)
            return s

        def _is_likely_product_image(u: str) -> bool:
            lu = (u or "").lower()
            if not lu:
                return False
            if any(k in lu for k in ("/cms/", "imagetools", "favicon", "sprite", "logo", "icon")):
                return False
            return True

        def _extract_image_list_urls(html: str) -> list[str]:
            # JD item page often contains a JS array like: imageList: ["//img...", ...]
            out: list[str] = []
            m = re.search(r"imageList\s*:\s*(\[[^\]]{10,}\])", html, flags=re.IGNORECASE | re.DOTALL)
            if not m:
                return out
            blob = m.group(1) or ""
            # Make it JSON-ish.
            blob = blob.replace("'", '"')
            try:
                arr = json.loads(blob)
            except Exception:
                return out
            if isinstance(arr, list):
                for x in arr:
                    if isinstance(x, str):
                        out.append(x)
            return out

        headers = {
            "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36",
            "Accept-Language": "zh-CN,zh;q=0.9,en;q=0.6",
        }

        async with httpx.AsyncClient(
            timeout=max(min(self.timeout_s, 30), 25),
            follow_redirects=True,
            headers=headers,
            trust_env=False,
        ) as client:
            r = await client.get(product_url)
            r.raise_for_status()
            html = r.text or ""

        urls: list[str] = []

        # 1) Prefer structured gallery list if present.
        for u in _extract_image_list_urls(html):
            u2 = _jd_upgrade_size(u)
            if _is_likely_product_image(u2):
                urls.append(u2)

        # 2) Fallback: regex over full HTML.
        for m in pat.finditer(html):
            u = _jd_upgrade_size(m.group(0) or "")
            if not _is_likely_product_image(u):
                continue
            lu = u.lower()
            # Prefer large variants.
            if "s720x720" in lu or "s800x800" in lu or "/n1/" in lu or "/n0/" in lu:
                urls.append(u)

        # If no large markers found, still collect any 360buyimg.
        if not urls:
            for m in pat.finditer(html):
                u = _jd_upgrade_size(m.group(0) or "")
                if _is_likely_product_image(u):
                    urls.append(u)

        # Dedup while keeping order.
        seen: set[str] = set()
        deduped: list[str] = []
        for u in urls:
            if not u or u in seen:
                continue
            seen.add(u)
            deduped.append(u)

        # Avoid reusing the same image URL already present.
        existing = {str(c.image_url).strip() for c in candidates if isinstance(c.image_url, str) and c.image_url.strip()}
        extras: list[ProductCandidate] = []
        for u in deduped:
            if u in existing:
                continue
            extras.append(
                ProductCandidate(
                    title=(base.title or "京东商品").strip(),
                    platform="jd",
                    product_url=base.product_url,
                    image_url=u,
                    price_cny=base.price_cny,
                    raw={"fallback": "jd_gallery", "source_product_url": base.product_url},
                    width_cm=base.width_cm,
                    height_cm=base.height_cm,
                    depth_cm=base.depth_cm,
                    dimension_source=base.dimension_source,
                    dimension_confidence=base.dimension_confidence,
                )
            )
            if len(extras) >= need:
                break
        return extras

    async def _enrich_candidates(self, candidates: list[ProductCandidate]) -> None:
        """Best-effort: fetch product pages to fill missing image_url / price_cny.

        This is mainly used when SerpAPI doesn't provide shopping thumbnails/prices (e.g., 400 on shopping engines).
        """

        if not candidates:
            return

        semaphore = asyncio.Semaphore(3)

        def _norm_img_url(u: str) -> Optional[str]:
            if not u:
                return None
            s = u.strip()
            if not s:
                return None
            if s.startswith("//"):
                s = "https:" + s
            return s

        def _extract_meta_images(html: str) -> list[str]:
            out: list[str] = []
            for pat in (
                re.compile(r'<meta[^>]+property="og:image"[^>]+content="([^"]+)"', re.IGNORECASE),
                re.compile(r"<meta[^>]+property='og:image'[^>]+content='([^']+)'", re.IGNORECASE),
                re.compile(r'<meta[^>]+name="twitter:image"[^>]+content="([^"]+)"', re.IGNORECASE),
                re.compile(r"<meta[^>]+name='twitter:image'[^>]+content='([^']+)'", re.IGNORECASE),
            ):
                for m in pat.finditer(html):
                    u = _norm_img_url(m.group(1))
                    if u:
                        out.append(u)
            return out

        def _extract_jsonld_images(html: str) -> list[str]:
            out: list[str] = []
            for m in re.finditer(
                r"<script[^>]+type=\"application/ld\+json\"[^>]*>(.*?)</script>",
                html,
                flags=re.IGNORECASE | re.DOTALL,
            ):
                blob = (m.group(1) or "").strip()
                if not blob:
                    continue
                try:
                    data = json.loads(blob)
                except Exception:
                    continue

                nodes = data if isinstance(data, list) else [data]
                for node in nodes:
                    if not isinstance(node, dict):
                        continue
                    # Some pages use @graph
                    if isinstance(node.get("@graph"), list):
                        nodes.extend([x for x in node.get("@graph") if isinstance(x, dict)])
                    t = str(node.get("@type") or "").lower()
                    if t and "product" not in t:
                        continue
                    imgs = node.get("image") or node.get("images")
                    if isinstance(imgs, str):
                        u = _norm_img_url(imgs)
                        if u:
                            out.append(u)
                    elif isinstance(imgs, list):
                        for x in imgs:
                            if isinstance(x, str):
                                u = _norm_img_url(x)
                                if u:
                                    out.append(u)
                            elif isinstance(x, dict) and isinstance(x.get("url"), str):
                                u = _norm_img_url(x.get("url"))
                                if u:
                                    out.append(u)
            return out

        def _extract_img_tags(html: str) -> list[str]:
            # Very lightweight fallback: grab a few likely product images.
            out: list[str] = []
            for m in re.finditer(r"<img[^>]+(?:src|data-src|data-original)=\"([^\"]+)\"", html, flags=re.IGNORECASE):
                u = _norm_img_url(m.group(1))
                if not u:
                    continue
                # Skip obvious non-product assets
                if any(k in u.lower() for k in ("sprite", "icon", "logo", "favicon")):
                    continue
                out.append(u)
                if len(out) >= 12:
                    break
            return out

        def _extract_cdn_images(html: str) -> list[str]:
            # Many e-commerce pages are JS-heavy and don't expose og:image.
            # We conservatively harvest CDN image URLs from embedded JSON/JS.
            out: list[str] = []
            pats = (
                # JD
                re.compile(r"(https?:)?//img\d+\.360buyimg\.com/[^\s\"']+\.(?:jpg|jpeg|png|webp)", re.IGNORECASE),
                # Taobao/Tmall CDN
                re.compile(r"(https?:)?//[^\s\"']*alicdn\.com/[^\s\"']+\.(?:jpg|jpeg|png|webp)", re.IGNORECASE),
                re.compile(r"(https?:)?//[^\s\"']*taobaocdn\.com/[^\s\"']+\.(?:jpg|jpeg|png|webp)", re.IGNORECASE),
            )
            for pat in pats:
                for m in pat.finditer(html):
                    u = _norm_img_url(m.group(0))
                    if not u:
                        continue
                    lu = u.lower()
                    if any(k in lu for k in ("sprite", "icon", "logo", "favicon")):
                        continue
                    out.append(u)
                    if len(out) >= 24:
                        return out
            return out

        def _dedup_keep_order(urls: list[str]) -> list[str]:
            seen: set[str] = set()
            out: list[str] = []
            for u in urls:
                if not u or u in seen:
                    continue
                seen.add(u)
                out.append(u)
            return out

        def _score_image_bytes(data: bytes) -> tuple[float, dict[str, Any]]:
            # Score for 3D modeling: high-res, clean/white background, low text/watermark.
            try:
                img = Image.open(io.BytesIO(data))
                img = img.convert("RGB")
            except Exception:
                return (0.0, {"reason": "decode_failed"})

            w, h = img.size
            if w < 320 or h < 320:
                return (0.0, {"reason": "too_small", "w": w, "h": h})

            # Downscale for analysis.
            thumb = img.copy()
            thumb.thumbnail((128, 128))

            # White background ratio (border sampling)
            px = thumb.load()
            tw, th = thumb.size
            border = max(2, min(8, tw // 16, th // 16))
            total = 0
            white = 0
            total_all = 0
            white_all = 0
            def is_white(rgb: tuple[int, int, int]) -> bool:
                r, g, b = rgb
                return r >= 240 and g >= 240 and b >= 240

            for y in range(th):
                for x in range(tw):
                    total_all += 1
                    if is_white(px[x, y]):
                        white_all += 1
                    if x < border or y < border or x >= tw - border or y >= th - border:
                        total += 1
                        if is_white(px[x, y]):
                            white += 1
            white_ratio = (white / total) if total else 0.0
            white_ratio_all = (white_all / total_all) if total_all else 0.0

            # Edge density proxy (text/watermark tends to increase edges)
            edges = thumb.convert("L").filter(ImageFilter.FIND_EDGES)
            # Mean intensity (0..255)
            hist = edges.histogram()
            mean = sum(i * c for i, c in enumerate(hist)) / max(1, sum(hist))
            edge_inv = 1.0 - min(mean / 60.0, 1.0)

            # Resolution score
            area = float(w * h)
            res_score = min(area / 2_000_000.0, 1.0)

            # Hard reject: looks like a non-white poster/scene image.
            if white_ratio < 0.25 and white_ratio_all < 0.18:
                return (0.0, {"reason": "low_white", "w": w, "h": h, "white_ratio": white_ratio, "white_ratio_all": white_ratio_all, "edge_mean": mean})

            score = 0.45 * res_score + 0.30 * white_ratio + 0.20 * white_ratio_all + 0.05 * edge_inv
            return (
                float(score),
                {
                    "w": w,
                    "h": h,
                    "white_ratio": white_ratio,
                    "white_ratio_all": white_ratio_all,
                    "edge_mean": mean,
                },
            )

        async def _fetch_bytes_limited(client: httpx.AsyncClient, url: str, *, max_bytes: int = 3_000_000) -> Optional[bytes]:
            try:
                host = (urlparse(url).hostname or "").strip()
                headers = {
                    "User-Agent": "Mozilla/5.0 (RealityLink enrich)",
                    "Accept": "image/*,*/*;q=0.8",
                }
                if host:
                    headers["Referer"] = f"https://{host}/"
                    headers["Origin"] = f"https://{host}"

                async with client.stream("GET", url, headers=headers) as r:
                    r.raise_for_status()
                    buf = bytearray()
                    async for chunk in r.aiter_bytes():
                        buf.extend(chunk)
                        if len(buf) > max_bytes:
                            return None
                    return bytes(buf)
            except Exception:
                return None

        async def _select_best_image(client: httpx.AsyncClient, product_url: str, html: str, fallback: Optional[str]) -> Optional[str]:
            urls = []
            urls.extend(_extract_cdn_images(html))
            urls.extend(_extract_jsonld_images(html))
            urls.extend(_extract_meta_images(html))
            urls.extend(_extract_img_tags(html))
            if fallback:
                urls.append(fallback)
            urls = _dedup_keep_order([u for u in urls if u])

            # Restrict candidate image hosts based on the product page host.
            try:
                ph = (urlparse(product_url).hostname or "").lower()

                def _host(u: str) -> str:
                    return (urlparse(u).hostname or "").lower()

                if "item.jd.com" in ph or ph.endswith(".jd.com") or ph.endswith("jd.com"):
                    urls = [u for u in urls if _host(u).endswith("360buyimg.com") or _host(u).endswith("jd.com")]
                elif "taobao" in ph or "tmall" in ph:
                    urls = [u for u in urls if any(_host(u).endswith(suf) for suf in ("alicdn.com", "taobaocdn.com", "taobao.com", "tmall.com"))]
            except Exception:
                pass

            def _url_rank(u: str) -> float:
                s = (u or "").lower()
                score = 0.0
                # Prefer explicit product image variants
                if "s800x800" in s:
                    score += 3.0
                if "s720x720" in s:
                    score += 2.5
                if "/n1/" in s or "/n0/" in s:
                    score += 1.2
                # Prefer common image formats
                if s.endswith(".jpg") or s.endswith(".jpeg"):
                    score += 1.0
                elif s.endswith(".png"):
                    score += 0.6
                elif s.endswith(".webp"):
                    score += 0.3
                # Penalize likely UI assets
                if any(k in s for k in ("sprite", "icon", "logo", "favicon", "/cms/")):
                    score -= 3.0
                return score

            urls.sort(key=_url_rank, reverse=True)

            # Prefer known product CDN hosts.
            def host_bonus(u: str) -> float:
                h = (urlparse(u).hostname or "").lower()
                if any(s in h for s in ("alicdn.com", "360buyimg.com", "jd.com", "taobao.com", "tmall.com")):
                    return 0.08
                return 0.0

            best_url = None
            best_score = 0.0
            best_bytes_url: Optional[str] = None
            best_bytes_len = 0
            first_ok_url: Optional[str] = None

            for u in urls[:8]:
                lu = u.lower()
                if any(k in lu for k in ("favicon", "logo", "sprite")):
                    continue
                # Common tiny/icon assets that are useless for modeling.
                if any(k in lu for k in ("-114-114", "imagetools", "/cms/", "tps/i", "tps/", "icon")):
                    continue
                data = await _fetch_bytes_limited(client, u)
                if not data:
                    continue

                score, meta = _score_image_bytes(data)
                reason = meta.get("reason") if isinstance(meta, dict) else None

                # Do not accept obviously non-white poster/scene images.
                # If every candidate is low quality, prefer returning None rather than a bad image.
                if score <= 0.0 and reason in {"low_white", "too_small"}:
                    continue

                if first_ok_url is None and len(data) >= 40_000:
                    first_ok_url = u

                if score <= 0.0 and isinstance(meta, dict) and meta.get("reason") == "decode_failed":
                    # If Pillow can't decode (often WebP), still keep a small score based on payload size.
                    # This lets us pick a likely real product image rather than ending up empty.
                    n = len(data)
                    if n >= 800_000:
                        score = 0.20
                    elif n >= 300_000:
                        score = 0.15
                    elif n >= 120_000:
                        score = 0.10
                    else:
                        score = 0.0
                score += host_bonus(u)
                if score > best_score:
                    best_score = score
                    best_url = u
                # Only keep a bytes-based fallback if it's not tiny.
                if len(data) >= 40_000 and len(data) > best_bytes_len:
                    best_bytes_len = len(data)
                    best_bytes_url = u

            return best_url or best_bytes_url or first_ok_url

        async def enrich_one(c: ProductCandidate) -> None:
            try:
                if isinstance(c.raw, dict) and c.raw.get("demo") is True:
                    return
            except Exception:
                pass
            url = (c.product_url or "").strip()
            if not url:
                return

            need_img = (not c.image_url) or ("google.com/s2/favicons" in (c.image_url or ""))
            need_price = c.price_cny is None or (isinstance(c.price_cny, (int, float)) and float(c.price_cny) <= 0)
            # If we already have a good CDN image, avoid extra page/image fetches.
            cur_img = (c.image_url or "").strip().lower()
            prefer_better_img = need_img or any(k in cur_img for k in ("gstatic.com", "googleusercontent.com", "serpapi.com", "tbn"))

            async with semaphore:
                try:
                    headers = {
                        "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36",
                        "Accept-Language": "zh-CN,zh;q=0.9,en;q=0.6",
                    }
                    async with httpx.AsyncClient(
                        timeout=max(min(self.timeout_s, 30), 25),
                        follow_redirects=True,
                        headers=headers,
                        trust_env=False,
                    ) as client:
                        r = await client.get(url)
                        r.raise_for_status()
                        html = r.text

                        img = None
                        if need_img or prefer_better_img:
                            img = await _select_best_image(client, url, html, c.image_url)

                        price = None
                        if need_price:
                            for pat in (
                                re.compile(r"property=\"og:price:amount\"[^>]+content=\"([^\"]+)\"", re.IGNORECASE),
                                re.compile(r"property='og:price:amount'[^>]+content='([^']+)'", re.IGNORECASE),
                                re.compile(r"itemprop=\"price\"[^>]+content=\"([^\"]+)\"", re.IGNORECASE),
                                re.compile(r"itemprop='price'[^>]+content='([^']+)'", re.IGNORECASE),
                                re.compile(r"￥\s*([0-9][0-9,]*(?:\.[0-9]+)?)"),
                                re.compile(r"¥\s*([0-9][0-9,]*(?:\.[0-9]+)?)"),
                            ):
                                m = pat.search(html)
                                if m:
                                    s = m.group(1).replace(",", "").strip()
                                    try:
                                        price = float(s)
                                    except Exception:
                                        price = None
                                    if price is not None:
                                        break

                        if img:
                            c.image_url = img
                        if need_price and price is not None:
                            c.price_cny = price
                except Exception:
                    return

        await asyncio.gather(*(enrich_one(c) for c in candidates), return_exceptions=True)

    async def _search_jd_web_fallback(self, query: str, *, limit: int) -> list[ProductCandidate]:
        """Fallback: scrape JD search result page to collect item.jd.com product URLs.

        This is used when SerpAPI returns too few JD item pages.
        """

        q = (query or "").strip()
        if not q:
            return []

        url = "https://search.jd.com/Search"
        params = {"keyword": q, "enc": "utf-8"}
        headers = {
            "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36",
            "Accept-Language": "zh-CN,zh;q=0.9,en;q=0.6",
        }

        async with httpx.AsyncClient(
            timeout=max(min(self.timeout_s, 30), 25),
            follow_redirects=True,
            headers=headers,
            trust_env=False,
        ) as client:
            r = await client.get(url, params=params)
            r.raise_for_status()
            html = r.text or ""

        # Try to capture title + sku together.
        pairs: list[tuple[str, str]] = []
        for m in re.finditer(r'title="([^"]+)"\s+href="//item\.jd\.com/(\d+)\.html"', html, flags=re.IGNORECASE):
            title = html_lib.unescape((m.group(1) or "").strip())
            sku = (m.group(2) or "").strip()
            if sku:
                pairs.append((title, sku))
            if len(pairs) >= limit:
                break

        if not pairs:
            # Fallback: just extract SKU ids.
            skus: list[str] = []
            for m in re.finditer(r'//item\.jd\.com/(\d+)\.html', html, flags=re.IGNORECASE):
                sku = (m.group(1) or "").strip()
                if sku and sku not in skus:
                    skus.append(sku)
                if len(skus) >= limit:
                    break
            pairs = [("京东商品", sku) for sku in skus]

        out: list[ProductCandidate] = []
        seen: set[str] = set()
        for title, sku in pairs:
            link = f"https://item.jd.com/{sku}.html"
            if link in seen:
                continue
            seen.add(link)
            out.append(
                ProductCandidate(
                    title=(title or "京东商品").strip(),
                    platform="jd",
                    product_url=link,
                    image_url=None,
                    price_cny=None,
                    raw={"fallback": "jd_web_search"},
                )
            )
            if len(out) >= limit:
                break
        return out

    async def _expand_jd_related_from_item_pages(self, seed_urls: list[str], *, limit: int) -> list[ProductCandidate]:
        """Discover more JD item pages by crawling a few accessible item pages.

        This avoids relying on JD search pages (often blocked) and works as long as item.jd.com pages are reachable.
        """

        seeds = [u for u in (seed_urls or []) if isinstance(u, str) and u.strip()]
        if not seeds or limit <= 0:
            return []

        sku_pat = re.compile(r"(?:https?:)?//item\.jd\.com/(\d+)\.html", re.IGNORECASE)
        headers = {
            "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36",
            "Accept-Language": "zh-CN,zh;q=0.9,en;q=0.6",
        }

        seen: set[str] = set()
        for u in seeds:
            m = sku_pat.search(u)
            if m:
                seen.add(f"https://item.jd.com/{m.group(1)}.html")

        discovered: list[ProductCandidate] = []
        queue: list[str] = list(seen)[:6]
        fetched = 0

        async with httpx.AsyncClient(
            timeout=max(min(self.timeout_s, 30), 25),
            follow_redirects=True,
            headers=headers,
            trust_env=False,
        ) as client:
            while queue and len(discovered) < limit and fetched < 6:
                cur = queue.pop(0)
                fetched += 1
                try:
                    r = await client.get(cur)
                    r.raise_for_status()
                    html = r.text or ""
                except Exception:
                    continue

                for m in sku_pat.finditer(html):
                    sku = (m.group(1) or "").strip()
                    if not sku:
                        continue
                    link = f"https://item.jd.com/{sku}.html"
                    if link in seen:
                        continue
                    seen.add(link)
                    discovered.append(
                        ProductCandidate(
                            title="京东商品",
                            platform="jd",
                            product_url=link,
                            image_url=None,
                            price_cny=None,
                            raw={"fallback": "jd_related"},
                        )
                    )
                    if len(discovered) >= limit:
                        break
                    if len(queue) < 6:
                        queue.append(link)

        return discovered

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
            if isinstance(pict_url, str) and pict_url.startswith("//"):
                pict_url = "https:" + pict_url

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
        # Bias toward *product detail pages* (list/brand pages rarely contain clean, single product images).
        # JD item pages are the most consistently scrapable for real product images.
        # Taobao/Tmall often require JS/cookies and yield no usable image URLs.
        q = f"{query}"
        want = max(limit * 4, 20)
        base_params = {
            "q": q,
            "api_key": self.serpapi_key,
            "hl": "zh-cn",
            "gl": "cn",
            "num": max(want, 30),
        }

        def _is_bad_image_url(u: str) -> bool:
            try:
                s = (u or "").strip().lower()
                if not s:
                    return True
                if "google.com/s2/favicons" in s:
                    return True
                host = (urlparse(s).hostname or "").lower()
                if host.endswith("serpapi.com"):
                    return True
                return False
            except Exception:
                return True

        def _pick_thumb(item: dict[str, Any]) -> Optional[str]:
            thumb = (
                item.get("thumbnail")
                or item.get("thumbnail_url")
                or item.get("thumbnailUrl")
                or item.get("image")
                or item.get("image_url")
                or item.get("img")
                or item.get("img_url")
            )
            if isinstance(thumb, dict):
                thumb = thumb.get("url")
            if isinstance(thumb, list):
                thumb = thumb[0] if thumb else None
            if isinstance(thumb, str) and thumb.strip():
                u = thumb.strip()
                if u.startswith("//"):
                    u = "https:" + u
                if _is_bad_image_url(u):
                    return None
                return u
            images = item.get("images")
            if isinstance(images, list) and images:
                first = images[0]
                if isinstance(first, str) and first.strip():
                    u = first.strip()
                    if u.startswith("//"):
                        u = "https:" + u
                    if _is_bad_image_url(u):
                        return None
                    return u
                if isinstance(first, dict) and isinstance(first.get("url"), str) and first.get("url").strip():
                    u = first.get("url").strip()
                    if u.startswith("//"):
                        u = "https:" + u
                    if _is_bad_image_url(u):
                        return None
                    return u
            return None

        def _parse_price(value: Any) -> Optional[float]:
            if value is None:
                return None
            if isinstance(value, (int, float)):
                return float(value)
            if isinstance(value, dict):
                # common: {"raw": 123.45} or {"value": 123.45} or {"extracted": 123.45}
                for k in ("extracted_price", "extracted", "raw", "value", "amount"):
                    if value.get(k) is not None:
                        return _parse_price(value.get(k))
                return None
            if isinstance(value, str):
                s = value.strip()
                if not s:
                    return None
                # Allow thousands separators like 1,299.00
                m = re.search(r"(\d[\d,]*\.?\d*)", s)
                if not m:
                    return None
                num = m.group(1).replace(",", "")
                try:
                    return float(num)
                except Exception:
                    return None
            return None

        def parse_shopping_results(data: dict[str, Any]) -> list[ProductCandidate]:
            # google_shopping provides `shopping_results` that usually include product thumbnails.
            results: list[ProductCandidate] = []
            for item in data.get("shopping_results", []) or []:
                if not isinstance(item, dict):
                    continue
                link = (
                    item.get("link")
                    or item.get("product_link")
                    or item.get("redirect_link")
                    or item.get("serpapi_product_api")
                )
                if not link:
                    continue

                # Keep only product detail pages.
                try:
                    host = (urlparse(link).hostname or "").lower()
                    path = (urlparse(link).path or "").lower()
                    if "item.jd.com" not in host:
                        continue
                    if not path.endswith(".html"):
                        continue
                except Exception:
                    continue

                title = (item.get("title") or item.get("name") or "").strip()
                platform = "jd"
                thumb = _pick_thumb(item)

                price = (
                    _parse_price(item.get("extracted_price"))
                    or _parse_price(item.get("extracted_price_cents"))
                    or _parse_price(item.get("price"))
                    or _parse_price(item.get("price_raw"))
                    or _parse_price(item.get("original_price"))
                )

                dims = extract_dimensions_from_text(title)

                results.append(
                    ProductCandidate(
                        title=title or "商品",
                        platform=platform,
                        product_url=str(link),
                        image_url=thumb,
                        price_cny=price,
                        raw=item,
                        width_cm=dims.get("width_cm"),
                        height_cm=dims.get("height_cm"),
                        depth_cm=dims.get("depth_cm"),
                        dimension_source=dims.get("source"),
                        dimension_confidence=dims.get("confidence"),
                    )
                )
                if len(results) >= want:
                    break
            return results

        def parse_organic_results(data: dict[str, Any]) -> list[ProductCandidate]:
            results: list[ProductCandidate] = []
            for item in data.get("organic_results", []) or []:
                link = item.get("link") or item.get("raw_url") or item.get("redirect_link")
                if not link:
                    continue

                # Keep only product detail pages.
                try:
                    host = (urlparse(link).hostname or "").lower()
                    path = (urlparse(link).path or "").lower()
                    if "item.jd.com" not in host:
                        continue
                    if not path.endswith(".html"):
                        continue
                except Exception:
                    continue

                title = item.get("title") or ""
                source = _normalize_platform(item.get("displayed_link") or link)
                thumb = _pick_thumb(item)

                price: Optional[float] = None
                # SerpAPI organic results sometimes include price in snippet/rich_snippet.
                snippet_text = ""
                if isinstance(item.get("snippet"), str):
                    snippet_text += " " + item.get("snippet")
                rich = item.get("rich_snippet")
                if rich is not None:
                    try:
                        snippet_text += " " + json.dumps(rich, ensure_ascii=False)
                    except Exception:
                        snippet_text += " " + str(rich)
                m = re.search(r"(?:¥|￥)\s*([0-9][0-9,]*(?:\.[0-9]+)?)", snippet_text)
                if m:
                    try:
                        price = float(m.group(1).replace(",", ""))
                    except Exception:
                        price = None

                dims = extract_dimensions_from_text(title)

                results.append(
                    ProductCandidate(
                        title=title.strip() or "商品",
                        platform=source,
                        product_url=link,
                        image_url=thumb,
                        price_cny=price,
                        raw=item,
                        width_cm=dims.get("width_cm"),
                        height_cm=dims.get("height_cm"),
                        depth_cm=dims.get("depth_cm"),
                        dimension_source=dims.get("source"),
                        dimension_confidence=dims.get("confidence"),
                    )
                )
                if len(results) >= want:
                    break
            return results

        async with httpx.AsyncClient(timeout=self.timeout_s, trust_env=False) as client:
            results: list[ProductCandidate] = []

            # 1) Prefer Google Shopping for real product thumbnails.
            try:
                params_shop = dict(base_params)
                # SerpAPI "google_shopping" frequently returns 400 depending on gl/hl.
                # Using google + tbm=shop is more stable and still yields shopping_results.
                params_shop["engine"] = "google"
                params_shop["tbm"] = "shop"
                r_shop = await client.get(url, params=params_shop)
                r_shop.raise_for_status()
                data_shop = r_shop.json()
                results = parse_shopping_results(data_shop)
                # If shopping tab returns nothing (site filters too strict), retry with plain query.
                if not results:
                    params_shop2 = dict(params_shop)
                    params_shop2["q"] = query
                    r_shop2 = await client.get(url, params=params_shop2)
                    r_shop2.raise_for_status()
                    data_shop2 = r_shop2.json()
                    results = parse_shopping_results(data_shop2)
            except Exception as e:
                logger.debug(f"SerpAPI google_shopping failed/skipped: {e}")

            # 2) Fallback to organic Google.
            if not results:
                params = dict(base_params)
                params["engine"] = "google"
                r = await client.get(url, params=params)
                r.raise_for_status()
                data = r.json()
                results = parse_organic_results(data)

            # 3) Fallback to Baidu if still empty.
            if not results:
                params2 = dict(base_params)
                params2["engine"] = "baidu"
                r2 = await client.get(url, params=params2)
                r2.raise_for_status()
                data2 = r2.json()
                results = parse_organic_results(data2)

            # 3.5) Fallback to Bing (often yields more JD item pages than Google in CN).
            if not results:
                try:
                    params_bing = dict(base_params)
                    params_bing["engine"] = "bing"
                    r_bing = await client.get(url, params=params_bing)
                    r_bing.raise_for_status()
                    data_bing = r_bing.json()
                    results = parse_organic_results(data_bing)
                except Exception as e:
                    logger.debug(f"SerpAPI bing fallback failed: {e}")

            # 4) If still too few, retry with JD-only query to maximize extractable images.
            jd_count = sum(1 for c in results if (c.platform or "").lower() == "jd")
            if jd_count < max(1, limit):
                try:
                    params3 = dict(base_params)
                    params3["engine"] = "google"
                    params3["q"] = f"{query} site:item.jd.com"
                    r3 = await client.get(url, params=params3)
                    r3.raise_for_status()
                    data3 = r3.json()
                    extra = parse_organic_results(data3)
                    # merge without duplicates by product_url
                    seen = {c.product_url for c in results if c.product_url}
                    for c in extra:
                        if not c.product_url or c.product_url in seen:
                            continue
                        seen.add(c.product_url)
                        results.append(c)
                        if len(results) >= want:
                            break
                except Exception as e:
                    logger.debug(f"SerpAPI JD-only retry failed: {e}")

            # 4.5) If we still don't have enough usable image URLs, use SerpAPI Google Images as a
            # best-effort source of product photos.
            try:
                with_img = [c for c in results if isinstance(c.image_url, str) and c.image_url.strip()]
                if len(with_img) < limit:
                    img_url = "https://serpapi.com/search.json"
                    params_img = dict(base_params)
                    params_img["engine"] = "google_images"
                    # Keep query short to avoid 400. Add a hint for product-style imagery.
                    q_img = (query or "").strip()
                    if len(q_img) > 64:
                        q_img = q_img[:64]
                    params_img["q"] = (q_img + " 白底 商品图").strip()
                    r_img = await client.get(img_url, params=params_img)
                    r_img.raise_for_status()
                    data_img = r_img.json() if r_img.content else {}
                    img_items = data_img.get("images_results") or data_img.get("image_results") or []

                    extras: list[ProductCandidate] = []
                    if isinstance(img_items, list):
                        for it in img_items:
                            if not isinstance(it, dict):
                                continue
                            original = it.get("original") or it.get("image") or it.get("thumbnail")
                            link = it.get("link") or it.get("source") or it.get("original")
                            title = it.get("title") or it.get("snippet") or "商品"
                            if not isinstance(original, str) or not original.strip():
                                continue
                            if not isinstance(link, str) or not link.strip():
                                link = original
                            dims = extract_dimensions_from_text(str(title))
                            extras.append(
                                ProductCandidate(
                                    title=str(title).strip() or "商品",
                                    platform=_normalize_platform(link),
                                    product_url=str(link).strip(),
                                    image_url=str(original).strip(),
                                    price_cny=None,
                                    raw={"fallback": "serpapi_google_images", "serpapi": it},
                                    width_cm=dims.get("width_cm"),
                                    height_cm=dims.get("height_cm"),
                                    depth_cm=dims.get("depth_cm"),
                                    dimension_source=dims.get("source"),
                                    dimension_confidence=dims.get("confidence"),
                                )
                            )
                            if len(extras) >= max(limit * 3, 20):
                                break

                    if extras:
                        seen = {c.product_url for c in results if c.product_url}
                        seen_img: set[str] = set()
                        for c in results:
                            if isinstance(c.image_url, str) and c.image_url.strip():
                                try:
                                    seen_img.add(urlparse(c.image_url)._replace(query="", fragment="").geturl())
                                except Exception:
                                    seen_img.add(c.image_url)
                        for c in extras:
                            if c.product_url and c.product_url in seen:
                                continue
                            ik = ""
                            try:
                                ik = urlparse(str(c.image_url))._replace(query="", fragment="").geturl()
                            except Exception:
                                ik = str(c.image_url or "")
                            if ik and ik in seen_img:
                                continue
                            if c.product_url:
                                seen.add(c.product_url)
                            if ik:
                                seen_img.add(ik)
                            results.append(c)
                            if len([x for x in results if isinstance(x.image_url, str) and x.image_url.strip()]) >= limit:
                                break
            except Exception as e:
                logger.debug(f"SerpAPI google_images fallback failed: {e}")

        # 5) If still too few, scrape JD search results to fill.
        if len(results) < limit:
            try:
                extra = await self._search_jd_web_fallback(query, limit=max(limit * 4, 20))
                seen = {c.product_url for c in results if c.product_url}
                for c in extra:
                    if not c.product_url or c.product_url in seen:
                        continue
                    seen.add(c.product_url)
                    results.append(c)
                    if len(results) >= want:
                        break
            except Exception as e:
                logger.debug(f"JD web fallback failed: {e}")

        # 6) If still too few, expand from a few JD item pages (recommendations) to discover more item URLs.
        if len(results) < limit:
            try:
                seeds = [c.product_url for c in results if isinstance(c.product_url, str) and "item.jd.com" in c.product_url]
                extra2 = await self._expand_jd_related_from_item_pages(seeds, limit=max(limit * 4, 20))
                seen = {c.product_url for c in results if c.product_url}
                for c in extra2:
                    if not c.product_url or c.product_url in seen:
                        continue
                    seen.add(c.product_url)
                    results.append(c)
                    if len(results) >= want:
                        break
            except Exception as e:
                logger.debug(f"JD related expansion failed: {e}")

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
