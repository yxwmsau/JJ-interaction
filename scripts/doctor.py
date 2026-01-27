from __future__ import annotations

import os
import sys
from pathlib import Path
import platform
import shutil


def _repo_root() -> Path:
    # scripts/doctor.py -> scripts -> repo
    return Path(__file__).resolve().parents[1]


def _print_kv(k: str, v: str) -> None:
    print(f"- {k}: {v}")


def _check_import(mod: str) -> tuple[bool, str]:
    try:
        __import__(mod)
        return True, "ok"
    except Exception as e:  # noqa: BLE001
        return False, f"{type(e).__name__}: {e}"


def _which(cmd: str) -> str:
    p = shutil.which(cmd)
    return p or ""


def main() -> int:
    repo = _repo_root()
    print("RealityLink doctor (single-env quick check)")
    _print_kv("repo", str(repo))
    _print_kv("python", sys.executable)
    _print_kv("py_version", sys.version.replace("\n", " "))

    # Env vars
    for key in [
        "HF_ENDPOINT",
        "HF_HOME",
        "HUGGINGFACE_HUB_CACHE",
        "TRANSFORMERS_CACHE",
        "ZERO123_MODEL",
        "LGM_PYTHON",
    ]:
        val = os.environ.get(key, "")
        if val:
            _print_kv(key, val)

    # Files that must exist for end-to-end
    required_paths = [
        repo / "server" / "requirements.txt",
        repo / "models" / "birefnet" / "model.safetensors",
        repo / "models" / "lgm" / "LGM-main" / "infer.py",
        repo / "models" / "lgm" / "LGM-main" / "infer_from_views.py",
        repo / "models" / "lgm" / "LGM-main" / "core" / "options.py",
        repo / "models" / "lgm" / "LGM-main" / "pretrained" / "model_fp16_fixrot.safetensors",
    ]

    missing = [p for p in required_paths if not p.exists()]
    print("\nFiles")
    for p in required_paths:
        _print_kv("exists" if p.exists() else "MISSING", str(p.relative_to(repo)))

    # Imports
    print("\nImports")
    mods = [
        "fastapi",
        "uvicorn",
        "numpy",
        "PIL",
        "cv2",
        "torch",
        "torchvision",
        "transformers",
        "diffusers",
        "huggingface_hub",
        "timm",
        "kornia",
        "einops",
        "imageio",
        "kiui",
        "roma",
        "tyro",
        "lpips",
        "plyfile",
        "trimesh",
        "pygltflib",
        "diff_gaussian_rasterization",
    ]

    failed_imports: list[str] = []
    for m in mods:
        ok, msg = _check_import(m)
        if ok:
            _print_kv(m, "ok")
        else:
            _print_kv(m, msg)
            failed_imports.append(m)

    # Torch CUDA
    print("\nCUDA")
    try:
        import torch

        _print_kv("torch", torch.__version__)
        _print_kv("cuda_available", str(torch.cuda.is_available()))
        if torch.cuda.is_available():
            _print_kv("cuda_device", torch.cuda.get_device_name(0))
    except Exception as e:  # noqa: BLE001
        _print_kv("torch", f"{type(e).__name__}: {e}")

    # Toolchain (needed for building diff-gaussian-rasterization)
    print("\nToolchain")
    sys_name = platform.system().lower()
    if sys_name == "windows":
        cl_path = _which("cl")
        nvcc_path = _which("nvcc")
        _print_kv("cl", cl_path or "MISSING (install VS Build Tools / run VS Developer Prompt)")
        _print_kv("nvcc", nvcc_path or "MISSING (install CUDA Toolkit or conda cuda-nvcc)")
    else:
        gcc_path = _which("gcc")
        gpp_path = _which("g++")
        nvcc_path = _which("nvcc")
        _print_kv("gcc", gcc_path or "MISSING")
        _print_kv("g++", gpp_path or "MISSING")
        _print_kv("nvcc", nvcc_path or "MISSING")

    print("\nResult")
    if missing:
        print("- status: FAIL (missing files)")
        return 2
    if failed_imports:
        print("- status: FAIL (missing deps)")
        return 3

    print("- status: OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
