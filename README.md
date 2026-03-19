# RealityLink

基于检索增强与端侧 3D 重构的混合现实导购智能体。

[![Python](https://img.shields.io/badge/Python-3.10+-blue.svg)](https://www.python.org/)
[![FastAPI](https://img.shields.io/badge/FastAPI-0.109.0-green.svg)](https://fastapi.tiangolo.com/)
[![Android](https://img.shields.io/badge/Android-API%2026+-brightgreen.svg)](https://developer.android.com/)
[![CUDA](https://img.shields.io/badge/CUDA-12.1(Docker)-orange.svg)](https://developer.nvidia.com/cuda-toolkit)

## 技术栈（代码对齐）

最后校准：2026-03-19（依据 `server/requirements.txt`、`server/app/config.py`、`android/app/build.gradle.kts`、`server/Dockerfile`）

### 服务端（Python）

- 运行时与框架：Python 3.10+、FastAPI 0.109.0、Uvicorn 0.27.0、Pydantic 2.6.1、Pydantic Settings 2.2.0
- 核心 AI 依赖：PyTorch 2.2.0、TorchVision 0.17.0、Transformers 4.38.0、Diffusers 0.24.0、Accelerate 0.27.0、Safetensors 0.4.2、HuggingFace Hub 0.20.3
- 图像与数值：Pillow 10.2.0、OpenCV 4.9.0.80、NumPy 1.26.4
- Web/工程能力：HTTPX 0.26.0、Aiofiles 23.2.1、Loguru 0.7.2、python-dotenv 1.0.1、pytest 7.4.4、pytest-asyncio 0.23.4

### AI 模型与推理链路

- Phase 1（意图理解）：OpenAI 兼容接口接入多家模型服务（默认配置为 DashScope 的 qwen3-vl-flash）；本地配置保留 Qwen2-VL / MiniCPM / FastVLM 选项
- Phase 2（3D 重构主链路）：BiRefNet（去背）-> Zero123++ v1.2（多视角）-> LGM（3D Gaussian）
- Phase 2（视角仲裁）：SigLIP + 单目深度（Depth Anything 路径，含 HF 兼容回退）
- ASR：DashScope Transcription（`dashscope` SDK）

### 数据与外部服务

- 用户与历史数据：SQLite（内置 `sqlite3`，数据库文件位于 `server/database/realitylink.db`）
- 缓存配置：Redis / aioredis（依赖与配置已接入，按环境启用）
- 商品检索供应商：Rainforest API / ScraperAPI / demo 回退

### Android 客户端

- 构建：AGP 8.2.0、Kotlin 1.9.22、Java 17、compileSdk/targetSdk 34、minSdk 26
- UI：Jetpack Compose（BOM 2024.01.00）+ Material 3
- AR 与渲染：ARCore 1.41.0 + JNI/C++17 Native 层（Vulkan 能力声明为 optional）
- 多媒体与网络：CameraX 1.3.1、Retrofit 2.9.0、OkHttp 4.12.0、Coil 2.5.0
- 端侧推理：ONNX Runtime Android 1.17.0（用于端侧模型推理能力）

### 部署与运维

- 容器基线：`nvidia/cuda:12.1-devel-ubuntu22.04` + Python 3.10（见 `server/Dockerfile`）
- 启动与环境脚本：PowerShell / Bash / Bat（`scripts/run_server.ps1`、`scripts/setup_models.*`、`scripts/gen_local_env.*`）
- 双环境推理策略：server 环境 + LGM 独立 Python 子进程（通过 `LGM_PYTHON` 指定）

## 1. 项目概览

RealityLink 将四个阶段串成一条完整链路：

1. Phase 1: 意图感知与商品检索（VLM + Amazon 检索）
2. Phase 2: 3D 重构（BiRefNet -> Zero123++ -> LGM）
3. Phase 3: 端侧 AR 展示（Android + ARCore/Vulkan）
4. Phase 4: GUI Agent（预留能力，当前未部署 GLM）

系统架构示意：

```
┌─────────────────────────────────────────────────────────────────┐
│                          RealityLink                             │
├─────────────────────────────────────────────────────────────────┤
│   Phase 1: 意图感知          Phase 2: 3D重构 (本机服务端)         │
│   ┌─────────┐ ┌─────────┐   ┌─────────┐ ┌─────────┐ ┌─────────┐ │
│   │ Camera  │→│ Qwen2-VL│   │BiRefNet │→│Zero123++│→│  LGM    │ │
│   └─────────┘ └─────────┘   └─────────┘ └─────────┘ └─────────┘ │
│                                                                   │
│   Phase 3: AR渲染 (端侧)     Phase 4: Agent执行                   │
│   ┌─────────┐ ┌─────────┐   ┌─────────────────────┐             │
│   │ ARCore  │→│ Vulkan  │   │ Agent占位(未部署GLM) │             │
│   └─────────┘ └─────────┘   └─────────────────────┘             │
└─────────────────────────────────────────────────────────────────┘
```

<img width="661" height="521" alt="流程 drawio" src="https://github.com/user-attachments/assets/bfd3a834-5c83-49ba-b7c0-09190721793f" />

## 2. 当前实现状态

### 已打通

| 模块 | 当前状态 |
|------|---------|
| Phase 1: 环境分析 + 意图检索 | `/api/v1/retrieval/analyze` 已可用，支持意图分析与候选商品生成 |
| 商品检索 | 支持 `scraperapi / rainforest / demo` 策略与降级 |
| Phase 2: 去背 | BiRefNet 实推理可用，输出 RGBA PNG |
| Phase 2: 多视角 | Zero123++ 正常路径可用，失败时有 fallback |
| Phase 2: 3DGS | LGM 子进程推理可用，`/pipeline` 可产出真实 `.ply` |
| 下载与健康检查 | `/download/{task_id}`、`/api/v1/health` 可用 |
| Android 到局域网链路 | 可上传图片+尺寸并调用 `/reconstruction/pipeline` |

### 待完善

| 模块 | 现状 | 说明 |
|------|------|------|
| GLM/Agent 模型部署 | 未部署 | 当前不加载 AutoGLM/GLM-4V，仅保留接口与流程占位 |
| Agent Router 端到端执行 | 部分占位 | `/execute` 仍返回 mock steps，未接入完整执行流 |
| Agent 视觉定位精度 | 部分实现 | grounding 已接入，但失败回退固定坐标，流程仍有 TODO |
| 重构任务状态追踪 | 占位 | `/status/{task_id}` 目前是固定进度 |
| Android AR 原生渲染 | 框架阶段 | JNI/Native 入口已在，Vulkan 3DGS 细节待补齐 |



## 3. 快速开始

### 3.1 克隆与依赖

```bash
git clone https://github.com/BohanSu/RealityLink.git
cd RealityLink
```

服务端：

```bash
cd server
cp .env.example .env
pip install -r requirements.txt
```

建议 Python 版本：3.10+

### 3.2 启动服务

```bash
uvicorn app.main:app --host 0.0.0.0 --port 38000
```


统一端口：`38000`

### 3.3 健康检查

```bash
curl http://127.0.0.1:38000/api/v1/health
```

### 3.4 常用 API 验证

```bash
# 背景移除
curl -X POST "http://localhost:38000/api/v1/reconstruction/remove-background" \
  -F "image=@test.jpg"

# 意图分析
curl -X POST "http://localhost:38000/api/v1/retrieval/analyze" \
  -F "image=@room.jpg" \
  -F "voice_command=这里放个落地灯"

# 全链路重构（返回真实 PLY）
curl -X POST "http://localhost:38000/api/v1/reconstruction/pipeline" \
  -F "image=@test.jpg" \
  -F "width=30" \
  -F "height=50" \
  -F "length=20"

# 商品检索
curl -X POST "http://localhost:38000/api/v1/retrieval/search" \
  -H "Content-Type: application/json" \
  -d '{"query": "北欧风落地灯", "limit": 5}'
```

## 4. 运行方式与环境配置（当前推荐）

当前推荐方案：一台笔记本运行 server，手机与笔记本在同一局域网下联调。

1. 本机双环境（推荐）
- server 环境负责 FastAPI + BiRefNet + Zero123++
- LGM 独立环境负责 3DGS 推理
- server 通过子进程调用 LGM，避免重依赖冲突

2. 本机单环境（可选）
- 不设置 `LGM_PYTHON`（或置空）
- 三个模型在同一 Python 环境中运行

说明：当前配置支持外部 OpenAI 兼容 LLM（`LLM_BASE_URL`、`LLM_API_KEY`、`LLM_MODEL`）与本地模型路径并存。

示例（本机双环境）在 `server/.env` 中设置：

```dotenv
LGM_PYTHON=models\lgm\LGM-main\.conda\lgm\python.exe
LGM_VIEW_INDICES=0,1,2,3
```

Android 模拟器访问本机后端：`http://10.0.2.2:38000/`

局域网真机访问：`http://<笔记本局域网IP>:38000/`

Windows 防火墙放行示例（管理员 PowerShell）：

```powershell
netsh advfirewall firewall add rule name="RealityLink 38000" dir=in action=allow protocol=TCP localport=38000
```

## 5. 模型下载与缓存（SigLIP + Depth）

控制层视角仲裁用到：

1. `google/siglip-base-patch16-224`
2. `depth-anything/Depth-Anything-V2-Small-hf`

补充：服务端配置里深度主路径优先为 `models/depth-anything-v3`，并保留 V2 HF 目录作为兼容回退。

建议统一缓存根：

- `HF_HOME=.\models\hf_cache`
- `HUGGINGFACE_HUB_CACHE=.\models\hf_cache\transformers`
- `TRANSFORMERS_CACHE=.\models\hf_cache\transformers`

PowerShell 下载示例：

```powershell
$env:HF_HOME = ".\models\hf_cache"
$env:HUGGINGFACE_HUB_CACHE = ".\models\hf_cache\transformers"
$env:TRANSFORMERS_CACHE = ".\models\hf_cache\transformers"

New-Item -ItemType Directory -Force -Path ".\models" | Out-Null

python -m pip install -U huggingface_hub

python -c "from huggingface_hub import snapshot_download; snapshot_download(repo_id='google/siglip-base-patch16-224', local_dir='./models/siglip-base-patch16-224')"
python -c "from huggingface_hub import snapshot_download; snapshot_download(repo_id='depth-anything/Depth-Anything-V2-Small-hf', local_dir='./models/depth-anything-v2-small-hf')"

$env:VIEW_SELECTOR_SEMANTIC_MODEL = ".\models\siglip-base-patch16-224"
$env:DEPTH_MODEL_HF = ".\models\depth-anything-v2-small-hf"
```

验证配置命中本地快照：

```powershell
Push-Location .\server
try {
  $env:HF_HOME = "..\models\hf_cache"
  $env:VIEW_SELECTOR_SEMANTIC_MODEL = "..\models\siglip-base-patch16-224"
  $env:DEPTH_MODEL_HF = "..\models\depth-anything-v2-small-hf"
  Remove-Item Env:HUGGINGFACE_HUB_CACHE -ErrorAction SilentlyContinue
  ..\realitylink\python.exe -c "from app.config import settings; print('semantic=', settings.view_selector_semantic_model); print('depth_hf=', settings.depth_model_hf)"
} finally {
  Pop-Location
}
```

## 6. Windows 端到端复现（三模型串联）

目标链路：去背(BiRefNet) -> 多视角(Zero123++) -> 3DGS(LGM)

- 复现文档：`docs/reproducible_pipeline.md`
- 测试脚本：`test_pipeline.py`

示例：

```powershell
python test_pipeline.py --image path\to\input.jpg --out-dir outputs --save-rmbg
```

## 7. Android 开发（精简版）

### 7.1 打开项目

在 Android Studio 中打开 `RealityLink/android`，等待 Gradle 同步。

### 7.2 运行说明

- UI 测试：模拟器或真机均可
- AR 测试：必须使用支持 ARCore 的真机

### 7.3 服务器地址

编辑 `android/app/src/main/java/com/realitylink/network/ApiClient.kt`：

```kotlin
private const val BASE_URL = "http://10.0.2.2:38000/"
```

常用取值：

- 模拟器访问本机：`http://10.0.2.2:38000/`
- 真机访问局域网电脑：`http://192.168.x.x:38000/`（当前推荐）

### 7.4 AR 黑屏排查

优先检查：

1. 相机权限是否允许
2. Google Play Services for AR 是否安装且可用
3. 设备是否在 ARCore 支持列表中
4. Logcat 是否出现 `SecurityException` / `UnavailableDeviceNotCompatibleException`

完整排查文档：`docs/ar_troubleshooting.md`

## 8. 局域网部署建议（当前方案）

目标：一台笔记本跑后端，Android 真机通过同一 Wi-Fi 调用接口。

建议配置：

- GPU: 12GB+（建议 24GB）
- CPU/RAM: 8 核 / 32GB
- 磁盘: 200GB SSD
- 系统: Windows 11 或 Ubuntu 22.04

联调步骤建议：

1. 笔记本启动服务并绑定 `0.0.0.0:38000`
2. 记录笔记本局域网 IP（例如 `192.168.1.23`）
3. Windows 防火墙放行 38000 端口（仅内网）
4. 手机和笔记本连接同一局域网，关闭访客隔离/AP 隔离
5. Android `BASE_URL` 改为 `http://<笔记本IP>:38000/`
6. 手机浏览器访问 `http://<笔记本IP>:38000/api/v1/health` 验证连通

后续如果需要外网访问，再增加反向代理与 HTTPS。

## 9. 项目目录（核心）

```
RealityLink/
├── server/
│   ├── app/
│   │   ├── main.py
│   │   ├── config.py
│   │   ├── routers/
│   │   │   ├── retrieval.py
│   │   │   ├── reconstruction.py
│   │   │   └── agent.py
│   │   └── services/
│   │       ├── vlm_service.py
│   │       ├── background_removal.py
│   │       ├── multiview_generation.py
│   │       ├── gaussian_generation.py
│   │       ├── product_search.py
│   │       ├── phase1_orchestrator.py
│   │       └── agent_service.py
│   └── requirements.txt
├── android/
├── models/
├── scripts/
└── docs/
```

## 10. 模型与资源需求

### 模型清单

| 模型 | 大小 | 用途 | 必需 |
|------|------|------|:----:|
| BiRefNet | 424MB | 背景移除 | 是 |
| Zero123++ | 5.2GB | 多视角生成 | 是 |
| LGM | 4.7GB | 3DGS 生成 | 是 |
| SigLIP Base Patch16 224 | ~0.4GB | 视角语义仲裁 | 推荐 |
| Depth Anything V2 Small HF / V3 | ~0.1GB+ | 深度约束与回退 | 推荐 |
| AutoGLM/GLM-4V（可选） | 依模型而定 | GUI Agent | 否（当前未部署） |

外部 API 依赖：

- 商品检索：`RAINFOREST_API_KEY` 或 `SCRAPERAPI_KEY`（二选一或同时配置）
- VLM 分析：`LLM_BASE_URL` / `LLM_API_KEY` / `LLM_MODEL`

### 硬件要求

| 环境 | 配置 | 说明 |
|------|------|------|
| 单机笔记本（当前推荐） | NVIDIA GPU 12GB+ VRAM | RTX 3080/4070 及以上 |
|  | CUDA 11.8+ | 需编译 `diff-gaussian-rasterization` |
|  | 32GB+ RAM | 模型加载需要 |
| 本地开发补充 | Mac M1/M2/M3 | 部分功能可用（MPS） |
| Android 设备 | Android 8.0+ | 基础功能 |
|  | 支持 ARCore | AR 功能必需 |

## 11. 开发路线（下一步）

1. Agent 端到端执行：将 `routers/agent.py` 接入真实 `AgentService.execute_purchase_flow`
2. Agent 视觉定位：分辨率改为 ADB 实时读取，替代固定坐标
3. Android AR：补齐 Vulkan 3DGS 渲染与 `.ply` 加载
4. 稳定性工程：补任务状态追踪与失败重试

## 12. License

MIT License

## 13. 致谢

- [BiRefNet](https://github.com/ZhengPeng7/BiRefNet) - 背景移除
- [Zero123++](https://github.com/SUDO-AI-3D/zero123plus) - 多视角生成
- [LGM](https://github.com/3DTopia/LGM) - 3D 高斯生成
- [GLM-4V](https://github.com/THUDM/GLM-4) - GUI Agent（预研参考，当前未部署）
- [Rainforest API](https://www.rainforestapi.com/) - Amazon 商品数据
- [ScraperAPI](https://www.scraperapi.com/) - Amazon 结构化抓取
