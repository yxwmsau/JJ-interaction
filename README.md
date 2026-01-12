# RealityLink

**基于检索增强与端侧3D重构的混合现实导购智能体**

## 项目概述

RealityLink 是一个融合多模态意图检索、瞬时3D重构与自主GUI智能体的系统级解决方案。

### 核心特性

- **意图感知**: 通过VLM理解用户模糊的空间意图
- **检索增强**: 检索真实存在的商品SKU，避免AI幻觉
- **瞬时3D重构**: 利用Feed-Forward Image-to-3D技术将2D商品图实时"升维"
- **高保真渲染**: 使用3D Gaussian Splatting在移动端实现高帧率渲染
- **自动化购买**: 通过GUI Agent自动跨APP完成比价与下单

## 系统架构

```
┌─────────────────────────────────────────────────────────────────┐
│                          RealityLink                             │
├─────────────────────────────────────────────────────────────────┤
│   Phase 1: 意图感知          Phase 2: 3D重构 (云端)               │
│   ┌─────────┐ ┌─────────┐   ┌─────────┐ ┌─────────┐ ┌─────────┐ │
│   │ Camera  │→│ Qwen2-VL│   │BiRefNet │→│Zero123++│→│  LGM    │ │
│   └─────────┘ └─────────┘   └─────────┘ └─────────┘ └─────────┘ │
│                                                                   │
│   Phase 3: AR渲染 (端侧)     Phase 4: Agent执行                   │
│   ┌─────────┐ ┌─────────┐   ┌─────────────────────┐             │
│   │ ARCore  │→│ Vulkan  │   │      GLM-4V         │             │
│   └─────────┘ └─────────┘   └─────────────────────┘             │
└─────────────────────────────────────────────────────────────────┘
```
<img width="661" height="521" alt="流程 drawio" src="https://github.com/user-attachments/assets/bfd3a834-5c83-49ba-b7c0-09190721793f" />



---

## 实现状态 (请仔细阅读)

### 已完成 ✅

| 模块 | 文件 | 说明 |
|------|------|------|
| VLM环境分析 | `vlm_service.py` | Qwen2-VL-2B，在Mac MPS上测试通过 |
| 背景移除 | `background_removal.py` | BiRefNet，在Mac MPS上测试通过 |
| 深度估计 | `depth_estimation.py` | Depth Anything，在Mac MPS上测试通过 |
| ADB控制器 | `agent_service.py` | tap/swipe/input/launch_app 已实现 |
| API路由 | `routers/*.py` | FastAPI接口定义完成 |
| Android框架 | `android/` | Kotlin + NDK结构搭建完成 |

### 未完成 ❌

| 模块 | 文件 | 现状 | 原因 |
|------|------|------|------|
| **多视角生成** | `multiview_generation.py` | 框架写好，未测试 | Zero123++需要CUDA，Mac MPS不支持 |
| **3DGS生成** | `gaussian_generation.py` | **返回随机数据** | LGM没有标准API，见下文详解 |
| **视觉定位** | `agent_service.py` | **返回固定坐标** | GLM-4V grounding未集成，见下文详解 |
| **商品检索** | `retrieval.py` | Mock数据 | 需要对接电商API |
| **AR渲染** | `android/cpp/` | 头文件占位 | 需要完整Vulkan实现 |  

###### https://github.com/endlessbh/AR_test
---

## 未完成模块详解

### 1. LGM 3D高斯生成 (gaussian_generation.py)

**现状**: 第86行返回随机PLY数据
```python
# 当前代码 (占位符)
ply_data = self._create_placeholder_ply(num_points)  # 随机数据!
```

**为什么没实现**:
- LGM不是标准HuggingFace模型，没有 `from_pretrained()` 接口
- 需要克隆 [LGM官方仓库](https://github.com/3DTopia/LGM) 并导入其自定义代码
- 输入格式需要特殊处理（6视角图像拼接为特定layout）
- 我在Mac上无法测试CUDA代码

**如何修复**:
```python
# 需要的实现 (示例)
import sys
sys.path.append('/path/to/LGM')
from core.models import LGM
from core.options import config_defaults

model = LGM(config_defaults)
model.load_state_dict(torch.load('model.safetensors'))
gaussians = model.forward(multiview_images)  # 需要研究其API
```

**我现在能改吗**:
- 可以写代码框架，但无法测试（需要CUDA GPU + 克隆LGM仓库）
- 建议在服务器上边调试边完善

---

### 2. GUI Agent视觉定位 (agent_service.py)

**现状**: 第267行返回固定坐标
```python
# 当前代码 (占位符)
async def _find_element(self, screenshot, element_description):
    return (540, 100)  # 写死的坐标!
```

**为什么没实现**:
- 视觉定位(Visual Grounding)需要VLM理解"搜索框在哪"并输出坐标
- GLM-4V支持此功能，但需要特定的prompt格式
- AutoGLM的phone_agent库我没有成功安装（依赖问题）

**如何修复**:
```python
# 需要的实现 (示例)
async def _find_element(self, screenshot, element_description):
    image = Image.open(io.BytesIO(screenshot))
    prompt = f"请找到图中的{element_description}，返回其中心坐标(x,y)"

    # 使用GLM-4V
    response = glm4v_model.chat(image, prompt)
    # 解析返回的坐标
    x, y = parse_coordinates(response)
    return (x, y)
```

**我现在能改吗**:
- 可以写代码，但GLM-4V的grounding prompt格式需要实验确定
- 建议在有GPU的环境下调试

---

### 3. Zero123++ 多视角生成 (multiview_generation.py)

**现状**: 代码写好了，但未实际测试
```python
self.pipeline = DiffusionPipeline.from_pretrained(
    settings.zero123_model,
    torch_dtype=torch.float16,  # 需要CUDA
)
```

**为什么没测试**:
- Zero123++的diffusers实现需要CUDA
- Mac MPS会报错

**我现在能改吗**:
- 代码应该是对的，在CUDA服务器上应该能跑
- 可能需要微调参数

---

## 项目结构

```
3d_ar_agent/
├── server/                     # 云端服务 (FastAPI)
│   ├── app/
│   │   ├── main.py            # 应用入口
│   │   ├── config.py          # 配置 (模型路径等)
│   │   ├── routers/           # API路由
│   │   │   ├── retrieval.py   # Phase 1: 意图分析 ✅
│   │   │   ├── reconstruction.py  # Phase 2: 3D重构 (部分✅)
│   │   │   └── agent.py       # Phase 4: Agent ❌
│   │   └── services/          # 业务逻辑
│   │       ├── vlm_service.py         # ✅ 完整实现
│   │       ├── background_removal.py  # ✅ 完整实现
│   │       ├── depth_estimation.py    # ✅ 完整实现
│   │       ├── multiview_generation.py # ⚠️ 待测试
│   │       ├── gaussian_generation.py  # ❌ 占位符
│   │       └── agent_service.py        # ❌ 视觉定位未实现
│   └── requirements.txt
│
├── android/                    # Android客户端 (框架)
├── models/                     # AI模型 (需下载)
├── scripts/setup_models.sh     # 模型下载脚本
└── docs/                       # 技术文档
```

---

## 快速开始

### 1. 克隆项目
```bash
git clone https://github.com/BohanSu/RealityLink.git
cd RealityLink
```

### 2. 下载模型 (约47GB)
```bash
# 国内用户
export HF_ENDPOINT=https://hf-mirror.com
chmod +x scripts/setup_models.sh
./scripts/setup_models.sh
```

### 3. 启动服务
```bash
cd server
pip install -r requirements.txt
uvicorn app.main:app --host 0.0.0.0 --port 8000
```

### 4. 测试已实现的API
```bash
# 背景移除 (已实现 ✅)
curl -X POST "http://localhost:8000/api/v1/reconstruction/remove-background" \
  -F "image=@test.jpg"

# VLM分析 (已实现 ✅)
curl -X POST "http://localhost:8000/api/v1/retrieval/analyze" \
  -F "image=@room.jpg" \
  -F "voice_command=这里放个落地灯"

# 3DGS生成 (返回随机数据 ❌)
curl -X POST "http://localhost:8000/api/v1/reconstruction/generate-3dgs"
```

---

## 模型清单

| 模型 | 大小 | 用途 | 下载源 |
|------|------|------|--------|
| BiRefNet | 424MB | 背景移除 | HuggingFace |
| Depth Anything | 95MB | 深度估计 | HuggingFace |
| Qwen2-VL-2B | 4.1GB | VLM意图理解 | HuggingFace |
| Zero123++ | 5.2GB | 多视角生成 | HuggingFace |
| LGM | 4.7GB | 3DGS生成 | HuggingFace |
| GLM-4V-9B | 18GB | GUI Agent | ModelScope |
| MiniCPM-V | 15GB | VLM备选 | ModelScope |

---

## 后续开发建议

1. **优先完成LGM集成** - 这是3D重构的核心
   - 克隆LGM仓库，研究其inference代码
   - 在CUDA服务器上测试

2. **完成视觉定位** - Agent的关键能力
   - 测试GLM-4V的grounding能力
   - 确定有效的prompt格式

3. **对接电商API** - 实现真实商品检索
   - 淘宝开放平台 / 京东联盟API

4. **完善Android端** - 实现AR渲染
   - Vulkan 3DGS渲染器
   - ARCore集成

---

## 硬件要求

**云端服务器**:
- NVIDIA GPU (24GB+ VRAM) - RTX 4090 / A100
- CUDA 12.0+
- 64GB+ RAM

**测试环境** (本项目开发环境):
- Mac M1/M2/M3 (MPS后端)
- 部分功能可用，3D重构相关功能需要CUDA

---

## License

MIT License

---

## 致谢

- [BiRefNet](https://github.com/ZhengPeng7/BiRefNet) - 背景移除
- [Qwen2-VL](https://github.com/QwenLM/Qwen2-VL) - 视觉语言模型
- [Zero123++](https://github.com/SUDO-AI-3D/zero123plus) - 多视角生成
- [LGM](https://github.com/3DTopia/LGM) - 3D高斯生成
- [GLM-4V](https://github.com/THUDM/GLM-4) - GUI Agent
