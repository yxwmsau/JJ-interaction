"""Gaussian Generation Service (LGM)

实现策略（单环境可复现）：
- server 进程不直接 import/加载 LGM 的重依赖
- 通过子进程调用 vendored 的 models/lgm/LGM-main 脚本生成真实 .ply

多视角入口：infer_from_views.py
- 输入：LGM 的 4 张输入视图（当前策略默认是 1 张原图锚点 + 3 张筛选后的生成视图）
- 输出：.ply
"""

from __future__ import annotations

from typing import Optional, List
from pathlib import Path
import asyncio
import os
import sys
from loguru import logger

from app.config import settings


class GaussianGenerationService:
    """LGM 3D高斯生成服务"""

    def __init__(self):
        self.device = settings.device
        self._loaded = False
        self.output_dir = str(Path(settings.model_base_path) / "outputs")
        Path(self.output_dir).mkdir(parents=True, exist_ok=True)

    def load_model(self):
        """标记可用（实际推理由子进程完成）"""
        if self._loaded:
            return

        lgm_root = Path(settings.lgm_root)
        infer_from_views_py = lgm_root / "infer_from_views.py"
        ckpt = Path(settings.lgm_checkpoint)

        if not infer_from_views_py.exists():
            raise FileNotFoundError(f"LGM infer_from_views.py not found: {infer_from_views_py}")
        if not ckpt.exists():
            raise FileNotFoundError(f"LGM checkpoint not found: {ckpt}")

        self._loaded = True
        logger.info(f"LGM subprocess backend ready: {infer_from_views_py}")

    def _resolve_python(self) -> str:
        if settings.lgm_python:
            return str(Path(settings.lgm_python))

        # Auto-detect the known local prefix env used to run LGM on Windows
        candidate = Path(settings.lgm_root) / ".conda" / "lgm" / "python.exe"
        if candidate.exists():
            return str(candidate)

        return sys.executable

    def _output_root_for_task(self, task_id: str) -> Path:
        root = Path(self.output_dir) / task_id
        root.mkdir(parents=True, exist_ok=True)
        return root

    async def _run_lgm_infer_from_views(
        self,
        multiview_images: List[bytes],
        task_id: str,
        view_indices: Optional[List[int]] = None,
        source_view_indices: Optional[List[int]] = None,
        fancy_video: bool = False,
    ) -> Path:
        """调用 LGM-main/infer_from_views.py 从外部多视角图生成 ply。"""
        lgm_root = Path(settings.lgm_root)
        python_exe = self._resolve_python()
        workspace = self._output_root_for_task(task_id)

        views_dir = workspace / "multiview"
        views_dir.mkdir(parents=True, exist_ok=True)
        for idx, view_bytes in enumerate(multiview_images):
            (views_dir / f"view_{idx:02d}.png").write_bytes(view_bytes)

        indices = view_indices or [0, 1, 2, 3]
        indices_arg = ",".join(str(i) for i in indices)

        cmd = [
            python_exe,
            "infer_from_views.py",
            "big",
            "--resume",
            str(Path(settings.lgm_checkpoint)),
            "--workspace",
            str(workspace),
            "--views_dir",
            str(views_dir),
            "--view_indices",
            indices_arg,
            "--output_name",
            task_id,
            "--composite_mode",
            "white",
        ]
        if fancy_video:
            cmd.append("--fancy_video")
        if source_view_indices:
            cmd.extend([
                "--source_view_indices",
                ",".join(str(i) for i in source_view_indices),
                "--source_num_views",
                "6",
            ])

        logger.info(f"Running LGM infer_from_views (subprocess): cwd={lgm_root}")
        logger.debug("Command: " + " ".join(cmd))

        # Windows Compatibility: asyncio.create_subprocess_exec/shell can be tricky on Windows (Proactor vs Selector loop).
        # We use strict list splitting for args.
        try:
            proc = await asyncio.create_subprocess_exec(
                cmd[0], *cmd[1:],
                cwd=str(lgm_root),
                stdout=asyncio.subprocess.PIPE,
                stderr=asyncio.subprocess.STDOUT,
                env={**os.environ},
            )
            stdout, _ = await proc.communicate()
        except NotImplementedError:
            # Fallback for Windows ProactorEventLoop issues or other loop types
            import subprocess
            logger.warning("asyncio.subprocess failed, falling back to sync subprocess.run (might block)")
            
            def run_sync():
                return subprocess.run(
                    cmd,
                    cwd=str(lgm_root),
                    capture_output=True,
                    text=True,
                    env={**os.environ},
                    check=False
                )
            
            # Offload to thread to avoid blocking main loop too much
            result = await asyncio.to_thread(run_sync)
            stdout = result.stdout.encode('utf-8') + result.stderr.encode('utf-8')
            proc = type('obj', (object,), {'returncode': result.returncode})()
        if stdout:
            logger.info(stdout.decode(errors="ignore")[-8000:])
        if proc.returncode != 0:
            raise RuntimeError(f"LGM infer_from_views failed with code {proc.returncode}")

        ply_path = workspace / f"{task_id}.ply"
        if not ply_path.exists():
            raise FileNotFoundError(f"LGM output PLY not found: {ply_path}")
        return ply_path

    @staticmethod
    def _parse_view_indices(value: str) -> List[int]:
        raw = (value or "").strip()
        if not raw:
            return [0, 1, 2, 3]
        parts = [p.strip() for p in raw.split(",") if p.strip()]
        indices = [int(p) for p in parts]
        if len(indices) != 4:
            raise ValueError(f"lgm_view_indices must contain 4 ints, got: {value}")
        return indices

    async def generate_gaussians(
        self,
        multiview_images: List[bytes],
        num_points: int = 100000,
        output_format: str = "ply",
        task_id: Optional[str] = None,
        source_view_indices: Optional[List[int]] = None,
    ) -> bytes:
        """
        从多视角图像生成3D高斯模型

        Args:
            multiview_images: 多视角图像字节列表 (来自Zero123++)
            num_points: 高斯球数量
            output_format: 输出格式 (ply/splat)

        Returns:
            3DGS模型文件字节
        """
        if not self._loaded:
            self.load_model()

        if output_format.lower() != "ply":
            raise ValueError(f"Unsupported output_format: {output_format}")
        if not multiview_images:
            raise ValueError("multiview_images is empty")

        effective_task_id = task_id or f"3dgs_{os.urandom(6).hex()}"

        # 如果上游已经完成输入组装并传入 4 张图，则直接按 0..3 送入 LGM。
        if len(multiview_images) == 4:
            indices = [0, 1, 2, 3]
        else:
            indices = self._parse_view_indices(getattr(settings, "lgm_view_indices", "0,1,2,3"))
        ply_path = await self._run_lgm_infer_from_views(
            multiview_images,
            task_id=effective_task_id,
            view_indices=indices,
            source_view_indices=source_view_indices,
            fancy_video=False,
        )
        ply_data = ply_path.read_bytes()
        logger.info(f"Generated 3DGS model: {len(ply_data)} bytes")
        return ply_data

    def save_ply(self, ply_data: bytes, task_id: str) -> str:
        """保存PLY文件到磁盘"""
        output_path = self._output_root_for_task(task_id) / f"{task_id}.ply"
        output_path.write_bytes(ply_data)
        logger.info(f"Saved PLY to: {output_path}")
        return str(output_path)

    def unload_model(self):
        """卸载模型释放显存"""
        self._loaded = False
        logger.info("LGM subprocess backend unloaded")


# Singleton instance
_service: Optional[GaussianGenerationService] = None


def get_gaussian_service() -> GaussianGenerationService:
    """获取高斯生成服务单例"""
    global _service
    if _service is None:
        _service = GaussianGenerationService()
    return _service
