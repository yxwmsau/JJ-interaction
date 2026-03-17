"""
Depth Estimation Service (Depth Anything)
深度估计服务

技术: Depth Anything (已下载测试通过)
功能: 单目深度估计，用于AR遮挡
"""
from typing import Optional
from pathlib import Path
from PIL import Image
import io
import numpy as np
import torch
from loguru import logger

from app.config import settings


class DepthEstimationService:
    """Depth Anything 深度估计服务"""

    def __init__(self):
        self.pipe = None
        self.device = settings.device
        self._loaded = False

    @staticmethod
    def _is_transformers_model_source(model_source: str) -> bool:
        path = Path(model_source)
        if path.exists():
            return (path / "config.json").exists()
        if path.is_absolute():
            return False
        return True

    def load_model(self):
        """加载Depth Anything模型"""
        if self._loaded:
            return

        try:
            from transformers import pipeline

            candidates = []
            primary = str(settings.depth_model)
            fallback = str(settings.depth_model_v2_small)
            hf_fallback = str(settings.depth_model_hf)
            repo_fallback = str(settings.depth_anything_3_model)

            for model_source in [primary, hf_fallback, repo_fallback, fallback]:
                if not model_source or model_source in candidates:
                    continue
                if not self._is_transformers_model_source(model_source):
                    logger.info(f"Skipping non-transformers depth model source: {model_source}")
                    continue
                candidates.append(model_source)

            if not candidates:
                raise RuntimeError("No compatible depth-estimation model source is configured")

            last_error = None
            for model_path in candidates:
                logger.info(f"Loading Depth Anything model from: {model_path}")
                try:
                    self.pipe = pipeline(
                        "depth-estimation",
                        model=model_path,
                        device=0 if self.device == "cuda" else -1,
                    )
                    self._loaded = True
                    logger.info("Depth Anything model loaded successfully")
                    return
                except Exception as inner_error:
                    last_error = inner_error
                    logger.warning(f"Depth model load failed for {model_path}: {inner_error}")

            if last_error is not None:
                raise last_error

        except Exception as e:
            logger.error(f"Failed to load Depth Anything model: {e}")
            raise

    async def estimate_depth(
        self,
        image_bytes: bytes,
        return_numpy: bool = False,
    ) -> bytes:
        """
        估计图像深度

        Args:
            image_bytes: 输入图像字节
            return_numpy: 是否返回numpy数组

        Returns:
            深度图PNG字节 (灰度图)
        """
        if not self._loaded:
            self.load_model()

        # Load image
        image = Image.open(io.BytesIO(image_bytes)).convert("RGB")
        original_size = image.size

        logger.info(f"Estimating depth for image: {original_size}")

        # Run depth estimation
        result = self.pipe(image)
        depth_image = result["depth"]

        # Resize to original size if needed
        if depth_image.size != original_size:
            depth_image = depth_image.resize(original_size, Image.BILINEAR)

        if return_numpy:
            return np.array(depth_image)

        # Save to bytes
        buffer = io.BytesIO()
        depth_image.save(buffer, format="PNG")
        return buffer.getvalue()

    def unload_model(self):
        """卸载模型释放显存"""
        if self.pipe is not None:
            del self.pipe
            self.pipe = None
            if self.device == "cuda":
                torch.cuda.empty_cache()
            elif self.device == "mps":
                torch.mps.empty_cache()
            self._loaded = False
            logger.info("Depth Anything model unloaded")


# Singleton instance
_service: Optional[DepthEstimationService] = None


def get_depth_estimation_service() -> DepthEstimationService:
    """获取深度估计服务单例"""
    global _service
    if _service is None:
        _service = DepthEstimationService()
    return _service
