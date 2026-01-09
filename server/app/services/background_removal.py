"""
Background Removal Service (BiRefNet)
智能去背服务

技术: BiRefNet (已下载测试通过)
功能: 毫秒级背景移除，支持2K高分辨率
"""
from typing import Optional
from PIL import Image
import io
import numpy as np
import torch
from torchvision import transforms
from loguru import logger

from app.config import settings


class BackgroundRemovalService:
    """BiRefNet 背景移除服务"""

    def __init__(self):
        self.model = None
        self.transform = None
        self.device = settings.device
        self._loaded = False

    def load_model(self):
        """加载BiRefNet模型"""
        if self._loaded:
            return

        import os
        # Get absolute path
        model_path = settings.birefnet_model
        if not os.path.isabs(model_path):
            model_path = os.path.abspath(model_path)

        logger.info(f"Loading BiRefNet model from: {model_path}")

        try:
            from transformers import AutoModelForImageSegmentation

            self.model = AutoModelForImageSegmentation.from_pretrained(
                model_path,
                trust_remote_code=True,
                local_files_only=True,
            )

            # Move to device
            if self.device == "mps":
                self.model = self.model.to("mps")
            elif self.device == "cuda":
                self.model = self.model.cuda()
            else:
                self.model = self.model.cpu()

            self.model.eval()

            # Setup transform
            self.transform = transforms.Compose([
                transforms.Resize((1024, 1024)),
                transforms.ToTensor(),
                transforms.Normalize([0.485, 0.456, 0.406], [0.229, 0.224, 0.225])
            ])

            self._loaded = True
            logger.info("BiRefNet model loaded successfully")

        except Exception as e:
            logger.error(f"Failed to load BiRefNet model: {e}")
            raise

    async def remove_background(
        self,
        image_bytes: bytes,
        return_mask: bool = False,
    ) -> bytes:
        """
        移除图像背景

        Args:
            image_bytes: 输入图像字节
            return_mask: 是否返回mask而不是去背图

        Returns:
            去背后的PNG图像字节 (带Alpha通道)
        """
        if not self._loaded:
            self.load_model()

        # Load image
        image = Image.open(io.BytesIO(image_bytes)).convert("RGB")
        original_size = image.size

        logger.info(f"Processing image: {original_size}")

        # Transform
        input_tensor = self.transform(image).unsqueeze(0)

        if self.device == "mps":
            input_tensor = input_tensor.to("mps")
        elif self.device == "cuda":
            input_tensor = input_tensor.cuda()

        # Inference
        with torch.no_grad():
            output = self.model(input_tensor)

        # Get mask from output
        if isinstance(output, (list, tuple)):
            mask = output[-1]  # BiRefNet returns multiple scales, use last
        else:
            mask = output

        mask = torch.sigmoid(mask)
        mask = mask.squeeze().cpu().numpy()

        # Resize mask to original size
        mask_image = Image.fromarray((mask * 255).astype(np.uint8), mode="L")
        mask_image = mask_image.resize(original_size, Image.BILINEAR)

        if return_mask:
            buffer = io.BytesIO()
            mask_image.save(buffer, format="PNG")
            return buffer.getvalue()

        # Apply mask to original image
        result = Image.new("RGBA", original_size)
        result.paste(image, mask=mask_image)

        # Save to bytes
        buffer = io.BytesIO()
        result.save(buffer, format="PNG")
        return buffer.getvalue()

    def unload_model(self):
        """卸载模型释放显存"""
        if self.model is not None:
            del self.model
            self.model = None
            self.transform = None
            if self.device == "cuda":
                torch.cuda.empty_cache()
            elif self.device == "mps":
                torch.mps.empty_cache()
            self._loaded = False
            logger.info("BiRefNet model unloaded")


# Singleton instance
_service: Optional[BackgroundRemovalService] = None


def get_background_removal_service() -> BackgroundRemovalService:
    """获取背景移除服务单例"""
    global _service
    if _service is None:
        _service = BackgroundRemovalService()
    return _service
