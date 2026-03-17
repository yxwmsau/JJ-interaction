"""ASR (自动语音识别) Router

使用 DashScope 官方文件转写流程：
1) 上传本地音频到 DashScope Files
2) 调用 Transcription.async_call 提交 fun-asr 任务
3) 调用 Transcription.wait 等待结果
4) 下载 transcription_url 并提取文本
"""
import asyncio
import os
import tempfile
from pathlib import Path

import httpx
from fastapi import APIRouter, File, HTTPException, UploadFile
from loguru import logger

try:
    from dashscope import Files
    from dashscope.audio.asr import Transcription
    _DASHSCOPE_AVAILABLE = True
except Exception:  # pragma: no cover - environment-dependent optional dependency
    Files = None
    Transcription = None
    _DASHSCOPE_AVAILABLE = False

from app.config import settings

router = APIRouter()

_ASR_MODEL = os.getenv("ASR_MODEL", "fun-asr")


def _pick_suffix(upload: UploadFile) -> str:
    name = upload.filename or ""
    suffix = Path(name).suffix.lower()
    if suffix:
        return suffix

    content_type = (upload.content_type or "").lower()
    mapping = {
        "audio/wav": ".wav",
        "audio/x-wav": ".wav",
        "audio/mpeg": ".mp3",
        "audio/mp3": ".mp3",
        "audio/mp4": ".m4a",
        "audio/aac": ".aac",
        "audio/flac": ".flac",
        "audio/ogg": ".ogg",
    }
    return mapping.get(content_type, ".wav")


def _extract_text_from_transcription(payload: dict) -> str:
    transcripts = payload.get("transcripts", []) if isinstance(payload, dict) else []
    parts = [
        item.get("text", "").strip()
        for item in transcripts
        if isinstance(item, dict) and item.get("text")
    ]
    return " ".join(p for p in parts if p).strip()


@router.post("/transcribe")
async def transcribe_audio(audio: UploadFile = File(...)):
    """接收音频文件 (m4a/mp4/wav/mp3)，通过 DashScope fun-asr 转录为文字。

    Returns:
        {"text": "转录结果", "success": true}
    """
    audio_bytes = await audio.read()
    if not audio_bytes:
        raise HTTPException(status_code=400, detail="音频文件为空")

    if not _DASHSCOPE_AVAILABLE:
        raise HTTPException(status_code=503, detail="ASR 依赖 dashscope 未安装，当前环境不可用")

    if not settings.llm_api_key:
        raise HTTPException(status_code=500, detail="未配置 LLM_API_KEY，无法调用 ASR 服务")

    suffix = _pick_suffix(audio)
    content_type = audio.content_type or "application/octet-stream"
    logger.info(f"ASR: transcribing {len(audio_bytes)} bytes, content_type={content_type}, model={_ASR_MODEL}")

    temp_path = ""
    try:
        with tempfile.NamedTemporaryFile(delete=False, suffix=suffix) as temp_file:
            temp_file.write(audio_bytes)
            temp_path = temp_file.name

        upload_resp = await asyncio.to_thread(
            Files.upload,
            file_path=temp_path,
            purpose="inference",
            api_key=settings.llm_api_key,
        )
        if upload_resp.status_code != 200:
            logger.warning(f"ASR upload failed: status={upload_resp.status_code}, message={upload_resp.message}")
            raise HTTPException(status_code=502, detail=f"ASR 文件上传失败: {upload_resp.message}")

        uploaded_files = (upload_resp.output or {}).get("uploaded_files", [])
        if not uploaded_files:
            raise HTTPException(status_code=502, detail="ASR 文件上传失败: 未返回 file_id")

        file_id = uploaded_files[0].get("file_id")
        if not file_id:
            raise HTTPException(status_code=502, detail="ASR 文件上传失败: file_id 为空")

        file_resp = await asyncio.to_thread(Files.get, file_id=file_id, api_key=settings.llm_api_key)
        if file_resp.status_code != 200:
            logger.warning(f"ASR file query failed: status={file_resp.status_code}, message={file_resp.message}")
            raise HTTPException(status_code=502, detail=f"ASR 文件信息查询失败: {file_resp.message}")

        file_url = (file_resp.output or {}).get("url", "")
        if not file_url:
            raise HTTPException(status_code=502, detail="ASR 文件信息查询失败: 未返回可用 URL")

        submit_resp = await asyncio.to_thread(
            Transcription.async_call,
            model=_ASR_MODEL,
            file_urls=[file_url],
            api_key=settings.llm_api_key,
        )
        if submit_resp.status_code != 200:
            if submit_resp.code == "BalanceError":
                raise HTTPException(status_code=503, detail=f"ASR 模型 {_ASR_MODEL} 当前不可用: {submit_resp.message}")
            raise HTTPException(status_code=502, detail=f"ASR 任务提交失败: {submit_resp.message}")

        task_id = (submit_resp.output or {}).get("task_id", "")
        if not task_id:
            raise HTTPException(status_code=502, detail="ASR 任务提交失败: 未返回 task_id")

        result_resp = await asyncio.to_thread(
            Transcription.wait,
            task=task_id,
            api_key=settings.llm_api_key,
        )
        if result_resp.status_code != 200:
            raise HTTPException(status_code=502, detail=f"ASR 任务执行失败: {result_resp.message}")

        results = (result_resp.output or {}).get("results", [])
        if not results:
            raise HTTPException(status_code=502, detail="ASR 无结果返回")

        transcription_url = results[0].get("transcription_url", "")
        if not transcription_url:
            raise HTTPException(status_code=502, detail="ASR 结果缺少 transcription_url")

        async with httpx.AsyncClient(timeout=30.0) as client:
            transcription_resp = await client.get(transcription_url)
            transcription_resp.raise_for_status()
            transcription_payload = transcription_resp.json()

        text = _extract_text_from_transcription(transcription_payload)
        if not text:
            raise HTTPException(status_code=502, detail="ASR 结果解析失败: 文本为空")

        logger.info(f"ASR: task={task_id}, result='{text}'")
        return {"text": text, "success": True}
    except HTTPException:
        raise
    except httpx.TimeoutException:
        raise HTTPException(status_code=504, detail="ASR 结果下载超时，请稍后重试")
    except Exception as e:
        logger.exception(f"ASR unexpected error: {e}")
        raise HTTPException(status_code=502, detail=f"ASR 服务异常: {e}")
    finally:
        if temp_path and os.path.exists(temp_path):
            try:
                os.remove(temp_path)
            except Exception:
                logger.warning(f"ASR 临时文件清理失败: {temp_path}")
