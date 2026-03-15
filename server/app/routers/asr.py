"""ASR (自动语音识别) Router

使用 DashScope qwen-audio 系列原生多模态 API 将上传的音频文件转录为文字。
注意：兼容 OpenAI 的端点不支持 audio_url，必须使用 DashScope 原生端点。
模型须在 DashScope 控制台开通后方可使用。
"""
import base64
import os

import httpx
from fastapi import APIRouter, File, HTTPException, UploadFile
from loguru import logger

from app.config import settings

router = APIRouter()

# DashScope 原生多模态生成接口（不走 compatible-mode，后者不支持 audio）
_DASHSCOPE_NATIVE_URL = (
    "https://dashscope.aliyuncs.com/api/v1/services/aigc/multimodal-generation/generation"
)

# 优先使用环境变量 ASR_MODEL；fallback 列表依次尝试
_ASR_MODEL_PRIMARY = os.getenv("ASR_MODEL", "qwen-audio-turbo")
_ASR_MODEL_FALLBACKS = [
    "qwen-audio-turbo",
    "qwen-audio-turbo-latest",
    "qwen-audio-chat",
    "qwen2-audio-instruct",
]
# 去重，保留顺序
_MODELS_TO_TRY = [_ASR_MODEL_PRIMARY] + [
    m for m in _ASR_MODEL_FALLBACKS if m != _ASR_MODEL_PRIMARY
]


def _build_payload(model: str, data_url: str) -> dict:
    return {
        "model": model,
        "input": {
            "messages": [
                {
                    "role": "user",
                    "content": [
                        {"audio": data_url},
                        {
                            "text": (
                                "请转写以上音频内容，只输出转写的文字，"
                                "不要任何解释、前缀或额外格式。"
                            )
                        },
                    ],
                }
            ]
        },
        "parameters": {"result_format": "message"},
    }


@router.post("/transcribe")
async def transcribe_audio(audio: UploadFile = File(...)):
    """接收音频文件 (m4a/mp4/wav/mp3)，通过 DashScope qwen-audio 转录为文字。

    Returns:
        {"text": "转录结果", "success": true}
    """
    audio_bytes = await audio.read()
    if not audio_bytes:
        raise HTTPException(status_code=400, detail="音频文件为空")

    content_type = audio.content_type or "audio/mp4"
    b64_audio = base64.b64encode(audio_bytes).decode()
    data_url = f"data:{content_type};base64,{b64_audio}"

    headers = {
        "Authorization": f"Bearer {settings.llm_api_key}",
        "Content-Type": "application/json",
    }

    logger.info(f"ASR: transcribing {len(audio_bytes)} bytes, content_type={content_type}")

    last_error = "未知错误"
    async with httpx.AsyncClient(timeout=30.0) as client:
        for model in _MODELS_TO_TRY:
            payload = _build_payload(model, data_url)
            try:
                resp = await client.post(_DASHSCOPE_NATIVE_URL, json=payload, headers=headers)
            except httpx.TimeoutException:
                raise HTTPException(status_code=504, detail="转录超时，请重试")
            except Exception as e:
                raise HTTPException(status_code=502, detail=f"转录服务异常: {e}")

            if resp.status_code == 200:
                try:
                    content = resp.json()["output"]["choices"][0]["message"]["content"]
                    if isinstance(content, list):
                        text = " ".join(
                            c.get("text", "") for c in content if isinstance(c, dict)
                        ).strip()
                    else:
                        text = str(content).strip()
                    logger.info(f"ASR: model={model}, result='{text}'")
                    return {"text": text, "success": True}
                except (KeyError, IndexError) as e:
                    raise HTTPException(status_code=502, detail=f"转录响应解析失败: {e}")

            body = resp.json() if resp.headers.get("content-type", "").startswith("application/json") else {}
            code = body.get("code", "")
            message = body.get("message", "").lower()
            # 模型未开通 / 不存在 → 尝试下一个
            if (
                code in ("BalanceError", "InvalidParameter")
                or "no suitable clusters" in message
                or "model not exist" in message
                or "not support" in message
            ):
                logger.warning(f"ASR: model={model} 不可用 ({code}: {body.get('message','')}), 尝试下一个")
                last_error = f"模型 {model} 未开通"
                continue

            # 其他错误直接报告
            logger.warning(f"ASR upstream error {resp.status_code}: {resp.text[:400]}")
            raise HTTPException(
                status_code=502, detail=f"转录上游错误: HTTP {resp.status_code}"
            )

    raise HTTPException(
        status_code=503,
        detail=(
            f"所有 ASR 模型均不可用（{last_error}）。"
            "请前往 DashScope 控制台 → 模型广场 → 搜索 'qwen-audio' → 开通后重试，"
            "或在 .env 中设置 ASR_MODEL 为已开通的模型名。"
        ),
    )
