# RealityLink

**基于检索增强与端侧3D重构的混合现实导购智能体**

## 项目概述

RealityLink 是一个融合多模态意图检索、瞬时3D重构与自主GUI智能体的系统级解决方案。它不凭空创造商品，而是充当现实商品库与用户虚拟空间之间的"转译器"。

### 核心特性

- **意图感知**: 通过视觉语言模型(VLM)理解用户模糊的空间意图
- **检索增强**: 检索真实存在的商品SKU，避免AI幻觉问题
- **瞬时3D重构**: 利用Feed-Forward Image-to-3D技术将2D商品图实时"升维"
- **高保真渲染**: 使用3D Gaussian Splatting在移动端实现120Hz光照自适应渲染
- **自动化购买**: 通过GUI Agent自动跨APP完成比价与下单

## 系统架构

```
┌─────────────────────────────────────────────────────────────────┐
│                          RealityLink                             │
├─────────────────────────────────────────────────────────────────┤
│                                                                   │
│   Phase 1: 意图感知与多模态检索                                    │
│   ┌─────────────┐    ┌─────────────┐    ┌─────────────┐         │
│   │ 环境感知     │ -> │ VLM分析     │ -> │ 商品检索     │         │
│   │ (Camera)    │    │ (Qwen2-VL)  │    │ (API/Agent) │         │
│   └─────────────┘    └─────────────┘    └─────────────┘         │
│                                                                   │
│   Phase 2: 瞬时3D重构 (云端)                                       │
│   ┌─────────────┐    ┌─────────────┐    ┌─────────────┐         │
│   │ 智能去背     │ -> │ 多视角生成   │ -> │ 3DGS生成    │         │
│   │ (BiRefNet)  │    │ (Zero123++) │    │ (LGM)       │         │
│   └─────────────┘    └─────────────┘    └─────────────┘         │
│                                                                   │
│   Phase 3: 虚实融合与渲染 (端侧)                                    │
│   ┌─────────────┐    ┌─────────────┐    ┌─────────────┐         │
│   │ ARCore      │    │ 深度遮挡     │    │ 3DGS渲染    │         │
│   │ (SLAM)      │    │ (DepthAny.) │    │ (Vulkan)    │         │
│   └─────────────┘    └─────────────┘    └─────────────┘         │
│                                                                   │
│   Phase 4: 代理执行                                               │
│   ┌─────────────────────────────────────────────────┐           │
│   │              GLM-4V (自动化购物)                  │           │
│   └─────────────────────────────────────────────────┘           │
│                                                                   │
└─────────────────────────────────────────────────────────────────┘
```

## 业务流程详解

### Phase 1: 意图感知与多模态检索

**目标**: 理解用户模糊的空间意图，生成结构化商品检索参数

**流程**:
1. 用户拍摄环境照片 + 语音指令（如"这里放个落地灯，要那种北欧风的"）
2. VLM分析环境，提取空间约束（尺寸限制、摆放位置）和光照特征
3. Query Rewrite Agent将模糊指令转化为结构化搜索参数
4. 调用电商API检索真实商品SKU

**输入**: 环境照片 + 语音指令
**输出**: 商品列表（含SKU、价格、图片URL）

**API**:
```bash
# 环境分析
POST /api/v1/retrieval/analyze
Content-Type: multipart/form-data
- image: 环境照片
- voice_command: "这里放个落地灯，北欧风的"

# 响应
{
  "space_constraints": {"max_width_cm": 50, "max_height_cm": 200},
  "lighting_features": {"ambient_type": "warm", "brightness": "medium"},
  "style_detected": "nordic",
  "structured_query": {"category": "floor_lamp", "style": "nordic", "color": ["black"]}
}
```

### Phase 2: 瞬时3D重构

**目标**: 将2D商品图实时转换为3D高斯点云模型

**流程**:
1. **背景移除** (BiRefNet): 提取商品主体，生成透明背景PNG
2. **多视角生成** (Zero123++): 从单图生成6个正交视角
3. **3D高斯生成** (LGM): 融合多视角生成3D Gaussian Splatting模型

**输入**: 商品图片URL
**输出**: PLY/Splat格式3D模型

**API**:
```bash
# 完整流水线（推荐）
POST /api/v1/reconstruction/pipeline
Content-Type: multipart/form-data
- image: 商品图片

# 分步执行
POST /api/v1/reconstruction/remove-background  # 步骤1: 去背景
POST /api/v1/reconstruction/generate-multiview  # 步骤2: 多视角
POST /api/v1/reconstruction/generate-3dgs       # 步骤3: 生成3DGS

# 下载模型
GET /api/v1/reconstruction/download/{task_id}?format=ply
```

### Phase 3: 虚实融合与渲染 (Android端)

**目标**: 在移动端实现高保真AR渲染

**流程**:
1. **ARCore SLAM**: 实时追踪设备位姿，建立世界坐标系
2. **深度遮挡** (Depth Anything): 估计场景深度，实现虚拟物体遮挡
3. **3DGS渲染** (Vulkan): 120Hz实时渲染高斯点云

**技术要点**:
- 使用Vulkan Compute Shader进行高斯排序
- 深度图与高斯深度融合实现遮挡
- 支持手势交互（缩放、旋转、平移）

### Phase 4: GUI Agent自动购买

**目标**: 自动跨APP完成比价与下单

**流程**:
1. 用户确认购买意图
2. Agent自动打开淘宝/京东等APP
3. 搜索商品、比价、加入购物车
4. 等待用户最终确认后下单

**API**:
```bash
# 执行购买
POST /api/v1/agent/execute
{
  "task_type": "purchase",
  "product_name": "北欧风落地灯",
  "target_apps": ["taobao", "jd"]
}

# 确认购买
POST /api/v1/agent/confirm
{
  "task_id": "xxx",
  "confirmed": true
}
```

## 项目结构

```
3d_ar_agent/
├── server/                     # 云端服务 (FastAPI)
│   ├── app/
│   │   ├── main.py            # 应用入口
│   │   ├── config.py          # 配置管理
│   │   ├── routers/           # API路由
│   │   │   ├── retrieval.py   # Phase 1: 检索API
│   │   │   ├── reconstruction.py  # Phase 2: 3D重构API
│   │   │   └── agent.py       # Phase 4: Agent API
│   │   └── services/          # 业务服务
│   │       ├── vlm_service.py         # VLM意图理解
│   │       ├── background_removal.py  # 背景移除
│   │       ├── multiview_generation.py # 多视角生成
│   │       ├── gaussian_generation.py  # 3DGS生成
│   │       ├── depth_estimation.py     # 深度估计
│   │       └── agent_service.py        # GUI Agent
│   └── requirements.txt
│
├── android/                    # Android客户端
│   └── app/src/main/
│       ├── java/com/realitylink/
│       │   ├── MainActivity.kt     # 主界面
│       │   ├── ar/                 # AR渲染模块
│       │   └── network/            # API客户端
│       └── cpp/                    # NDK (3DGS渲染)
│           ├── gaussian_renderer.cpp
│           └── depth_processor.cpp
│
├── models/                     # AI模型 (需下载，约47GB)
├── scripts/                    # 部署脚本
│   └── setup_models.sh        # 模型下载脚本
└── docs/                       # 技术文档
```

## 模型清单 (约47GB)

| 模型 | 大小 | 用途 | 状态 |
|------|------|------|------|
| BiRefNet | 424MB | 背景移除 | ✅ 已测试 |
| Depth Anything | 95MB | 深度估计 | ✅ 已测试 |
| Qwen2-VL-2B | 4.1GB | VLM意图理解 | ✅ 已测试 |
| MiniCPM-V-2.6 | 15GB | VLM备选 | ✅ 已下载 |
| Zero123++ | 5.2GB | 多视角生成 | ⏳ 需CUDA |
| LGM | 4.7GB | 3D高斯生成 | ⏳ 需CUDA |
| GLM-4V-9B | 18GB | GUI Agent | ⏳ 需CUDA |

## 服务实现状态

| Phase | 功能 | 服务文件 | API端点 | 状态 |
|-------|------|----------|---------|------|
| 1.1 | VLM环境分析 | vlm_service.py | `/api/v1/retrieval/analyze` | ✅ 已实现 |
| 1.2 | 商品检索 | - | `/api/v1/retrieval/search` | ⏳ Mock |
| 2.1 | 背景移除 | background_removal.py | `/api/v1/reconstruction/remove-background` | ✅ 已实现 |
| 2.2 | 多视角生成 | multiview_generation.py | `/api/v1/reconstruction/generate-multiview` | ⏳ 需GPU |
| 2.3 | 3D高斯生成 | gaussian_generation.py | `/api/v1/reconstruction/generate-3dgs` | ⏳ 需GPU |
| 3 | AR渲染 | Android端 | - | ⏳ 框架已建 |
| 4 | GUI Agent | agent_service.py | `/api/v1/agent/execute` | ⏳ 需GPU |

## 快速开始

### 1. 克隆项目

```bash
git clone https://github.com/BohanSu/RealityLink.git
cd RealityLink
```

### 2. 下载模型 (约47GB)

```bash
chmod +x scripts/setup_models.sh
./scripts/setup_models.sh
```

国内用户使用镜像:
```bash
export HF_ENDPOINT=https://hf-mirror.com
./scripts/setup_models.sh
```

### 3. 启动云端服务

```bash
cd server
python -m venv venv
source venv/bin/activate
pip install -r requirements.txt
uvicorn app.main:app --host 0.0.0.0 --port 8000 --reload
```

访问 http://localhost:8000/docs 查看API文档。

### 4. 编译Android客户端

```bash
cd android
./gradlew assembleDebug
```

## 硬件要求

**云端服务器**:
- Python 3.10+
- CUDA 12.0+ (GPU推理)
- GPU: NVIDIA A100/V100/RTX 4090 (24GB+ VRAM)
- 或 Mac M1/M2/M3 (使用MPS后端，部分功能可用)

**Android设备**:
- Android 8.0+ (API 26+)
- Snapdragon 8 Gen 3 / Dimensity 9300+
- 12GB+ RAM
- 支持ARCore

## 技术栈

| 模块 | 当前方案 | 备选方案 |
|------|----------|----------|
| 意图理解 | Qwen2-VL-2B | MiniCPM-V / FastVLM |
| 背景移除 | BiRefNet | RMBG-2.0 |
| 3D重构 | Zero123++ + LGM | Apple SHARP (待开源) |
| 深度估计 | Depth Anything | Depth Anything V3 |
| AR渲染 | ARCore + Vulkan | - |
| GUI Agent | GLM-4V-9B | Mobile-Agent-v3 |

## License

MIT License
