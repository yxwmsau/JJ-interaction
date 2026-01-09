"""
Depth Estimation Service (Depth Anything)
深度估计服务

技术: Depth Anything (已下载测试通过)
功能: 单目深度估计，用于AR遮挡
"""
from typing import Optional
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

    def load_model(self):
        """加载Depth Anything模型"""
        if self._loaded:
            return

        model_path = settings.depth_model
        logger.info(f"Loading Depth Anything model from: {model_path}")

        try:
            from transformers import pipeline

            self.pipe = pipeline(
                "depth-estimation",
                model=model_path,
                device=0 if self.device == "cuda" else -1,
            )

            self._loaded = True
            logger.info("Depth Anything model loaded successfully")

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
