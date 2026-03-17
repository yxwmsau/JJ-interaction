from __future__ import annotations

import hashlib
import json
import shutil
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Optional

from app.config import settings


def _now_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


def _repo_root() -> Path:
    # server/app/services/phase3_cache.py -> server/app/services -> server/app -> server -> repo
    return Path(__file__).resolve().parents[3]


class Phase3CacheService:
    def __init__(self) -> None:
        self.outputs_root = Path(getattr(settings, "artifact_base_dir", str(_repo_root() / "outputs"))).resolve()
        self.phase3_dir = self.outputs_root / "phase3"
        self.index_path = self.phase3_dir / "cache_index.json"
        self.phase3_dir.mkdir(parents=True, exist_ok=True)

    @staticmethod
    def hash_image(image_bytes: bytes) -> str:
        return hashlib.sha256(image_bytes).hexdigest()

    def build_cache_key(
        self,
        *,
        image_bytes: bytes,
        dimensions: dict[str, Optional[str]],
        engine: str,
        extra: dict[str, Any],
    ) -> str:
        payload = {
            "image_sha256": self.hash_image(image_bytes),
            "dimensions": {
                "width": (dimensions.get("width") or "").strip() if isinstance(dimensions.get("width"), str) else dimensions.get("width"),
                "height": (dimensions.get("height") or "").strip() if isinstance(dimensions.get("height"), str) else dimensions.get("height"),
                "length": (dimensions.get("length") or "").strip() if isinstance(dimensions.get("length"), str) else dimensions.get("length"),
            },
            "engine": engine,
            "extra": extra,
        }
        digest = hashlib.sha256(json.dumps(payload, ensure_ascii=False, sort_keys=True).encode("utf-8")).hexdigest()
        return digest[:24]

    def _read_index(self) -> dict[str, Any]:
        if not self.index_path.exists():
            return {"items": {}}
        try:
            return json.loads(self.index_path.read_text(encoding="utf-8"))
        except Exception:
            return {"items": {}}

    def _write_index(self, data: dict[str, Any]) -> None:
        self.phase3_dir.mkdir(parents=True, exist_ok=True)
        self.index_path.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")

    def get_cached_ply(self, cache_key: str) -> Optional[Path]:
        candidate = self.phase3_dir / cache_key / "model.ply"
        return candidate if candidate.exists() else None

    def record_hit(self, cache_key: str) -> None:
        index = self._read_index()
        item = (index.get("items") or {}).get(cache_key)
        if not isinstance(item, dict):
            return
        item["last_hit_at"] = _now_iso()
        item["hit_count"] = int(item.get("hit_count", 0)) + 1
        index.setdefault("items", {})[cache_key] = item
        self._write_index(index)

    def register_generated(
        self,
        *,
        cache_key: str,
        source_task_id: str,
        source_ply_path: Path,
        dimensions: dict[str, Optional[str]],
        image_sha256: str,
        image_url: Optional[str],
    ) -> Path:
        target_dir = self.phase3_dir / cache_key
        target_dir.mkdir(parents=True, exist_ok=True)
        target_ply = target_dir / "model.ply"
        shutil.copy2(source_ply_path, target_ply)

        meta = {
            "cache_key": cache_key,
            "source_task_id": source_task_id,
            "source_ply_path": str(source_ply_path),
            "target_ply_path": str(target_ply),
            "image_sha256": image_sha256,
            "image_url": image_url or "",
            "dimensions": dimensions,
            "created_at": _now_iso(),
        }
        (target_dir / "meta.json").write_text(json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")

        index = self._read_index()
        index.setdefault("items", {})[cache_key] = {
            "cache_key": cache_key,
            "ply_rel": str(target_ply.relative_to(self.outputs_root)).replace("\\", "/"),
            "source_task_id": source_task_id,
            "image_sha256": image_sha256,
            "dimensions": dimensions,
            "created_at": meta["created_at"],
            "last_hit_at": meta["created_at"],
            "hit_count": int(((index.get("items") or {}).get(cache_key) or {}).get("hit_count", 0)),
        }
        self._write_index(index)

        return target_ply


_service: Optional[Phase3CacheService] = None


def get_phase3_cache_service() -> Phase3CacheService:
    global _service
    if _service is None:
        _service = Phase3CacheService()
    return _service
