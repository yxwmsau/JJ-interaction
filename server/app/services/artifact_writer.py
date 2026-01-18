from __future__ import annotations

import hashlib
import json
import io
from dataclasses import asdict
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Optional
from urllib.parse import urlparse

import httpx
from loguru import logger
from PIL import Image

from app.config import settings


def _repo_root() -> Path:
    # server/app/services/artifact_writer.py -> server/app/services -> server/app -> server -> repo
    return Path(__file__).resolve().parents[3]


def _safe_id(b: bytes) -> str:
    return hashlib.sha256(b).hexdigest()[:16]


def _run_id() -> str:
    return datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")


class ArtifactWriter:
    """Writes Phase-1 artifacts for downstream modules.

    Output layout (repo-relative):
      outputs/phase1/<request_id>/
        request.json
        scene.jpg
        recommendations.json
        candidates/<n>.jpg (optional)

    Note: `outputs/` is already gitignored.
    """

    def __init__(self):
        self.base_dir = Path(getattr(settings, "artifact_base_dir", str(_repo_root() / "outputs")))

    def _append_history(self, event: dict[str, Any]) -> None:
        try:
            phase1_dir = self.base_dir / "phase1"
            phase1_dir.mkdir(parents=True, exist_ok=True)
            history_path = phase1_dir / "_history.jsonl"
            with history_path.open("a", encoding="utf-8") as f:
                f.write(json.dumps(event, ensure_ascii=False) + "\n")

            latest_path = phase1_dir / "_latest.json"
            latest_path.write_text(json.dumps(event, ensure_ascii=False, indent=2), encoding="utf-8")
        except Exception as e:
            logger.debug(f"Failed to append phase1 history: {e}")

    async def write_phase1(
        self,
        *,
        scene_image_bytes: bytes,
        voice_command: str,
        analysis: dict[str, Any],
        candidates: list[dict[str, Any]],
    ) -> dict[str, Any]:
        content_id = _safe_id(scene_image_bytes + voice_command.encode("utf-8", errors="ignore"))
        request_id = f"{_run_id()}_{content_id}"
        out_dir = self.base_dir / "phase1" / request_id
        cand_dir = out_dir / "candidates"
        cand_dir.mkdir(parents=True, exist_ok=True)

        (out_dir / "scene.jpg").write_bytes(scene_image_bytes)

        request_payload = {
            "request_id": request_id,
            "content_id": content_id,
            "created_at": datetime.now(timezone.utc).isoformat(),
            "voice_command": voice_command,
        }
        (out_dir / "request.json").write_text(
            json.dumps(request_payload, ensure_ascii=False, indent=2),
            encoding="utf-8",
        )

        # Download candidate images when possible (best-effort)
        downloaded: list[dict[str, Any]] = []
        download_report: list[dict[str, Any]] = []

        async def _get_image(client: httpx.AsyncClient, url: str) -> Optional[tuple[bytes, str]]:
            if not url:
                return None
            u = str(url).strip()
            if not u:
                return None
            if u.startswith("//"):
                u = "https:" + u
            if u.startswith("data:"):
                return None

            def _headers(with_referer: bool) -> dict[str, str]:
                h: dict[str, str] = {"User-Agent": "Mozilla/5.0 (RealityLink artifact-writer)"}
                if with_referer:
                    host = (urlparse(u).hostname or "").strip()
                    if host:
                        h["Referer"] = f"https://{host}/"
                        h["Origin"] = f"https://{host}"
                return h

            try:
                r = await client.get(u, headers=_headers(True))
                if r.status_code in (401, 403):
                    r = await client.get(u, headers=_headers(False))
                r.raise_for_status()
                ct = (r.headers.get("content-type") or "").lower()
                if ct and ("image" not in ct):
                    return None
                return (r.content, ct)
            except Exception:
                return None

        def _infer_ext(content_type: str, url: str) -> str:
            ct = (content_type or "").lower()
            if "image/png" in ct:
                return "png"
            if "image/webp" in ct:
                return "webp"
            if "image/jpeg" in ct or "image/jpg" in ct:
                return "jpg"
            # Fallback by URL path
            try:
                p = (urlparse(url).path or "").lower()
                for ext in (".jpg", ".jpeg", ".png", ".webp"):
                    if p.endswith(ext):
                        return ext.lstrip(".").replace("jpeg", "jpg")
            except Exception:
                pass
            return "jpg"

        def _maybe_convert_to_jpg(data: bytes, ext: str) -> tuple[bytes, str]:
            if ext != "webp":
                return data, ext
            try:
                img = Image.open(io.BytesIO(data)).convert("RGB")
                out = io.BytesIO()
                img.save(out, format="JPEG", quality=92)
                return out.getvalue(), "jpg"
            except Exception:
                return data, ext

        async with httpx.AsyncClient(timeout=20, follow_redirects=True, trust_env=False) as client:
            for idx, c in enumerate(candidates[:5]):
                img_url = c.get("image_url")
                local_rel = None
                if img_url:
                    try:
                        got = await _get_image(client, str(img_url))
                        if not got:
                            raise RuntimeError("download_failed")
                        data, content_type = got
                        # Determine extension and convert webp->jpg when possible.
                        # NOTE: We do a cheap HEAD first only when needed would add latency; infer from content.
                        # Here, we re-fetch headers by a lightweight GET already done inside _get_image.
                        # Use URL fallback; for better accuracy use response headers in _get_image in future.
                        ext = _infer_ext(content_type, str(img_url))
                        data, ext = _maybe_convert_to_jpg(data, ext)
                        local_path = cand_dir / f"{idx + 1}.{ext}"
                        local_path.write_bytes(data)
                        local_rel = str(local_path.relative_to(_repo_root())).replace("\\", "/")
                        download_report.append(
                            {
                                "index": idx + 1,
                                "image_url": str(img_url),
                                "ok": True,
                                "saved_as": str(local_path.relative_to(_repo_root())).replace("\\", "/"),
                                "bytes": len(data),
                                "ext": ext,
                            }
                        )
                    except Exception as e:
                        logger.debug(f"Candidate image download failed: {img_url} ({e})")
                        download_report.append(
                            {
                                "index": idx + 1,
                                "image_url": str(img_url) if img_url else "",
                                "ok": False,
                                "error": str(e),
                            }
                        )
                else:
                    download_report.append({"index": idx + 1, "image_url": "", "ok": False, "error": "missing_image_url"})

                c2 = dict(c)
                if local_rel:
                    c2["local_image_path"] = local_rel
                downloaded.append(c2)

        try:
            (out_dir / "download_report.json").write_text(
                json.dumps({"created_at": datetime.now(timezone.utc).isoformat(), "items": download_report}, ensure_ascii=False, indent=2),
                encoding="utf-8",
            )
        except Exception as e:
            logger.debug(f"Failed to write download_report.json: {e}")

        rec_payload = {
            "request_id": request_id,
            "analysis": analysis,
            "candidates": downloaded,
            "downstream_contract": {
                "candidate_count": 5,
                "fields": [
                    "title",
                    "platform",
                    "product_url",
                    "image_url",
                    "local_image_path",
                    "price_cny",
                    "dimensions",
                ],
            },
        }

        (out_dir / "recommendations.json").write_text(
            json.dumps(rec_payload, ensure_ascii=False, indent=2),
            encoding="utf-8",
        )

        self._append_history(
            {
                "type": "analyze",
                "request_id": request_id,
                "content_id": content_id,
                "created_at": request_payload["created_at"],
                "voice_command": voice_command,
                "analysis": analysis,
                "artifact_dir": str(out_dir.relative_to(_repo_root())).replace("\\", "/"),
                "top_candidates": [
                    {
                        "title": c.get("title"),
                        "platform": c.get("platform"),
                        "product_url": c.get("product_url"),
                        "image_url": c.get("image_url"),
                        "price_cny": c.get("price_cny"),
                    }
                    for c in (downloaded[:5] if isinstance(downloaded, list) else candidates[:5])
                ],
            }
        )

        return {
            "request_id": request_id,
            "artifact_dir": str(out_dir.relative_to(_repo_root())).replace("\\", "/"),
            "artifact_files": {
                "scene": str((out_dir / "scene.jpg").relative_to(_repo_root())).replace("\\", "/"),
                "request": str((out_dir / "request.json").relative_to(_repo_root())).replace("\\", "/"),
                "recommendations": str((out_dir / "recommendations.json").relative_to(_repo_root())).replace("\\", "/"),
                "download_report": str((out_dir / "download_report.json").relative_to(_repo_root())).replace("\\", "/"),
            },
        }

    async def write_search(
        self,
        *,
        query: str,
        request_payload: dict[str, Any],
        response_payload: dict[str, Any],
    ) -> dict[str, Any]:
        q = (query or "").strip()
        content_id = _safe_id(q.encode("utf-8", errors="ignore"))
        event_id = f"{_run_id()}_{content_id}"

        out_dir = self.base_dir / "phase1" / "search" / event_id
        img_dir = out_dir / "products"
        img_dir.mkdir(parents=True, exist_ok=True)

        created_at = datetime.now(timezone.utc).isoformat()
        req_path = out_dir / "search_request.json"
        resp_path = out_dir / "search_response.json"

        req_path.write_text(json.dumps({"created_at": created_at, **(request_payload or {})}, ensure_ascii=False, indent=2), encoding="utf-8")

        async def _get_image2(client: httpx.AsyncClient, url: str) -> Optional[tuple[bytes, str]]:
            if not url:
                return None
            u = str(url).strip()
            if not u:
                return None
            if u.startswith("//"):
                u = "https:" + u
            if u.startswith("data:"):
                return None

            def _headers(with_referer: bool) -> dict[str, str]:
                h: dict[str, str] = {"User-Agent": "Mozilla/5.0 (RealityLink artifact-writer)"}
                if with_referer:
                    host = (urlparse(u).hostname or "").strip()
                    if host:
                        h["Referer"] = f"https://{host}/"
                        h["Origin"] = f"https://{host}"
                return h

            try:
                r = await client.get(u, headers=_headers(True))
                if r.status_code in (401, 403):
                    r = await client.get(u, headers=_headers(False))
                r.raise_for_status()
                ct = (r.headers.get("content-type") or "").lower()
                if ct and ("image" not in ct):
                    return None
                return r.content, ct
            except Exception:
                return None

        def _infer_ext2(content_type: str, url: str) -> str:
            ct = (content_type or "").lower()
            if "image/png" in ct:
                return "png"
            if "image/webp" in ct:
                return "webp"
            if "image/jpeg" in ct or "image/jpg" in ct:
                return "jpg"
            try:
                p = (urlparse(url).path or "").lower()
                for ext in (".jpg", ".jpeg", ".png", ".webp"):
                    if p.endswith(ext):
                        return ext.lstrip(".").replace("jpeg", "jpg")
            except Exception:
                pass
            return "jpg"

        def _maybe_convert_to_jpg2(data: bytes, ext: str) -> tuple[bytes, str]:
            if ext != "webp":
                return data, ext
            try:
                img = Image.open(io.BytesIO(data)).convert("RGB")
                out = io.BytesIO()
                img.save(out, format="JPEG", quality=92)
                return out.getvalue(), "jpg"
            except Exception:
                return data, ext

        # Best-effort: download product images and annotate local paths
        resp = dict(response_payload or {})
        products = resp.get("products")
        download_report: list[dict[str, Any]] = []
        if isinstance(products, list):
            async with httpx.AsyncClient(timeout=15, follow_redirects=True) as client:
                for idx, p in enumerate(products[:10]):
                    if not isinstance(p, dict):
                        continue
                    img_url = p.get("image_url")
                    if not img_url:
                        download_report.append({"index": idx + 1, "image_url": img_url, "ok": False, "error": "missing_image_url"})
                        continue
                    try:
                        got = await _get_image2(client, str(img_url))
                        if not got:
                            raise RuntimeError("download_failed")
                        data, ct = got
                        ext = _infer_ext2(ct, str(img_url))
                        data, ext = _maybe_convert_to_jpg2(data, ext)
                        local_path = img_dir / f"{idx + 1}.{ext}"
                        local_path.write_bytes(data)
                        p["local_image_path"] = str(local_path.relative_to(_repo_root())).replace("\\", "/")
                        download_report.append(
                            {
                                "index": idx + 1,
                                "image_url": str(img_url),
                                "ok": True,
                                "saved_as": str(local_path.relative_to(_repo_root())).replace("\\", "/"),
                                "bytes": len(data),
                                "ext": ext,
                            }
                        )
                    except Exception as e:
                        logger.debug(f"Product image download failed: {img_url} ({e})")
                        download_report.append({"index": idx + 1, "image_url": str(img_url), "ok": False, "error": str(e)})

        # Always write a small report for debugging/downstream traceability.
        try:
            (out_dir / "download_report.json").write_text(
                json.dumps({"created_at": created_at, "items": download_report}, ensure_ascii=False, indent=2),
                encoding="utf-8",
            )
        except Exception as e:
            logger.debug(f"Failed to write download_report.json: {e}")

        resp_path.write_text(json.dumps(resp, ensure_ascii=False, indent=2), encoding="utf-8")

        self._append_history(
            {
                "type": "search",
                "event_id": event_id,
                "content_id": content_id,
                "created_at": created_at,
                "query": q,
                "artifact_dir": str(out_dir.relative_to(_repo_root())).replace("\\", "/"),
            }
        )

        return {
            "event_id": event_id,
            "artifact_dir": str(out_dir.relative_to(_repo_root())).replace("\\", "/"),
            "artifact_files": {
                "request": str(req_path.relative_to(_repo_root())).replace("\\", "/"),
                "response": str(resp_path.relative_to(_repo_root())).replace("\\", "/"),
            },
        }


_writer: Optional[ArtifactWriter] = None


def get_artifact_writer() -> ArtifactWriter:
    global _writer
    if _writer is None:
        _writer = ArtifactWriter()
    return _writer
