"""
Multi-view Generation Service (Zero123++)
多视角幻觉生成服务

技术: Zero123++ v1.2
功能: 单图生成6个正交视角图，补全背面视角
"""
from typing import Optional, List
from PIL import Image
import io
import torch
from loguru import logger

from app.config import settings


class MultiviewGenerationService:
    """Zero123++ 多视角生成服务"""

    def __init__(self):
        self.pipeline = None
        self.device = settings.device
        self._loaded = False

    def load_model(self):
        """加载Zero123++模型"""
        if self._loaded:
            return

        logger.info(f"Loading Zero123++ model: {settings.zero123_model}")

        try:
            from diffusers import DiffusionPipeline

            self.pipeline = DiffusionPipeline.from_pretrained(
                settings.zero123_model,
                torch_dtype=torch.float16 if self.device == "cuda" else torch.float32,
                trust_remote_code=True,
            ).to(self.device)

            # Enable memory optimizations
            if self.device == "cuda":
                self.pipeline.enable_model_cpu_offload()

            self._loaded = True
            logger.info("Zero123++ model loaded successfully")

        except Exception as e:
            logger.error(f"Failed to load Zero123++ model: {e}")
            raise

    async def generate_views(
        self,
        image_bytes: bytes,
        num_views: int = 6,
        guidance_scale: float = 3.0,
        num_inference_steps: int = 30,
    ) -> List[bytes]:
        """
        生成多视角图像

        Args:
            image_bytes: 输入图像字节 (建议去背后的图像)
            num_views: 生成视角数量 (默认6)
            guidance_scale: 引导强度
            num_inference_steps: 推理步数

        Returns:
            List of PNG image bytes for each view
        """
        if not self._loaded:
            self.load_model()

        # Load image
        image = Image.open(io.BytesIO(image_bytes)).convert("RGBA")

        # Resize to model expected size (typically 256x256 or 512x512)
        target_size = (256, 256)
        image = image.resize(target_size, Image.Resampling.LANCZOS)

        logger.info(f"Generating {num_views} views")

        # Generate views
        with torch.no_grad():
            result = self.pipeline(
                image,
                guidance_scale=guidance_scale,
                num_inference_steps=num_inference_steps,
            )

        # Process output images
        output_images = []
        for i, img in enumerate(result.images):
            buffer = io.BytesIO()
            img.save(buffer, format="PNG")
            output_images.append(buffer.getvalue())

        logger.info(f"Generated {len(output_images)} view images")
        return output_images

    def unload_model(self):
        """卸载模型释放显存"""
        if self.pipeline is not None:
            del self.pipeline
            torch.cuda.empty_cache()
            self._loaded = False
            logger.info("Zero123++ model unloaded")


# Singleton instance
_service: Optional[MultiviewGenerationService] = None


def get_multiview_service() -> MultiviewGenerationService:
    """获取多视角生成服务单例"""
    global _service
    if _service is None:
        _service = MultiviewGenerationService()
    return _service
