from __future__ import annotations

import base64
from dataclasses import dataclass
from typing import Any, Optional

import httpx
from loguru import logger

from app.config import settings


@dataclass(frozen=True)
class LLMResponse:
    text: str
    raw: dict[str, Any]


class LLMClient:
    """OpenAI-compatible chat completions client.

    This intentionally supports multiple vendors (OpenAI/DeepSeek/Qwen/GLM/etc)
    as long as they expose an OpenAI-compatible endpoint.

    Configure via env vars (see Settings additions in config.py):
    - LLM_BASE_URL
    - LLM_API_KEY
    - LLM_MODEL
    """

    def __init__(self):
        self.base_url = getattr(settings, "llm_base_url", "").rstrip("/")
        self.api_key = getattr(settings, "llm_api_key", "")
        self.model = getattr(settings, "llm_model", "")
        self.timeout_s = getattr(settings, "llm_timeout_s", 60)
        self.supports_vision = getattr(settings, "llm_supports_vision", True)

    def enabled(self) -> bool:
        return bool(self.base_url and self.api_key and self.model)

    async def chat_json(
        self,
        *,
        prompt: str,
        image_bytes: Optional[bytes] = None,
        max_tokens: int = 800,
        temperature: float = 0.2,
    ) -> dict[str, Any]:
        """Send prompt (optionally with an image) and parse a JSON object.

        We do best-effort JSON extraction to be robust against vendors.
        """

        if not self.enabled():
            raise RuntimeError("LLM client is not configured: missing base_url/api_key/model")

        # 自动兼容 base_url 是否带 /v1，避免重复
        if self.base_url.endswith("/v1"):
            url = f"{self.base_url}/chat/completions"
        else:
            url = f"{self.base_url}/v1/chat/completions"
        headers = {
            "Authorization": f"Bearer {self.api_key}",
            "Content-Type": "application/json",
        }

        content: list[dict[str, Any]] = [{"type": "text", "text": prompt}]
        if image_bytes is not None and self.supports_vision:
            b64 = base64.b64encode(image_bytes).decode("ascii")
            content.insert(
                0,
                {
                    "type": "image_url",
                    "image_url": {"url": f"data:image/jpeg;base64,{b64}"},
                },
            )

        payload: dict[str, Any] = {
            "model": self.model,
            "messages": [
                {
                    "role": "user",
                    "content": content,
                }
            ],
            "temperature": temperature,
            "max_tokens": max_tokens,
            # Prefer JSON if vendor supports it.
            "response_format": {"type": "json_object"},
        }

        async with httpx.AsyncClient(timeout=self.timeout_s) as client:
            try:
                resp = await client.post(url, headers=headers, json=payload)
                resp.raise_for_status()
                data = resp.json()
            except httpx.HTTPStatusError as e:
                # Some OpenAI-compatible vendors do not support `response_format`.
                # Retry once without it to improve compatibility.
                status = getattr(e.response, "status_code", None)
                body = ""
                try:
                    body = e.response.text
                except Exception:
                    body = ""

                if status in {400, 422} and "response_format" in body:
                    payload2 = dict(payload)
                    payload2.pop("response_format", None)
                    logger.warning("LLM endpoint rejected response_format; retrying without it")
                    resp2 = await client.post(url, headers=headers, json=payload2)
                    resp2.raise_for_status()
                    data = resp2.json()
                else:
                    raise

        text = (
            data.get("choices", [{}])[0]
            .get("message", {})
            .get("content", "")
        )

        # Best-effort JSON parse
        import json

        try:
            return json.loads(text)
        except Exception:
            start = text.find("{")
            end = text.rfind("}") + 1
            if start >= 0 and end > start:
                try:
                    return json.loads(text[start:end])
                except Exception:
                    logger.warning("LLM returned non-JSON; falling back to empty object")
            return {}


_llm_client: Optional[LLMClient] = None


def get_llm_client() -> LLMClient:
    global _llm_client
    if _llm_client is None:
        _llm_client = LLMClient()
    return _llm_client
