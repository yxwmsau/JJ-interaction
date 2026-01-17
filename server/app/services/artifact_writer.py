from __future__ import annotations

import hashlib
import json
from dataclasses import asdict
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Optional

import httpx
from loguru import logger

from app.config import settings


def _repo_root() -> Path:
    # server/app/services/artifact_writer.py -> server/app/services -> server/app -> server -> repo
    return Path(__file__).resolve().parents[3]


def _safe_id(b: bytes) -> str:
    return hashlib.sha256(b).hexdigest()[:16]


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

    async def write_phase1(
        self,
        *,
        scene_image_bytes: bytes,
        voice_command: str,
        analysis: dict[str, Any],
        candidates: list[dict[str, Any]],
    ) -> dict[str, Any]:
        request_id = _safe_id(scene_image_bytes + voice_command.encode("utf-8", errors="ignore"))
        out_dir = self.base_dir / "phase1" / request_id
        cand_dir = out_dir / "candidates"
        cand_dir.mkdir(parents=True, exist_ok=True)

        (out_dir / "scene.jpg").write_bytes(scene_image_bytes)

        request_payload = {
            "request_id": request_id,
            "created_at": datetime.now(timezone.utc).isoformat(),
            "voice_command": voice_command,
        }
        (out_dir / "request.json").write_text(
            json.dumps(request_payload, ensure_ascii=False, indent=2),
            encoding="utf-8",
        )

        # Download candidate images when possible (best-effort)
        downloaded: list[dict[str, Any]] = []
        async with httpx.AsyncClient(timeout=15) as client:
            for idx, c in enumerate(candidates[:5]):
                img_url = c.get("image_url")
                local_rel = None
                if img_url:
                    try:
                        r = await client.get(img_url)
                        r.raise_for_status()
                        ext = "jpg"
                        local_path = cand_dir / f"{idx + 1}.{ext}"
                        local_path.write_bytes(r.content)
                        local_rel = str(local_path.relative_to(_repo_root())).replace("\\", "/")
                    except Exception as e:
                        logger.debug(f"Candidate image download failed: {img_url} ({e})")

                c2 = dict(c)
                if local_rel:
                    c2["local_image_path"] = local_rel
                downloaded.append(c2)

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

        return {
            "request_id": request_id,
            "artifact_dir": str(out_dir.relative_to(_repo_root())).replace("\\", "/"),
            "artifact_files": {
                "scene": str((out_dir / "scene.jpg").relative_to(_repo_root())).replace("\\", "/"),
                "request": str((out_dir / "request.json").relative_to(_repo_root())).replace("\\", "/"),
                "recommendations": str((out_dir / "recommendations.json").relative_to(_repo_root())).replace("\\", "/"),
            },
        }


_writer: Optional[ArtifactWriter] = None


def get_artifact_writer() -> ArtifactWriter:
    global _writer
    if _writer is None:
        _writer = ArtifactWriter()
    return _writer
