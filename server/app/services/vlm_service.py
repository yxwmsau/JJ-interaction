"""
VLM Service (Qwen2-VL)
视觉语言模型服务

技术: Qwen2-VL-2B (已下载测试通过)
功能: 多模态意图理解、环境分析、Query Rewrite
"""
from typing import Optional, Dict, Any
from PIL import Image
import io
import json
import torch
from loguru import logger

from app.config import settings


class VLMService:
    """Qwen2-VL 视觉语言模型服务"""

    def __init__(self):
        self.model = None
        self.processor = None
        self.device = settings.device
        self._loaded = False

    def load_model(self):
        """加载Qwen2-VL模型"""
        if self._loaded:
            return

        model_path = settings.qwen2vl_model
        logger.info(f"Loading Qwen2-VL model from: {model_path}")

        try:
            from transformers import Qwen2VLForConditionalGeneration, AutoProcessor

            self.processor = AutoProcessor.from_pretrained(model_path)
            self.model = Qwen2VLForConditionalGeneration.from_pretrained(
                model_path,
                torch_dtype=torch.float16 if self.device in ["cuda", "mps"] else torch.float32,
                device_map="auto" if self.device == "cuda" else None,
            )

            if self.device == "mps":
                self.model = self.model.to("mps")
            elif self.device == "cpu":
                self.model = self.model.to("cpu")

            self.model.eval()
            self._loaded = True
            logger.info("Qwen2-VL model loaded successfully")

        except Exception as e:
            logger.error(f"Failed to load Qwen2-VL model: {e}")
            raise

    def _generate(self, image: Optional[Image.Image], prompt: str, max_tokens: int = 512) -> str:
        """内部生成方法"""
        if image:
            messages = [
                {
                    "role": "user",
                    "content": [
                        {"type": "image", "image": image},
                        {"type": "text", "text": prompt},
                    ],
                }
            ]
        else:
            messages = [
                {
                    "role": "user",
                    "content": [{"type": "text", "text": prompt}],
                }
            ]

        text = self.processor.apply_chat_template(
            messages, tokenize=False, add_generation_prompt=True
        )

        if image:
            inputs = self.processor(
                text=[text], images=[image], padding=True, return_tensors="pt"
            )
        else:
            inputs = self.processor(
                text=[text], padding=True, return_tensors="pt"
            )

        if self.device == "mps":
            inputs = inputs.to("mps")
        elif self.device == "cuda":
            inputs = inputs.to("cuda")

        with torch.no_grad():
            generated_ids = self.model.generate(
                **inputs,
                max_new_tokens=max_tokens,
                do_sample=True,
                temperature=0.7,
            )

        output_text = self.processor.batch_decode(
            generated_ids[:, inputs.input_ids.shape[1]:],
            skip_special_tokens=True,
        )[0]

        return output_text

    async def analyze_environment(
        self,
        image_bytes: bytes,
        voice_command: str,
    ) -> Dict[str, Any]:
        """
        分析环境照片并理解用户意图
        """
        if not self._loaded:
            self.load_model()

        image = Image.open(io.BytesIO(image_bytes)).convert("RGB")

        prompt = f"""Analyze this room photo and the user's request. Return JSON only.

User request: "{voice_command}"

Return this JSON structure:
{{
    "space_constraints": {{"max_width_cm": 50, "max_height_cm": 200, "placement": "floor/wall/table"}},
    "lighting_features": {{"ambient_type": "warm/neutral/cool", "brightness": "low/medium/high"}},
    "style_detected": "modern/nordic/chinese/industrial",
    "structured_query": {{"category": "lamp/chair/table", "style": "modern", "color": ["black"], "material": ["metal"]}}
}}

JSON only:"""

        logger.info(f"Analyzing environment with command: {voice_command}")

        response = self._generate(image, prompt, max_tokens=300)

        # Parse JSON
        try:
            # Try to extract JSON from response
            start = response.find("{")
            end = response.rfind("}") + 1
            if start >= 0 and end > start:
                result = json.loads(response[start:end])
            else:
                result = self._get_default_analysis()
        except json.JSONDecodeError:
            logger.warning("Failed to parse VLM response as JSON")
            result = self._get_default_analysis()

        return result

    async def describe_image(
        self,
        image_bytes: bytes,
        prompt: str = "Describe this image in detail.",
    ) -> str:
        """
        描述图像内容
        """
        if not self._loaded:
            self.load_model()

        image = Image.open(io.BytesIO(image_bytes)).convert("RGB")
        response = self._generate(image, prompt, max_tokens=200)
        return response

    async def rewrite_query(
        self,
        raw_query: str,
        context: Optional[Dict] = None,
    ) -> Dict[str, Any]:
        """
        Query Rewrite - 将模糊指令转化为结构化搜索参数
        """
        if not self._loaded:
            self.load_model()

        prompt = f"""Convert this shopping query to structured search params. Return JSON only.

Query: "{raw_query}"
Context: {json.dumps(context, ensure_ascii=False) if context else "none"}

Return:
{{"keywords": ["keyword1"], "category": "category", "filters": {{"style": "style", "color": "color"}}}}

JSON:"""

        response = self._generate(None, prompt, max_tokens=150)

        try:
            start = response.find("{")
            end = response.rfind("}") + 1
            if start >= 0 and end > start:
                result = json.loads(response[start:end])
            else:
                result = {"keywords": [raw_query], "category": "unknown", "filters": {}}
        except json.JSONDecodeError:
            result = {"keywords": [raw_query], "category": "unknown", "filters": {}}

        return result

    def _get_default_analysis(self) -> Dict[str, Any]:
        """返回默认分析结果"""
        return {
            "space_constraints": {
                "max_width_cm": 50,
                "max_height_cm": 200,
                "placement": "floor",
            },
            "lighting_features": {
                "ambient_type": "neutral",
                "brightness": "medium",
            },
            "style_detected": "modern",
            "structured_query": {
                "category": "furniture",
                "style": "modern",
                "color": [],
                "material": [],
            },
        }

    def unload_model(self):
        """卸载模型释放显存"""
        if self.model is not None:
            del self.model
            del self.processor
            self.model = None
            self.processor = None
            if self.device == "cuda":
                torch.cuda.empty_cache()
            elif self.device == "mps":
                torch.mps.empty_cache()
            self._loaded = False
            logger.info("Qwen2-VL model unloaded")


# Singleton instance
_service: Optional[VLMService] = None


def get_vlm_service() -> VLMService:
    """获取VLM服务单例"""
    global _service
    if _service is None:
        _service = VLMService()
    return _service
