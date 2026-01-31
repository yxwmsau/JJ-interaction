#
# Copyright (C) 2023, Inria
# GRAPHDECO research group, https://team.inria.fr/graphdeco
# All rights reserved.
#
# This software is free for non-commercial, research and evaluation use 
# under the terms of the LICENSE.md file.
#
# For inquiries contact  george.drettakis@inria.fr
#

from setuptools import setup
from torch.utils.cpp_extension import CUDAExtension, BuildExtension
import os

# 自动寻找 CUDA_HOME 并添加到包含路径
cuda_home = os.environ.get("CUDA_HOME")
include_dirs = []
if cuda_home:
    # 尝试多种可能的头文件路径
    possible_include_paths = [
        os.path.join(cuda_home, "include"),
        os.path.join(cuda_home, "Library", "include"),
        os.path.join(os.path.dirname(cuda_home), "include"), # 如果指向了 Library，回退一层试一下
        r"D:\anaconda\envs\RC\include", # 绝对硬编码防止找不到
    ]
    for p in possible_include_paths:
        if os.path.exists(os.path.join(p, "cuda_runtime.h")):
            print(f"[setup.py] Found cuda_runtime.h in: {p}")
            include_dirs.append(p)
            break

setup(
    name="diff_gaussian_rasterization",
    packages=['diff_gaussian_rasterization'],
    ext_modules=[
        CUDAExtension(
            name="diff_gaussian_rasterization._C",
            sources=[
            "cuda_rasterizer/rasterizer_impl.cu",
            "cuda_rasterizer/forward.cu",
            "cuda_rasterizer/backward.cu",
            "rasterize_points.cu",
            "ext.cpp"],
            include_dirs=include_dirs,
            extra_compile_args={
                "nvcc": [
                    "-I" + os.path.join(os.path.dirname(os.path.abspath(__file__)), "third_party/glm/"),
                    "-allow-unsupported-compiler",
                ]
            })
        ],
    cmdclass={
        'build_ext': BuildExtension
    }
)
