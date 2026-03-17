"""
Multi-view Generation Service (Zero123++)
多视角幻觉生成服务

技术: Zero123++ v1.2
功能: 单图生成6个正交视角图，补全背面视角
"""
from typing import Optional, List
from pathlib import Path
import json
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
        self._use_fallback = False
        self._fallback_reason: Optional[str] = None

    def load_model(self):
        """加载Zero123++模型"""
        if self._loaded:
            return

        # If we previously failed and switched to fallback, don't retry every request.
        if self._use_fallback:
            return

        logger.info(f"Loading Zero123++ model: {settings.zero123_model}")

        model_source = str(settings.zero123_model)
        local_model_dir = Path(model_source)

        def _resolve_zero123_custom_pipeline_source() -> Optional[str]:
            """Resolve where to load zero123++ custom pipeline code.

            Upstream zero123++ ships custom pipeline code separately via the
            `sudo-ai/zero123plus-pipeline` repo. Some local weight directories only
            contain the model weights/configs and therefore need this extra source.
            """

            if not local_model_dir.exists() or not local_model_dir.is_dir():
                return None

            local_inference = local_model_dir / "inference.py"
            if local_inference.exists():
                return str(local_inference)

            local_pipeline = local_model_dir / "diffusers-support"
            if local_pipeline.exists() and local_pipeline.is_dir():
                return str(local_pipeline)

            model_index = local_model_dir / "model_index.json"
            if model_index.exists():
                try:
                    data = json.loads(model_index.read_text(encoding="utf-8"))
                    repo_id = str(data.get("_name_or_path", "")).strip()
                except Exception as parse_err:
                    logger.warning(f"Failed to parse zero123 model_index.json: {parse_err}")

            hf_cache_root = Path.home() / ".cache" / "huggingface" / "hub"

            env_cache_root = None
            try:
                import os

                env_cache_root = os.getenv("HUGGINGFACE_HUB_CACHE")
                if not env_cache_root:
                    hf_home = os.getenv("HF_HOME")
                    if hf_home:
                        env_cache_root = str(Path(hf_home) / "hub")
            except Exception:
                env_cache_root = None

            if env_cache_root:
                hf_cache_root = Path(env_cache_root)

            repo_dir = hf_cache_root / "models--sudo-ai--zero123plus-pipeline"
            refs_main = repo_dir / "refs" / "main"
            if refs_main.exists():
                revision = refs_main.read_text(encoding="utf-8").strip()
                if revision:
                    cached_pipeline = repo_dir / "snapshots" / revision
                    if cached_pipeline.exists():
                        return str(cached_pipeline)

            snapshots_dir = repo_dir / "snapshots"
            if snapshots_dir.exists():
                snapshots = sorted([p for p in snapshots_dir.iterdir() if p.is_dir()])
                if snapshots:
                    return str(snapshots[-1])

            return "sudo-ai/zero123plus-pipeline"

        def _patch_zero123_encode_prompt_compat(pipeline) -> None:
            """Make older custom pipelines compatible with newer diffusers.

            The zero123plus repo's inference.py calls `self._encode_prompt(...)` and
            expects a tensor. Newer diffusers versions may route `_encode_prompt` via
            `encode_prompt()` and return tuples/None in some branches.
            """

            try:
                if getattr(getattr(pipeline, "__class__", None), "__name__", None) != "Zero123PlusPipeline":
                    return
                if not hasattr(pipeline, "encode_prompt"):
                    return

                import types
                import torch

                def _encode_prompt_compat(
                    self,
                    prompt,
                    device,
                    num_images_per_prompt,
                    do_classifier_free_guidance,
                    negative_prompt=None,
                    prompt_embeds=None,
                    negative_prompt_embeds=None,
                    lora_scale=None,
                ):
                    prompt_embeds_out, negative_prompt_embeds_out = self.encode_prompt(
                        prompt=prompt,
                        device=device,
                        num_images_per_prompt=num_images_per_prompt,
                        do_classifier_free_guidance=do_classifier_free_guidance,
                        negative_prompt=negative_prompt,
                        prompt_embeds=prompt_embeds,
                        negative_prompt_embeds=negative_prompt_embeds,
                        lora_scale=lora_scale,
                    )
                    if do_classifier_free_guidance:
                        if negative_prompt_embeds_out is None:
                            negative_prompt_embeds_out = torch.zeros_like(prompt_embeds_out)
                        return torch.cat([negative_prompt_embeds_out, prompt_embeds_out])
                    return prompt_embeds_out

                pipeline._encode_prompt = types.MethodType(_encode_prompt_compat, pipeline)
                logger.info("Patched Zero123++ _encode_prompt compatibility shim")
            except Exception as patch_err:
                logger.warning(f"Failed to patch Zero123++ encode_prompt compatibility: {patch_err}")

        try:
            from diffusers import DiffusionPipeline

            self.pipeline = DiffusionPipeline.from_pretrained(
                model_source,
                torch_dtype=torch.float16 if self.device == "cuda" else torch.float32,
                trust_remote_code=True,
            )

            # Enable memory optimizations
            if self.device == "cuda":
                # NOTE: Some custom pipelines (e.g., zero123plus inference.py) rely on
                # module.device properties during preprocessing. CPU offload can report
                # CPU while weights are temporarily on CUDA, causing device mismatch.
                self.pipeline = self.pipeline.to("cuda")
            else:
                self.pipeline = self.pipeline.to(self.device)

            _patch_zero123_encode_prompt_compat(self.pipeline)

            self._loaded = True
            logger.info("Zero123++ model loaded successfully")

        except Exception as e:
            msg = str(e)

            # If diffusers cannot find the pipeline class, try loading the repo-provided
            # custom pipeline implementation (the official zero123plus repo includes inference.py).
            if "Zero123PlusPipeline" in msg:
                try:
                    from diffusers import DiffusionPipeline

                    custom_pipeline_source = _resolve_zero123_custom_pipeline_source()
                    if custom_pipeline_source is None:
                        raise RuntimeError("Unable to resolve zero123++ custom pipeline source")

                    logger.info(
                        "Retrying Zero123++ load via custom_pipeline file: "
                        f"{custom_pipeline_source}"
                    )
                    self.pipeline = DiffusionPipeline.from_pretrained(
                        model_source,
                        custom_pipeline=custom_pipeline_source,
                        torch_dtype=torch.float16 if self.device == "cuda" else torch.float32,
                        trust_remote_code=True,
                    )

                    if self.device == "cuda":
                        self.pipeline = self.pipeline.to("cuda")
                    else:
                        self.pipeline = self.pipeline.to(self.device)

                    _patch_zero123_encode_prompt_compat(self.pipeline)

                    self._loaded = True
                    logger.info("Zero123++ model loaded successfully (custom pipeline)")
                    return
                except Exception as e2:
                    msg2 = str(e2)
                    logger.warning(
                        "Zero123++ custom pipeline load failed; falling back to synthetic multi-view views. "
                        f"Reason: {msg2}"
                    )
                    self._use_fallback = True
                    self._fallback_reason = msg2
                    return

            logger.error(f"Failed to load Zero123++ model: {e}")
            raise

    def _fallback_generate_views(self, image: Image.Image, num_views: int) -> List[bytes]:
        # Deterministic fake views: rotate around center.
        # This is NOT a real multi-view diffusion model output; it is used only when
        # Zero123++ cannot be loaded in offline environments.
        angles = [0]
        if num_views > 1:
            step = 360.0 / num_views
            angles = [i * step for i in range(num_views)]

        output_images: List[bytes] = []
        for a in angles:
            img = image.rotate(a, resample=Image.Resampling.BICUBIC, expand=False)
            buffer = io.BytesIO()
            img.save(buffer, format="PNG")
            output_images.append(buffer.getvalue())
        return output_images

    def _alpha_crop_and_square_pad(self, rgba: Image.Image) -> Image.Image:
        if rgba.mode != "RGBA":
            rgba = rgba.convert("RGBA")

        if not settings.zero123_alpha_crop:
            return rgba

        a = rgba.getchannel("A")
        bbox = a.point(lambda p: 255 if p >= int(settings.zero123_alpha_threshold) else 0).getbbox()
        if not bbox:
            return rgba

        x0, y0, x1, y1 = bbox
        w, h = rgba.size
        pad = int(max(x1 - x0, y1 - y0) * float(settings.zero123_crop_padding_ratio))
        x0 = max(0, x0 - pad)
        y0 = max(0, y0 - pad)
        x1 = min(w, x1 + pad)
        y1 = min(h, y1 + pad)
        cropped = rgba.crop((x0, y0, x1, y1))

        # pad to square (keep object centered)
        cw, ch = cropped.size
        side = max(cw, ch)
        square = Image.new("RGBA", (side, side), (0, 0, 0, 0))
        square.paste(cropped, ((side - cw) // 2, (side - ch) // 2))
        return square

    @staticmethod
    def _center_crop_square(img: Image.Image) -> Image.Image:
        w, h = img.size
        side = min(w, h)
        left = (w - side) // 2
        top = (h - side) // 2
        return img.crop((left, top, left + side, top + side))

    async def generate_views(
        self,
        image_bytes: bytes,
        num_views: int = 6,
        guidance_scale: Optional[float] = None,
        num_inference_steps: Optional[int] = None,
        prompt: Optional[str] = None,
        seed: Optional[int] = None,
    ) -> List[bytes]:
        """
        生成多视角图像

        Args:
            image_bytes: 输入图像字节 (建议去背后的图像)
            num_views: 生成视角数量 (默认6)
            guidance_scale: 引导强度
            num_inference_steps: 推理步数
            seed: 随机种子（None 表示随机）

        Returns:
            List of PNG image bytes for each view
        """
        if not self._loaded:
            self.load_model()

        if guidance_scale is None:
            guidance_scale = float(settings.zero123_guidance_scale)
        if num_inference_steps is None:
            num_inference_steps = int(settings.zero123_num_inference_steps)
        if prompt is None:
            prompt = str(settings.zero123_prompt)

        # Load image
        image_rgba = Image.open(io.BytesIO(image_bytes)).convert("RGBA")
        image_rgba = self._alpha_crop_and_square_pad(image_rgba)

        view_size = int(getattr(settings, "zero123_view_size", 256))
        target_size = (view_size, view_size)

        logger.info(f"Generating {num_views} views")

        if self._use_fallback or self.pipeline is None:
            views = self._fallback_generate_views(image_rgba.resize(target_size, Image.Resampling.LANCZOS), num_views=num_views)
            logger.info(f"Generated {len(views)} fallback view images")
            return views

        # Generate views
        pipeline_call_kwargs = {}
        if seed is not None:
            generator_device = "cuda" if self.device == "cuda" else "cpu"
            pipeline_call_kwargs["generator"] = torch.Generator(device=generator_device).manual_seed(int(seed))

        with torch.no_grad():
            try:
                # Zero123++ custom pipeline commonly returns a single mosaic image that
                # contains multiple views (e.g., 2x3 grid). Passing num_images_per_prompt
                # > 1 can break shapes depending on diffusers version/config.
                if getattr(getattr(self.pipeline, "__class__", None), "__name__", None) == "Zero123PlusPipeline":
                    # Compose on a neutral background; keep higher-res input for diffusion.
                    if image_rgba.mode == "RGBA":
                        bg = Image.new("RGB", image_rgba.size, (255, 255, 255))
                        bg.paste(image_rgba, mask=image_rgba.getchannel("A"))
                        image_for_model = bg
                    else:
                        image_for_model = image_rgba.convert("RGB")

                    result = self.pipeline(
                        image_for_model,
                        prompt=prompt,
                        guidance_scale=guidance_scale,
                        num_inference_steps=num_inference_steps,
                        num_images_per_prompt=1,
                        **pipeline_call_kwargs,
                    )
                else:
                    # Most diffusers pipelines support num_images_per_prompt
                    result = self.pipeline(
                        image_rgba.resize(target_size, Image.Resampling.LANCZOS),
                        guidance_scale=guidance_scale,
                        num_inference_steps=num_inference_steps,
                        num_images_per_prompt=num_views,
                        **pipeline_call_kwargs,
                    )
            except TypeError:
                # Some custom pipelines ignore/omit this arg and return a fixed set
                retry_kwargs = dict(pipeline_call_kwargs)
                retry_kwargs.pop("generator", None)
                result = self.pipeline(
                    image_rgba.resize(target_size, Image.Resampling.LANCZOS),
                    guidance_scale=guidance_scale,
                    num_inference_steps=num_inference_steps,
                    **retry_kwargs,
                )

        # Process output images
        output_images: List[bytes] = []
        images = list(getattr(result, "images", []) or [])

        # If the pipeline returns a single mosaic (common for Zero123++), split it.
        if (
            getattr(getattr(self.pipeline, "__class__", None), "__name__", None) == "Zero123PlusPipeline"
            and len(images) == 1
            and isinstance(images[0], Image.Image)
        ):
            mosaic = images[0]
            w, h = mosaic.size
            # Prefer layouts that evenly tile.
            candidates = [(2, 3), (3, 2)]
            cols, rows = max(
                (c for c in candidates if w % c[0] == 0 and h % c[1] == 0),
                key=lambda cr: cr[0] * cr[1],
                default=(2, 3),
            )
            tile_w, tile_h = w // cols, h // rows
            for r in range(rows):
                for c in range(cols):
                    crop = mosaic.crop((c * tile_w, r * tile_h, (c + 1) * tile_w, (r + 1) * tile_h))
                    crop = self._center_crop_square(crop)
                    crop = crop.resize(target_size, Image.Resampling.LANCZOS)
                    buffer = io.BytesIO()
                    crop.save(buffer, format="PNG")
                    output_images.append(buffer.getvalue())
            output_images = output_images[:num_views]
        else:
            for img in images:
                if not isinstance(img, Image.Image):
                    continue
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
