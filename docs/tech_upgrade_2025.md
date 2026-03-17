# RealityLink 技术栈升级调研备忘 (2025-2026)

**最后更新**: 2026年1月9日

> 注意：本文档是技术调研与路线备忘，不代表当前仓库已经落地的实现状态。
> 当前项目里单视角图转 3D 的实际主链路仍然是 BiRefNet → Zero123++ → LGM，请以 README 和 server/app/routers/reconstruction.py 为准。

基于最新学术研究(包括2026年1月arxiv)和开源社区进展，以下是推荐的技术栈升级方案。

## 最新突破 (2026年1月)

### Gen3R: 3D Scene Generation Meets Feed-Forward Reconstruction
- **论文**: [arxiv 2601.04090](https://arxiv.org/abs/2601.04090) (2026.01.07)
- **创新**: 结合VGGT重建模型和视频扩散模型，实现场景级3D生成
- **能力**: 从单张/多张图像生成RGB视频+3D几何(相机姿态、深度图、全局点云)
- **适用**: 复杂场景级3D生成，而非单一物体

## 技术栈对比总览

| 模块 | 原方案 | 升级方案 | 提升效果 |
|------|--------|----------|----------|
| 单图转3D | LGM (~5s) | **Apple SHARP** | **<1s**, 质量提升25-34% |
| 多视角生成 | Zero123++ | 可省略(SHARP直接生成) | 流程简化 |
| 端侧VLM | MiniCPM-V 4.5 | **Apple FastVLM** | TTFT快**85倍** |
| 深度估计 | Depth Anything V2 | **Depth Anything 3** | 精度提升23.6% |
| 背景移除 | RMBG-2.0 | RMBG-2.0 / **BiRefNet-HR** | 支持2K分辨率 |
| 移动端渲染 | 3DGS.cpp | **Mobile-GS** + **SPZ压缩** | 文件减小90% |
| GUI Agent | AutoGLM | **Mobile-Agent-v3** | 跨平台支持 |

---

## 1. 单图转3D重构：Apple SHARP

### 为什么升级？
- **速度**: 单图转3D仅需 **<1秒** (vs LGM ~5秒)
- **质量**: LPIPS降低25-34%, DISTS降低21-43%
- **架构**: 单次前向传播，无需多视角生成步骤

### 技术原理
SHARP通过单张照片直接回归完整的3D Gaussian场景表示：
1. 估计深度图
2. 基于学习的深度精炼
3. 单次推理预测数百万3D高斯参数

### 实施建议
```python
# 新的3D重构流程 (简化)
# 原流程: 去背 -> 多视角生成 -> LGM
# 新流程: 去背 -> SHARP (一步到位)

class SHARPService:
    """Apple SHARP 单图转3D服务"""

    async def reconstruct(self, image_bytes: bytes) -> bytes:
        # 1. 预处理
        image = preprocess(image_bytes)

        # 2. SHARP单次推理 (<1s)
        gaussians = self.model(image)

        # 3. 输出PLY
        return export_ply(gaussians)
```

### 参考资源
- 论文: [Apple SHARP](https://9to5mac.com/2025/12/17/apple-sharp-ai-model-turns-2d-photos-into-3d-views/)
- 备选: [FastGS](https://fastgs.github.io/) - 训练加速框架

---

## 2. 端侧VLM：Apple FastVLM (CVPR 2025)

### 为什么升级？
- **速度**: Time-to-First-Token (TTFT) 比LLaVA-OneVision快 **85倍**
- **体积**: 视觉编码器小 **3.4倍**
- **分辨率**: 支持1152x1152高分辨率图像
- **隐私**: 完全本地运行

### 模型规格
| 版本 | 参数量 | 适用场景 |
|------|--------|----------|
| FastVLM-0.5B | 5亿 | 手机端实时推理 |
| FastVLM-1.5B | 15亿 | 平衡性能与质量 |
| FastVLM-7B | 70亿 | 最高质量 |

### 关键创新：FastViTHD
- 混合视觉编码器，专为高分辨率设计
- 输出更少的token，显著减少编码时间
- 适合实时应用场景

### 参考资源
- 论文: [FastVLM - Apple ML Research](https://machinelearning.apple.com/research/fast-vision-language-models)
- 代码: [github.com/apple/ml-fastvlm](https://github.com/apple/ml-fastvlm)
- 备选: [SmolVLM-256M](https://openreview.net/forum?id=qMUbhGUFUb) - 仅需<1GB显存

---

## 3. 深度估计：Depth Anything 3 (DA3)

### 为什么升级？
- **精度**: 相机姿态精度提升 **35.7%**, 几何精度提升 **23.6%**
- **架构简化**: 单一普通Transformer (vanilla DINO encoder)
- **多视角一致**: 支持任意数量视觉输入的空间一致性

### 技术亮点
- 深度射线预测目标，无需复杂多任务学习
- 仅使用公开学术数据集训练
- 在新的视觉几何基准上全面超越DA2和VGGT

### 实施建议
```python
# 升级深度估计服务
DEPTH_MODEL = "depth-anything/Depth-Anything-V3"  # 升级

# 备选方案
DEPTH_MODEL_ALT = "apple/depth-pro"  # 0.3秒生成2.25MP深度图
```

### 参考资源
- 论文: [Depth Anything 3](https://arxiv.org/abs/2511.10647)
- 项目: [depth-anything-3.github.io](https://depth-anything-3.github.io/)
- 备选: [Depth Pro](https://machinelearning.apple.com/research/depth-pro) - Apple出品，0.3s高精度

---

## 4. 移动端3DGS渲染：Mobile-GS + SPZ压缩

### Mobile-GS 优化
- **免排序渲染**: 深度感知的无序渲染，移除昂贵的高斯排序
- **球谐蒸馏**: 一阶球谐系数蒸馏减少数据量
- **神经向量量化**: 进一步压缩3D高斯表示
- **贡献度剪枝**: 减少高斯原语数量

### SPZ压缩格式 (Niantic开源)
```
原始PLY: ~50MB
SPZ压缩: ~5MB (减小90%)
```

### 城市级渲染：Voyager
- 支持城市规模3DGS的手机实时渲染
- 数据量减少 **100倍以上**
- 速度提升 **8.9倍**

### 参考资源
- 论文: [Mobile-GS](https://openreview.net/forum?id=vRegY0pgvQ)
- 压缩: SPZ格式 (Niantic开源)
- 城市级: Voyager流式传输方案

---

## 5. GUI Agent：Mobile-Agent-v3 (阿里开源)

### 为什么升级？
- **跨平台**: 支持手机、桌面、Web
- **开源**: 完整代码和模型权重
- **性能**: AndroidWorld 73.3分, OSWorld 37.7分 (开源SOTA)

### GUI-Owl 模型
| 版本 | 参数量 | 能力 |
|------|--------|------|
| GUI-Owl-7B | 70亿 | GUI感知、定位、端到端操作 |
| GUI-Owl-32B | 320亿 | 最高精度 |

### 框架特性
- 规划、进度管理、反思、记忆
- 多Agent协作框架
- 支持OSWorld、AndroidWorld、真机场景

### 参考资源
- 代码: [github.com/X-PLUG/MobileAgent](https://github.com/X-PLUG/MobileAgent)
- 论文: [Mobile-Agent-v3](https://arxiv.org/abs/2508.15144)
- 备选: [Open-AutoGLM](https://github.com/zai-org/Open-AutoGLM) - MIT协议

---

## 6. 背景移除：BiRefNet-HR (高分辨率)

### 2025年新版本
- **BiRefNet-HR-matting**: 支持2048x2048分辨率
- **BiRefNet-dynamic**: 支持256到2304任意分辨率
- **加速优化**: refine_foreground加速8倍 (~80ms on RTX 5090)

### 性能对比
| 模型 | 分辨率 | 速度 | 显存 |
|------|--------|------|------|
| RMBG-2.0 | 1024x1024 | 100ms | 2GB |
| BiRefNet | 1024x1024 | 59ms (17FPS) | 3.45GB |
| BiRefNet-HR | 2048x2048 | ~150ms | 6GB |

### 参考资源
- 代码: [github.com/ZhengPeng7/BiRefNet](https://github.com/ZhengPeng7/BiRefNet)
- RMBG-2.0: [huggingface.co/briaai/RMBG-2.0](https://huggingface.co/briaai/RMBG-2.0)

---

## 升级后的整体流程

```
┌─────────────────────────────────────────────────────────────────┐
│                    RealityLink 2.0 (升级版)                      │
├─────────────────────────────────────────────────────────────────┤
│                                                                   │
│   Phase 1: 意图感知 (提速85x)                                      │
│   ┌─────────────────────────────────────────────────┐           │
│   │        FastVLM (Apple CVPR 2025)                │           │
│   │        0.5B/1.5B/7B 端侧实时推理                 │           │
│   └─────────────────────────────────────────────────┘           │
│                                                                   │
│   Phase 2: 瞬时3D重构 (5s -> <1s)                                 │
│   ┌─────────────┐    ┌─────────────────────────────┐           │
│   │ BiRefNet-HR │ -> │    Apple SHARP (<1s)        │           │
│   │ (2K分辨率)   │    │    单图直接生成3DGS          │           │
│   └─────────────┘    └─────────────────────────────┘           │
│                                                                   │
│   Phase 3: AR渲染 (更小文件，更高帧率)                              │
│   ┌─────────────┐    ┌─────────────┐    ┌─────────────┐         │
│   │ Mobile-GS   │    │ DA3深度估计  │    │ SPZ压缩     │         │
│   │ (免排序渲染) │    │ (+23.6%精度)│    │ (-90%体积)  │         │
│   └─────────────┘    └─────────────┘    └─────────────┘         │
│                                                                   │
│   Phase 4: 代理执行 (跨平台)                                       │
│   ┌─────────────────────────────────────────────────┐           │
│   │     Mobile-Agent-v3 (GUI-Owl, 阿里开源)          │           │
│   │     支持Android/PC/Web跨平台操作                  │           │
│   └─────────────────────────────────────────────────┘           │
│                                                                   │
└─────────────────────────────────────────────────────────────────┘
```

---

## 预期性能提升

| 指标 | 原方案 | 升级后 | 提升 |
|------|--------|--------|------|
| 3D生成耗时 | ~8s | **<2s** | **4x** |
| VLM响应延迟 | ~2s | **~25ms** | **80x** |
| 深度估计精度 | baseline | **+23.6%** | - |
| 3DGS文件大小 | 50MB | **5MB** | **10x** |
| Agent成功率 | 90% | **95%+** | +5% |

---

## 实施优先级建议

1. **高优先级** (收益最大)
   - Apple SHARP 替代 LGM+Zero123++ → 流程简化+提速4x
   - FastVLM 替代 MiniCPM-V → 端侧体验质变

2. **中优先级** (质量提升)
   - Depth Anything 3 → 更好的遮挡效果
   - Mobile-Agent-v3 → 更稳定的跨平台Agent

3. **低优先级** (优化项)
   - SPZ压缩格式 → 减小传输体积
   - BiRefNet-HR → 高分辨率场景
