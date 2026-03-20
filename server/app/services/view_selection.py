"""View arbitration service.

在 Zero123++ 与 LGM 之间增加一层轻量仲裁：
- 语义一致性：检测候选视图是否仍然像同一商品
- 几何一致性：结合 mask 与单目深度，筛掉体块明显失真的视图
"""

from __future__ import annotations

from dataclasses import dataclass, asdict
from itertools import combinations
from typing import Optional, List, Any
import io
import math

import numpy as np
import torch
import torch.nn.functional as F
from PIL import Image
from loguru import logger

from app.config import settings


@dataclass
class MaskStats:
    area_ratio: float
    bbox_area_ratio: float
    aspect_ratio: float
    centroid_x: float
    centroid_y: float
    complexity: float


@dataclass
class DepthStats:
    spread: float
    smoothness: float
    boundary_alignment: float
    histogram: list[float]


@dataclass
class ViewScore:
    index: int
    semantic_source_score: float
    semantic_group_score: float
    geometry_self_score: float
    geometry_group_score: float
    total_score: float
    passed_semantic: bool
    passed_geometry: bool
    keep: bool


class ViewSelectionService:
    """多视角候选仲裁服务"""

    def __init__(self):
        self.processor = None
        self.model = None
        self.device = settings.device if settings.device in {"cuda", "cpu", "mps"} else "cpu"
        self._loaded = False
        self._semantic_backend = "heuristic"

    def load_model(self):
        if self._loaded:
            return

        from transformers import AutoModel, AutoProcessor

        candidates = [
            str(settings.view_selector_semantic_model),
            str(settings.view_selector_semantic_fallback_model),
        ]
        last_error: Optional[Exception] = None
        for model_id in candidates:
            try:
                logger.info(f"Loading view selector semantic model: {model_id}")
                self.processor = AutoProcessor.from_pretrained(model_id, trust_remote_code=True)
                self.model = AutoModel.from_pretrained(model_id, trust_remote_code=True)
                if self.device in {"cuda", "mps"}:
                    self.model = self.model.to(self.device)
                self.model.eval()
                self._semantic_backend = "transformers"
                self._loaded = True
                logger.info(f"View selector semantic model loaded: {model_id}")
                return
            except Exception as exc:
                last_error = exc
                logger.warning(f"Semantic model load failed for {model_id}: {exc}")

        self._semantic_backend = "heuristic"
        self._loaded = True
        logger.warning(
            "Falling back to heuristic semantic features for view selection"
            + (f": {last_error}" if last_error else "")
        )

    @staticmethod
    def _open_image(image_bytes: bytes, mode: str = "RGB") -> Image.Image:
        return Image.open(io.BytesIO(image_bytes)).convert(mode)

    @staticmethod
    def _to_png_bytes(img: Image.Image) -> bytes:
        buffer = io.BytesIO()
        img.save(buffer, format="PNG")
        return buffer.getvalue()

    @staticmethod
    def _mask_edges(binary_mask: np.ndarray) -> np.ndarray:
        up = np.roll(binary_mask, 1, axis=0)
        down = np.roll(binary_mask, -1, axis=0)
        left = np.roll(binary_mask, 1, axis=1)
        right = np.roll(binary_mask, -1, axis=1)
        return binary_mask & (~(up & down & left & right))

    def _mask_stats(self, mask: np.ndarray) -> MaskStats:
        binary = mask > 0.5
        h, w = binary.shape
        area_ratio = float(binary.mean())

        ys, xs = np.where(binary)
        if xs.size == 0 or ys.size == 0:
            return MaskStats(0.0, 0.0, 1.0, 0.5, 0.5, 0.0)

        x0, x1 = int(xs.min()), int(xs.max())
        y0, y1 = int(ys.min()), int(ys.max())
        bw = max(1, x1 - x0 + 1)
        bh = max(1, y1 - y0 + 1)
        bbox_area_ratio = float((bw * bh) / float(w * h))
        aspect_ratio = float(bw / float(bh))
        centroid_x = float(xs.mean() / float(w))
        centroid_y = float(ys.mean() / float(h))
        edges = self._mask_edges(binary)
        perimeter = float(edges.sum())
        complexity = float((perimeter ** 2) / (binary.sum() + 1e-6))
        return MaskStats(area_ratio, bbox_area_ratio, aspect_ratio, centroid_x, centroid_y, complexity)

    def _depth_stats(self, depth: np.ndarray, mask: np.ndarray) -> DepthStats:
        binary = mask > 0.5
        fg = depth[binary]
        bins = max(8, int(settings.view_selector_depth_hist_bins))
        if fg.size < 16:
            return DepthStats(0.0, 1.0, 0.0, [0.0] * bins)

        fg = fg.astype(np.float32)
        p10, p90 = np.percentile(fg, [10, 90])
        spread = float(max(p90 - p10, 1.0))
        normalized = np.clip((fg - p10) / spread, 0.0, 1.0)
        hist, _ = np.histogram(normalized, bins=bins, range=(0.0, 1.0), density=True)

        depth_f = depth.astype(np.float32)
        gy, gx = np.gradient(depth_f)
        grad = np.hypot(gx, gy)

        edges = self._mask_edges(binary)
        interior = binary & (~edges)
        boundary_mean = float(grad[edges].mean()) if edges.any() else 0.0
        interior_mean = float(grad[interior].mean()) if interior.any() else 0.0
        boundary_alignment = float(np.clip(boundary_mean / (interior_mean + 1e-6), 0.0, 3.0) / 3.0)
        smoothness = float(1.0 / (1.0 + grad[binary].mean()))

        return DepthStats(spread, smoothness, boundary_alignment, hist.astype(np.float32).tolist())

    async def _extract_mask(self, image_bytes: bytes) -> np.ndarray:
        from app.services.background_removal import get_background_removal_service

        rgba = self._open_image(image_bytes, mode="RGBA")
        alpha = np.array(rgba.getchannel("A"), dtype=np.float32) / 255.0
        if alpha.max() - alpha.min() > 1e-3:
            return alpha

        service = get_background_removal_service()
        mask_bytes = await service.remove_background(image_bytes, return_mask=True)
        mask_img = self._open_image(mask_bytes, mode="L")
        return np.array(mask_img, dtype=np.float32) / 255.0

    async def _extract_depth(self, image_bytes: bytes) -> np.ndarray:
        from app.services.depth_estimation import get_depth_estimation_service

        service = get_depth_estimation_service()
        depth = await service.estimate_depth(image_bytes, return_numpy=True)
        return np.asarray(depth, dtype=np.float32)

    def _heuristic_embedding(self, image: Image.Image) -> np.ndarray:
        rgb = np.asarray(image.resize((128, 128), Image.Resampling.BILINEAR), dtype=np.float32) / 255.0
        hist_parts: list[np.ndarray] = []
        for channel in range(3):
            hist, _ = np.histogram(rgb[..., channel], bins=8, range=(0.0, 1.0), density=True)
            hist_parts.append(hist.astype(np.float32))
        feature = np.concatenate(hist_parts, axis=0)
        norm = np.linalg.norm(feature) + 1e-6
        return feature / norm

    def _embed_images(self, images: List[Image.Image]) -> np.ndarray:
        self.load_model()
        if self._semantic_backend != "transformers" or self.processor is None or self.model is None:
            return np.stack([self._heuristic_embedding(img) for img in images], axis=0)

        inputs = self.processor(images=images, return_tensors="pt")
        prepared_inputs: dict[str, Any] = {}
        for key, value in inputs.items():
            prepared_inputs[key] = value.to(self.device) if hasattr(value, "to") else value

        with torch.no_grad():
            if hasattr(self.model, "get_image_features"):
                feats = self.model.get_image_features(**prepared_inputs)
            else:
                outputs = self.model(**prepared_inputs)
                feats = getattr(outputs, "image_embeds", None)
                if feats is None:
                    feats = outputs.last_hidden_state[:, 0]
            feats = F.normalize(feats, dim=-1)
        return feats.detach().cpu().numpy().astype(np.float32)

    @staticmethod
    def _cosine(a: np.ndarray, b: np.ndarray) -> float:
        return float(np.dot(a, b) / ((np.linalg.norm(a) * np.linalg.norm(b)) + 1e-6))

    @staticmethod
    def _ratio_similarity(a: float, b: float) -> float:
        if a <= 0 or b <= 0:
            return 0.0
        return float(math.exp(-abs(math.log((a + 1e-6) / (b + 1e-6)))))

    @staticmethod
    def _centroid_similarity(a: MaskStats, b: MaskStats) -> float:
        dist = math.sqrt((a.centroid_x - b.centroid_x) ** 2 + (a.centroid_y - b.centroid_y) ** 2)
        return float(max(0.0, 1.0 - dist * 1.5))

    @staticmethod
    def _hist_intersection(a: list[float], b: list[float]) -> float:
        arr_a = np.asarray(a, dtype=np.float32)
        arr_b = np.asarray(b, dtype=np.float32)
        if arr_a.sum() <= 0 or arr_b.sum() <= 0:
            return 0.0
        arr_a = arr_a / (arr_a.sum() + 1e-6)
        arr_b = arr_b / (arr_b.sum() + 1e-6)
        return float(np.minimum(arr_a, arr_b).sum())

    def _geometry_self_score(self, source_mask: MaskStats, source_depth: DepthStats, mask: MaskStats, depth: DepthStats) -> float:
        components = [
            self._ratio_similarity(mask.area_ratio, source_mask.area_ratio),
            self._ratio_similarity(mask.bbox_area_ratio, source_mask.bbox_area_ratio),
            self._ratio_similarity(mask.aspect_ratio, source_mask.aspect_ratio),
            self._ratio_similarity(mask.complexity, source_mask.complexity),
            self._ratio_similarity(max(depth.spread, 1e-3), max(source_depth.spread, 1e-3)),
            depth.smoothness,
            depth.boundary_alignment,
            self._centroid_similarity(mask, source_mask),
        ]
        return float(np.clip(np.mean(components), 0.0, 1.0))

    def _geometry_pair_score(self, mask_a: MaskStats, depth_a: DepthStats, mask_b: MaskStats, depth_b: DepthStats) -> float:
        components = [
            self._ratio_similarity(mask_a.area_ratio, mask_b.area_ratio),
            self._ratio_similarity(mask_a.aspect_ratio, mask_b.aspect_ratio),
            self._ratio_similarity(mask_a.complexity, mask_b.complexity),
            self._hist_intersection(depth_a.histogram, depth_b.histogram),
            self._ratio_similarity(max(depth_a.spread, 1e-3), max(depth_b.spread, 1e-3)),
            self._centroid_similarity(mask_a, mask_b),
        ]
        return float(np.clip(np.mean(components), 0.0, 1.0))

    def _diversity_score(self, indices: tuple[int, ...], total_count: int) -> float:
        if len(indices) <= 1 or total_count <= 1:
            return 0.0
        pair_distances = [abs(i - j) / float(total_count - 1) for i, j in combinations(indices, 2)]
        return float(np.mean(pair_distances))

    async def select_views(
        self,
        source_image_bytes: bytes,
        candidate_views: List[bytes],
        desired_count: Optional[int] = None,
    ) -> dict[str, Any]:
        if not candidate_views:
            raise ValueError("candidate_views is empty")

        if desired_count is None:
            desired_count = int(settings.view_selector_num_output_views)
        desired_count = max(1, int(desired_count))
        desired_count = min(desired_count, len(candidate_views))

        source_rgb = self._open_image(source_image_bytes, mode="RGB")
        candidate_rgbs = [self._open_image(view, mode="RGB") for view in candidate_views]
        embeddings = self._embed_images([source_rgb] + candidate_rgbs)
        source_embedding = embeddings[0]
        candidate_embeddings = embeddings[1:]

        source_mask_arr = await self._extract_mask(source_image_bytes)
        try:
            source_depth_arr = await self._extract_depth(source_image_bytes)
            depth_fallback = False
        except Exception as exc:
            logger.warning(f"Depth extraction unavailable for source image, fallback to neutral depth: {exc}")
            source_depth_arr = np.zeros_like(source_mask_arr, dtype=np.float32)
            depth_fallback = True
        source_mask_stats = self._mask_stats(source_mask_arr)
        source_depth_stats = self._depth_stats(source_depth_arr, source_mask_arr)

        mask_stats_list: list[MaskStats] = []
        depth_stats_list: list[DepthStats] = []
        for view_bytes in candidate_views:
            mask_arr = await self._extract_mask(view_bytes)
            if depth_fallback:
                depth_arr = np.zeros_like(mask_arr, dtype=np.float32)
            else:
                try:
                    depth_arr = await self._extract_depth(view_bytes)
                except Exception as exc:
                    logger.warning(f"Depth extraction unavailable for a candidate view, fallback to neutral depth: {exc}")
                    depth_arr = np.zeros_like(mask_arr, dtype=np.float32)
            mask_stats_list.append(self._mask_stats(mask_arr))
            depth_stats_list.append(self._depth_stats(depth_arr, mask_arr))

        semantic_source_scores = [self._cosine(source_embedding, emb) for emb in candidate_embeddings]
        pair_semantic = np.eye(len(candidate_views), dtype=np.float32)
        pair_geometry = np.eye(len(candidate_views), dtype=np.float32)
        for i, j in combinations(range(len(candidate_views)), 2):
            sem = self._cosine(candidate_embeddings[i], candidate_embeddings[j])
            geo = self._geometry_pair_score(mask_stats_list[i], depth_stats_list[i], mask_stats_list[j], depth_stats_list[j])
            pair_semantic[i, j] = pair_semantic[j, i] = sem
            pair_geometry[i, j] = pair_geometry[j, i] = geo

        individual_scores: list[ViewScore] = []
        semantic_threshold = float(settings.view_selector_semantic_threshold)
        geometry_threshold = float(settings.view_selector_geometry_threshold)
        for index in range(len(candidate_views)):
            semantic_group_score = float((pair_semantic[index].sum() - 1.0) / max(1, len(candidate_views) - 1))
            geometry_self_score = self._geometry_self_score(
                source_mask_stats,
                source_depth_stats,
                mask_stats_list[index],
                depth_stats_list[index],
            )
            geometry_group_score = float((pair_geometry[index].sum() - 1.0) / max(1, len(candidate_views) - 1))
            total = float(
                0.35 * semantic_source_scores[index]
                + 0.20 * semantic_group_score
                + 0.25 * geometry_self_score
                + 0.20 * geometry_group_score
            )
            passed_semantic = semantic_source_scores[index] >= semantic_threshold
            passed_geometry = geometry_self_score >= geometry_threshold
            individual_scores.append(
                ViewScore(
                    index=index,
                    semantic_source_score=float(semantic_source_scores[index]),
                    semantic_group_score=semantic_group_score,
                    geometry_self_score=geometry_self_score,
                    geometry_group_score=geometry_group_score,
                    total_score=total,
                    passed_semantic=passed_semantic,
                    passed_geometry=passed_geometry,
                    keep=False,
                )
            )

        passing_indices = [s.index for s in individual_scores if s.passed_semantic and s.passed_geometry]
        candidate_pool = passing_indices if len(passing_indices) >= desired_count else list(range(len(candidate_views)))

        best_subset: Optional[tuple[int, ...]] = None
        best_subset_score = -1e9
        pairwise_semantic_weight = float(settings.view_selector_pairwise_semantic_weight)
        pairwise_geometry_weight = float(settings.view_selector_pairwise_geometry_weight)
        diversity_weight = float(settings.view_selector_diversity_weight)
        for subset in combinations(candidate_pool, desired_count):
            indiv_mean = float(np.mean([individual_scores[i].total_score for i in subset]))
            sem_pairs = [pair_semantic[i, j] for i, j in combinations(subset, 2)]
            geo_pairs = [pair_geometry[i, j] for i, j in combinations(subset, 2)]
            sem_pair_mean = float(np.mean(sem_pairs)) if sem_pairs else 0.0
            geo_pair_mean = float(np.mean(geo_pairs)) if geo_pairs else 0.0
            diversity = self._diversity_score(subset, len(candidate_views))
            subset_score = (
                indiv_mean
                + pairwise_semantic_weight * sem_pair_mean
                + pairwise_geometry_weight * geo_pair_mean
                + diversity_weight * diversity
            )
            if subset_score > best_subset_score:
                best_subset = subset
                best_subset_score = subset_score

        if best_subset is None:
            ranked = sorted(individual_scores, key=lambda item: item.total_score, reverse=True)
            best_subset = tuple(sorted(score.index for score in ranked[:desired_count]))
            best_subset_score = float(np.mean([score.total_score for score in ranked[:desired_count]]))

        selected_indices = sorted(best_subset)
        for score in individual_scores:
            score.keep = score.index in selected_indices

        selection_mode = "filtered" if len(passing_indices) >= desired_count else "fail-open"
        return {
            "mode": selection_mode,
            "selected_indices": selected_indices,
            "selected_count": len(selected_indices),
            "desired_count": desired_count,
            "source_image_kept": False,
            "subset_score": best_subset_score,
            "scores": [asdict(score) for score in individual_scores],
            "semantic_backend": self._semantic_backend,
        }


_service: Optional[ViewSelectionService] = None


def get_view_selection_service() -> ViewSelectionService:
    global _service
    if _service is None:
        _service = ViewSelectionService()
    return _service