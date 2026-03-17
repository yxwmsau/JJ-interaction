# RealityLink

**基于检索增强与端侧3D重构的混合现实导购智能体**

[![Python](https://img.shields.io/badge/Python-3.10+-blue.svg)](https://www.python.org/)
[![FastAPI](https://img.shields.io/badge/FastAPI-0.100+-green.svg)](https://fastapi.tiangolo.com/)
[![Android](https://img.shields.io/badge/Android-API%2026+-brightgreen.svg)](https://developer.android.com/)
[![CUDA](https://img.shields.io/badge/CUDA-11.8+-orange.svg)](https://developer.nvidia.com/cuda-toolkit)

## 项目概述

RealityLink 是一个融合多模态意图检索、瞬时3D重构与自主GUI智能体的系统级解决方案。

### 核心特性

- **🔍 意图感知**: 通过VLM理解用户模糊的空间意图
- **🛒 检索增强**: 检索真实存在的商品SKU（SerpAPI/淘宝/京东）
- **🎨 瞬时3D重构**: BiRefNet去背 → Zero123++多视角 → LGM生成3DGS
- **📱 高保真渲染**: 使用3D Gaussian Splatting在移动端实现高帧率渲染
- **🤖 自动化购买**: 通过GUI Agent自动跨APP完成比价与下单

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

---

## 控制层模型下载与缓存配置（SigLIP + Depth-Anything-V2-Small-hf）

本项目当前控制层（视角仲裁）用到两个模型：

1. SigLIP: google/siglip-base-patch16-224
2. Depth: depth-anything/Depth-Anything-V2-Small-hf

### 1) 统一本地缓存根（放在 models 下）

建议在项目根目录下使用：

- HF_HOME = .\\models\\hf_cache
- HUGGINGFACE_HUB_CACHE = .\\models\\hf_cache\\transformers
- TRANSFORMERS_CACHE = .\\models\\hf_cache\\transformers

### 2) 模型下载命令（PowerShell）

在项目根目录执行：

```powershell
$env:HF_HOME = ".\\models\\hf_cache"
$env:HUGGINGFACE_HUB_CACHE = ".\\models\\hf_cache\\transformers"
$env:TRANSFORMERS_CACHE = ".\\models\\hf_cache\\transformers"

New-Item -ItemType Directory -Force -Path ".\\models" | Out-Null

$py = "python"
& $py -m pip install -U huggingface_hub

& $py -c "from huggingface_hub import snapshot_download; snapshot_download(repo_id='google/siglip-base-patch16-224', local_dir='./models/siglip-base-patch16-224')"

& $py -c "from huggingface_hub import snapshot_download; snapshot_download(repo_id='depth-anything/Depth-Anything-V2-Small-hf', local_dir='./models/depth-anything-v2-small-hf')"

# 在当前终端中改为本地目录调用（与其它 models/* 一致）
$env:VIEW_SELECTOR_SEMANTIC_MODEL = ".\\models\\siglip-base-patch16-224"
$env:DEPTH_MODEL_HF = ".\\models\\depth-anything-v2-small-hf"
```

### 3) 队友如何改成自己的缓存路径

如果队友目录结构不同，改这三处即可：

1. 启动环境变量
   - HF_HOME
   - HUGGINGFACE_HUB_CACHE
   - TRANSFORMERS_CACHE

2. 启动脚本
   - scripts/run_server.ps1
   - 把 .\\models\\hf_cache 改成自己的相对路径，或改成自己的绝对路径

3. 自定义环境变量（可选）
   - VIEW_SELECTOR_SEMANTIC_MODEL
   - DEPTH_MODEL_HF

### 4) 验证是否命中本地快照

```powershell
Push-Location .\server
try {
   $env:HF_HOME = "..\\models\\hf_cache"
   $env:VIEW_SELECTOR_SEMANTIC_MODEL = "..\\models\\siglip-base-patch16-224"
   $env:DEPTH_MODEL_HF = "..\\models\\depth-anything-v2-small-hf"
  Remove-Item Env:HUGGINGFACE_HUB_CACHE -ErrorAction SilentlyContinue
  ..\realitylink\python.exe -c "from app.config import settings; print('semantic=', settings.view_selector_semantic_model); print('depth_hf=', settings.depth_model_hf)"
} finally {
  Pop-Location
}
```

输出为本地 snapshots 绝对路径即表示配置生效。
<img width="661" height="521" alt="流程 drawio" src="https://github.com/user-attachments/assets/bfd3a834-5c83-49ba-b7c0-09190721793f" />



---

## 实现状态

### 已打通（按实际代码） ✅

| 模块 | 关键文件 | 当前状态 |
|------|---------|---------|
| Phase 1: 环境分析 + 意图检索 | `routers/retrieval.py` + `services/vlm_service.py` + `services/phase1_orchestrator.py` | 已打通：`/analyze` 会走 LLM 意图分析 + 商品候选生成，并写入 artifact |
| 商品检索多平台 | `services/product_search.py` | 已打通：支持 `official / serpapi / demo` 多策略与降级 |
| Phase 2: 去背 | `services/background_removal.py` | 已打通：BiRefNet 实推理，返回 RGBA PNG |
| Phase 2: 多视角 | `services/multiview_generation.py` | 已打通：Zero123++ 正常路径可用；加载失败时有 fallback 视角生成 |
| Phase 2: 3DGS | `services/gaussian_generation.py` + `routers/reconstruction.py` | 已打通：LGM 子进程推理，输出真实 `.ply`，`/pipeline` 全链路可跑 |
| 下载与健康检查 | `routers/reconstruction.py` + `routers/health.py` | 已打通：`/download/{task_id}`、`/api/v1/health` 可用于线上可用性检测 |
| Android 到云端链路 | `network/RealityLinkApi.kt` + `data/RealityLinkRepository.kt` + `ui/ReconstructionViewModel.kt` | 已打通：支持上传图片+尺寸，调用 `/reconstruction/pipeline` |

### 待完善（按实际代码） ⚠️

| 模块 | 关键文件 | 现状 | 说明 |
|------|---------|------|------|
| Agent Router 端到端执行 | `server/app/routers/agent.py` | 部分占位 | `/execute` 当前返回 mock steps，尚未接入真实 `AgentService` |
| Agent 视觉定位精度 | `server/app/services/agent_service.py` | 部分实现 | `_find_element` 已接入 LLM JSON grounding 逻辑，但失败回退固定坐标，且完整购买流还有多个 TODO |
| 重构任务状态追踪 | `server/app/routers/reconstruction.py` | 占位 | `/status/{task_id}` 目前返回固定进度（TODO） |
| Android AR 原生渲染 | `android/app/src/main/cpp/` | 框架阶段 | JNI/Native 入口已在，Vulkan 3DGS 渲染细节待补齐 |

> 📦 AR渲染参考实现：https://github.com/endlessbh/AR_test

---

## 运行环境配置

当前这套集成支持两种运行方式：

- **本机测试（可选双环境）**：用于快速验证功能可行、避免依赖版本互相干扰
   - RealityLink server 环境：FastAPI + BiRefNet + Zero123++（diffusers/transformers/torch 等），建议用仓库自带的前缀环境：`realitylink/`
   - LGM 专用环境：只负责 LGM 推理（包含 CUDA 扩展 / xformers / 特定版本组合），建议用：`models/lgm/LGM-main/.conda/lgm`
   - server 侧会用 **子进程** 调用 LGM（不会把 LGM 的重依赖 import 到 server 进程里）

- **云端部署（单环境统一部署）**：三个模型统一安装在同一个运行环境中
   - 不设置 `LGM_PYTHON`（或设置为空），server 会直接用自身解释器运行 LGM 子进程
   - 需要确保该环境已安装 LGM 所需依赖（含 CUDA 扩展）且 `models/lgm/LGM-main` 可用

配置方法（示例：本机双环境）：
- 复制 `server/.env.example` 为 `server/.env`
- 在 `server/.env` 里设置：
   - `LGM_PYTHON=models\lgm\LGM-main\.conda\lgm\python.exe`
   - `LGM_VIEW_INDICES=0,1,2,3`

启动方法（PowerShell）：
```powershell
conda activate <YOUR_ENV>
cd .\RealityLink\server
python -m pip install -r requirements.txt
python -m uvicorn app.main:app --host 0.0.0.0 --port 38000
```

> **端口统一说明**：项目所有配置已统一使用 **38000** 端口。

如果你在 Windows 上遇到“工作目录不一致导致 `ModuleNotFoundError: No module named 'app'` / 代理影响本地请求”等问题，推荐用仓库脚本启动：

```powershell
./scripts/run_server.ps1
```

Android 模拟器访问本机后端请使用：`http://10.0.2.2:38000/`

---

## Windows 本机复现（三模型串联）

如果你要在任意机器上复现 “去背(BiRefNet) → 多视角(Zero123++) → 3DGS(LGM)” 并做端到端验证：

- 云端单环境部署（权威）： [docs/reproducible_pipeline.md](docs/reproducible_pipeline.md)
- 端到端测试脚本： [test_pipeline.py](test_pipeline.py)

示例（指定任意测试图片并保存输出）：

```powershell
python test_pipeline.py --image path\to\input.jpg --out-dir outputs --save-rmbg
```

---

## 技术细节

### 3D重构流水线 (已完成 ✅)

完整流程：`商品图片` → `BiRefNet去背` → `Zero123++多视角` → `LGM生成3DGS` → `.ply文件`

- server 侧通过子进程调用 `models/lgm/LGM-main/infer_from_views.py`
- 输入：Zero123++ 生成的多视角图（默认取 4 张喂给 LGM）
- 输出：`models/outputs/<task_id>/<task_id>.ply`

如果编译遇到问题，请参考 [docs/reproducible_pipeline.md](docs/reproducible_pipeline.md)（重点是安装/编译 `diff-gaussian-rasterization-main`）。

---

### GUI Agent视觉定位 (待完善 ⚠️)

**现状**: 已接入 LLM 视觉定位调用，但仍有失败回退与流程占位
```python
async def _find_element(self, screenshot, element_description):
    result = await llm.chat_json(prompt=prompt, image_bytes=screenshot)
    x = int(result.get("x", 0.5) * 1080)
    y = int(result.get("y", 0.5) * 2400)
    return (x, y)
```

**待实现**:
- 将 `routers/agent.py` 的 mock 流程接入真实 `AgentService.execute_purchase_flow`
- 将屏幕分辨率从固定值改为 ADB 实时读取
- 完成搜索按钮、商品选择、规格选择、下单按钮等 TODO 步骤

**如何修复**:
```python
# 下一步建议
async def _find_element(self, screenshot, element_description):
    size = await adb_get_screen_size()  # 动态读取分辨率
    result = await llm.chat_json(prompt=grounding_prompt, image_bytes=screenshot)
    x = int(result["x"] * size.width)
    y = int(result["y"] * size.height)
    return (x, y)
```

- 建议先在固定机型上标定 prompt 和坐标映射，再扩展多分辨率机型

---

## 项目结构

```
RealityLink/
├── server/                     # 云端服务 (FastAPI)
│   ├── app/
│   │   ├── main.py            # 应用入口
│   │   ├── config.py          # 配置 (模型路径等)
│   │   ├── routers/           # API路由
│   │   │   ├── retrieval.py   # Phase 1: 意图分析 ✅
│   │   │   ├── reconstruction.py  # Phase 2: 3D重构 ✅
│   │   │   └── agent.py       # Phase 4: Agent ⚠️
│   │   └── services/          # 业务逻辑
│   │       ├── vlm_service.py         # ✅ 完整实现
│   │       ├── background_removal.py  # ✅ BiRefNet
│   │       ├── multiview_generation.py # ✅ Zero123++
│   │       ├── gaussian_generation.py  # ✅ LGM
│   │       ├── product_search.py       # ✅ 多平台商品检索
│   │       ├── phase1_orchestrator.py  # ✅ Phase1流程编排
│   │       └── agent_service.py        # ⚠️ 视觉定位待实现
│   └── requirements.txt
│
├── android/                    # Android客户端
│   ├── app/src/main/java/com/realitylink/
│   │   ├── MainActivity.kt          # 主界面 ✅
│   │   ├── ui/
│   │   │   ├── IntentPerceptionViewModel.kt  # Phase1 ✅
│   │   │   └── ReconstructionViewModel.kt    # Phase2 ✅
│   │   ├── ar/
│   │   │   └── ARViewActivity.kt     # AR视图 ✅
│   │   └── network/
│   │       └── ApiClient.kt          # API客户端 ✅
│   └── cpp/                    # Native渲染 (待完善)
│
├── models/                     # AI模型 (需下载)
├── scripts/                    # 部署脚本
│   ├── run_server.ps1          # Windows启动脚本
│   └── setup_models.sh         # 模型下载脚本
└── docs/                       # 技术文档
    ├── reproducible_pipeline.md  # 本地部署指南
    └── ar_troubleshooting.md     # AR故障排查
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
cp .env.example .env
pip install -r requirements.txt
uvicorn app.main:app --host 0.0.0.0 --port 38000
```

### 4. 测试已实现的API
```bash
# 背景移除 (已实现 ✅)
curl -X POST "http://localhost:38000/api/v1/reconstruction/remove-background" \
  -F "image=@test.jpg"

# VLM分析 (已实现 ✅)
curl -X POST "http://localhost:38000/api/v1/retrieval/analyze" \
  -F "image=@room.jpg" \
  -F "voice_command=这里放个落地灯"

# 3DGS 生成（真实 PLY ✅，支持尺寸参数）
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

---

## 云端部署（推荐方案）

你这个场景是**小比赛**，结论很直接：

✅ **租一台 GPU 云服务器就够了**（先稳定跑通全链路，比“上来就拆微服务”更划算）。

本项目包含重模型推理（BiRefNet + Zero123++ + LGM），推荐使用“单台 GPU 云主机 + FastAPI + Nginx”。

### 比赛推荐方案：单机 GPU 云主机（直接可落地）

适用场景：比赛 Demo、MVP、单团队维护。

**推荐配置（比赛够用）**
- GPU：NVIDIA 12GB 显存起步（建议 24GB，容错更高）
- CPU/RAM：8 vCPU / 32GB RAM
- 磁盘：200GB SSD（模型缓存和输出会占空间）
- 系统：Ubuntu 22.04

### 具体操作流程（一步一步照做）

1. **创建服务器并开放端口**
   - 安全组放行：`22`（SSH）、`80`、`443`、`38000`（若暂时不走 Nginx）
   - 登录服务器后建议先更新系统
   ```bash
   sudo apt update && sudo apt -y upgrade
   ```

2. **安装 Python 与基础依赖**
   ```bash
   sudo apt install -y python3 python3-venv python3-pip git curl
   ```

3. **克隆项目并安装依赖**
   ```bash
   git clone https://github.com/BohanSu/RealityLink.git
   cd RealityLink/server
   python3 -m venv .venv
   source .venv/bin/activate
   pip install -U pip
   pip install -r requirements.txt
   ```

4. **配置环境变量**
   ```bash
   cp .env.example .env
   ```
   编辑 `server/.env`，比赛最少要填：
   - `LLM_BASE_URL`
   - `LLM_API_KEY`
   - `LLM_MODEL`
   - `SERPAPI_API_KEY`（可选但强烈建议）

5. **准备模型目录**
   - 按仓库说明把模型放在 `RealityLink/models/`（或在 `.env` 改为你的绝对路径）
   - 确保 Zero123++ 与 LGM 路径可用（`ZERO123_MODEL`、`LGM_*`）

6. **启动后端服务（先前台验证）**
   ```bash
   cd /path/to/RealityLink/server
   source .venv/bin/activate
   uvicorn app.main:app --host 0.0.0.0 --port 38000
   ```

7. **验收接口**
   ```bash
   curl http://127.0.0.1:38000/api/v1/health
   ```
   返回 `status=healthy` 再继续。

8. **改成后台常驻（systemd，推荐）**
   新建 `/etc/systemd/system/realitylink.service`：
   ```ini
   [Unit]
   Description=RealityLink FastAPI Service
   After=network.target

   [Service]
   User=ubuntu
   WorkingDirectory=/home/ubuntu/RealityLink/server
   Environment="PYTHONUNBUFFERED=1"
   ExecStart=/home/ubuntu/RealityLink/server/.venv/bin/uvicorn app.main:app --host 0.0.0.0 --port 38000
   Restart=always
   RestartSec=5

   [Install]
   WantedBy=multi-user.target
   ```
   启动：
   ```bash
   sudo systemctl daemon-reload
   sudo systemctl enable realitylink
   sudo systemctl start realitylink
   sudo systemctl status realitylink
   ```

9. **（可选但推荐）前置 Nginx + HTTPS**
   - 将域名反代到 `127.0.0.1:38000`
   - 用 certbot 配 TLS 证书

10. **Android 连接云端**
   - 修改 `android/app/src/main/java/com/realitylink/network/ApiClient.kt`
   - 把 `BASE_URL` 改成你的服务器地址（推荐 HTTPS 域名）

> Android 端连接云端时，将 `ApiClient.kt` 中 `BASE_URL` 改为你的云服务器地址（推荐 HTTPS 域名）。

### 方案 B（扩展期）：前后端分层 + 异步任务

当并发提高时建议拆分为：
- **API 层（CPU）**：请求接入、参数校验、任务编排
- **推理层（GPU）**：执行 BiRefNet / Zero123++ / LGM
- **存储层**：对象存储保存中间图与 `.ply` 成果
- **队列层**：使用 Redis + 队列做异步削峰

这样做的核心收益：避免 API 被长时 GPU 推理阻塞，且可以独立横向扩展 GPU Worker。

### 生产上线建议（必做）

- 使用 Nginx/Caddy 做反向代理和 TLS（HTTPS）
- 将 `allow_origins=["*"]` 改为明确白名单域名
- API Key 放在 `.env` 或 Secret Manager，不写入仓库
- 为 `outputs` 与模型缓存目录设置独立磁盘和定期清理策略
- 监控至少覆盖：GPU 显存、请求耗时、任务失败率、磁盘使用率

### Docker 说明

仓库内提供了 `server/Dockerfile` 作为容器化基础示例。生产使用时建议补齐：
- 模型目录挂载（避免镜像内打包超大模型）
- 持久化输出目录挂载
- 反向代理与 TLS
- 日志与监控采集

---

## 模型清单

| 模型 | 大小 | 用途 | 必需 |
|------|------|------|:----:|
| BiRefNet | 424MB | 背景移除 | ✅ |
| Zero123++ | 5.2GB | 多视角生成 | ✅ |
| LGM | 4.7GB | 3DGS生成 | ✅ |
| Depth Anything | 95MB | 深度估计 | ⚪ |
| GLM-4V-9B | 18GB | GUI Agent | ⚪ |

> **外部 API 依赖**：
> - 商品检索：推荐配置 `SERPAPI_API_KEY`
> - VLM 分析：推荐配置 `LLM_BASE_URL` / `LLM_API_KEY` (OpenAI 兼容)

---

## Android 端开发指南

### 在 Android Studio 中使用本项目

#### 1. 环境准备
- **Android Studio**: 下载最新版 [Android Studio](https://developer.android.com/studio)
- **JDK**: Java 17 (Android Studio 自带)
- **Android SDK**: API 26+ (Android 8.0+)
- **设备**: 
  - 测试UI: Android模拟器或真机均可
  - 测试AR功能: **必须使用支持ARCore的真机** ([设备列表](https://developers.google.com/ar/devices))

---

#### 2. 打开项目

1. 启动 Android Studio
2. 选择 **File → Open**
3. 导航到 `RealityLink/android` 目录
4. 点击 **OK**
5. 等待 Gradle 同步完成（首次需要下载依赖，约 5-10 分钟）

**如果遇到 Gradle 同步失败**：
- 检查网络连接
- 或配置 Gradle 镜像加速（阿里云/腾讯云）

---

#### 3. 创建虚拟设备（可选）

如果没有真机，可以创建模拟器：

1. 点击工具栏 **Device Manager** 图标
2. 点击 **Create Device**
3. 选择设备: **Pixel 6** 或更高
4. 选择系统镜像: **API 33 (Android 13)** 或 **API 34 (Android 14)**
   - 架构选择 **x86_64** (速度更快)
5. 点击 **Finish**

⚠️ **注意**: 模拟器不支持 ARCore，AR 功能需要真机测试

---

#### 4. 连接真机（推荐）

**真机配置步骤**：
```
1. 手机设置 → 关于手机 → 连续点击"版本号"7次（开启开发者模式）
2. 设置 → 开发者选项 → 启用"USB调试"
3. USB 连接电脑，手机弹出授权提示，点击"允许"
4. Android Studio 顶部设备下拉菜单会显示你的手机
```

**真机要求**：
- Android 8.0+ (API 26+)
- 支持 ARCore（Google Pixel、三星 Galaxy S/Note 系列、华为 P/Mate 系列等）
- 支持 Vulkan 1.0+（大部分 2018 年后的旗舰机）

---

#### 5. 运行应用

1. 选择设备: 顶部工具栏设备下拉菜单
2. 点击绿色 **Run** 按钮 (或按 `Shift + F10`)
3. 等待编译完成（首次约 2-3 分钟）
4. 应用会自动安装并启动

**查看日志**：
- 底部 **Logcat** 面板查看运行日志
- 搜索 `RealityLink` 过滤应用日志

---

#### 6. 项目结构

```
android/
├── app/
│   ├── src/main/
│   │   ├── java/com/realitylink/
│   │   │   ├── MainActivity.kt          # 主界面（已实现UI框架）
│   │   │   ├── ar/
│   │   │   │   └── ARGaussianView.kt   # AR渲染视图（待实现）
│   │   │   ├── network/
│   │   │   │   ├── ApiClient.kt        # 网络请求客户端
│   │   │   │   └── RealityLinkApi.kt   # API接口定义
│   │   │   └── ui/theme/               # Material 3 主题
│   │   ├── cpp/                        # C++ 原生代码
│   │   │   ├── gaussian_renderer.cpp   # 3DGS 渲染（待实现）
│   │   │   └── depth_processor.cpp     # 深度处理
│   │   ├── res/                        # 资源文件
│   │   └── AndroidManifest.xml         # 应用配置
│   └── build.gradle.kts                # 应用级构建配置
├── build.gradle.kts                     # 项目级构建配置
└── gradle.properties                    # Gradle 配置
```

---

#### 7. 修改服务器地址

连接云端服务前，需要配置服务器地址：

打开 `android/app/src/main/java/com/realitylink/network/ApiClient.kt`，修改：

```kotlin
private const val BASE_URL = "http://10.0.2.2:38000/"  // 默认值
```

**修改为**：
- **模拟器访问本机**: `http://10.0.2.2:38000/`
- **真机访问局域网电脑**: `http://192.168.x.x:38000/` (替换为你的电脑IP)
  - Windows 查看IP: `ipconfig`
  - Mac/Linux 查看IP: `ifconfig`
- **真机访问云服务器**: `http://你的服务器IP:38000/`

> **当前配置**：项目默认配置为真机调试模式，BASE_URL 已设置为局域网 IP。如需切换回模拟器，请修改 `ApiClient.kt` 中的 `BASE_URL`。

---

#### 8. 常用开发操作

| 操作 | 快捷键 | 说明 |
|------|--------|------|
| 运行 | `Shift + F10` | 编译并运行 |
| 调试 | `Shift + F9` | 断点调试 |
| 停止 | `Ctrl + F2` | 停止运行 |
| 查找文件 | `Ctrl + Shift + N` | 快速打开文件 |
| 格式化代码 | `Ctrl + Alt + L` | 自动格式化 |
| Apply Changes | `Ctrl + F10` | 热更新 UI 代码 |

---

#### 9. 当前功能状态

| 模块 | 状态 | 说明 |
|------|------|------|
| 主界面 | ✅ | 四大功能模块展示 |
| Phase 1 界面 | ✅ | VLM分析 + 商品检索（SerpAPI真实数据）|
| Phase 2 界面 | ✅ | 图片选择 + 尺寸输入 + 分步手动控制 |
| Phase 3 界面 | ✅ | AR渲染提示页面 |
| Phase 4 界面 | ✅ | Agent执行界面 |
| 网络请求 | ✅ | 已对接后端完整流程 |
| 服务端 3D 生成 | ✅ | 去背→多视角→LGM 全流程 |
| ARCore 渲染 | ❌ | 待实现 Vulkan 渲染 |
| 3DGS 显示 | ❌ | 待实现 C++ 渲染器 |

---

#### 10. 常见问题

**Q: Gradle 同步失败**  
A: 检查网络，或在 `gradle.properties` 中配置镜像：
```properties
systemProp.https.proxyHost=mirrors.aliyun.com
systemProp.https.proxyPort=443
```

**Q: 模拟器启动很慢**  
A: 
1. 确保启用了硬件加速（Intel HAXM / AMD Hypervisor）
2. 选择 x86_64 架构的系统镜像
3. 增加模拟器 RAM 到 4GB+

**Q: 真机连接不上**  
A:
1. 检查 USB 线质量（建议原装线）
2. 手机设置中重新授权 USB 调试
3. 运行 `adb devices` 检查设备识别

**Q: 编译报错 "Native library not found"**  
A: 正常现象，C++ 库尚未编译，不影响 UI 测试

**Q: AR 功能测试**  
A: **必须使用支持 ARCore 的真机**，模拟器不支持

**Q: AR 相机黑屏问题**  
A: 如果真机上启动 AR 出现黑屏，按以下步骤排查：

1. **检查相机权限**：
   - 首次启动会弹出权限请求，必须点击"允许"
   - 如果拒绝了，去 设置 → 应用 → RealityLink → 权限 → 启用相机

2. **检查 ARCore 安装**：
   - 从 Google Play 安装 [Google Play Services for AR](https://play.google.com/store/apps/details?id=com.google.ar.core)
   - 或访问 https://developers.google.com/ar/develop/downloads
   - 需要版本 1.31.0+

3. **查看错误日志**：
   - Android Studio → Logcat → 搜索 "ARCore" 或 "ARViewActivity"
   - 常见错误：
     - `UnavailableDeviceNotCompatibleException` → 设备不支持 ARCore
     - `SecurityException` → 相机权限未授予
     - `Session 初始化失败` → ARCore 服务异常

4. **验证设备支持**：
   - 访问 https://developers.google.com/ar/devices
   - 确认你的手机型号在列表中
   - 部分国产机需要安装完整 Google 服务框架

5. **重启 ARCore 服务**（如果已安装）：
   ```
   设置 → 应用 → Google Play Services for AR → 强行停止 → 清除缓存 → 重新打开 APP
   ```

6. **临时调试方案**：
   - 打开 [ARViewActivity.kt](android/app/src/main/java/com/realitylink/ar/ARViewActivity.kt#L75)
   - 在 `onResume()` 的第 75 行附近查看 overlay 提示信息
   - 代码会显示具体的失败原因

📖 **完整故障排查指南**：[docs/ar_troubleshooting.md](docs/ar_troubleshooting.md)

---

#### 11. 下一步开发

1. **UI 完善**: 添加商品卡片、图片选择器、加载动画
2. **网络集成**: 实现真实的 API 调用
3. **AR 渲染**: 完成 C++ Vulkan 3DGS 渲染器
4. **相机集成**: 使用 CameraX 实现相机预览
5. **权限管理**: 添加相机、存储权限请求

---

## 后续开发建议

1. ~~**优先完成LGM集成**~~ ✅ 已完成
   - 服务端已实现完整 BiRefNet → Zero123++ → LGM 流水线

2. ~~**对接电商API**~~ ✅ 已完成
   - 支持 SerpAPI (Google Shopping)、淘宝、京东多平台
   - 自动从标题提取商品尺寸

3. **完成视觉定位** - Agent的关键能力
   - 测试GLM-4V的grounding能力
   - 确定有效的prompt格式

4. **完善Android端** - 实现AR渲染
   - Vulkan 3DGS渲染器
   - 加载服务端生成的 `.ply` 文件并在 AR 场景中展示

---

## 硬件要求

| 环境 | 配置 | 说明 |
|------|------|------|
| **云端服务器** | NVIDIA GPU (12GB+ VRAM) | RTX 3080/4070 及以上 |
| | CUDA 11.8+ | 需编译 diff-gaussian-rasterization |
| | 32GB+ RAM | 模型加载需要 |
| **本地开发** | Windows + CUDA | 3D重构全流程已验证 |
| | Mac M1/M2/M3 | 部分功能可用（MPS后端） |
| **Android设备** | Android 8.0+ | 基础功能 |
| | 支持ARCore | AR功能必需 |

---

## License

MIT License

---

## 致谢

- [BiRefNet](https://github.com/ZhengPeng7/BiRefNet) - 背景移除
- [Zero123++](https://github.com/SUDO-AI-3D/zero123plus) - 多视角生成
- [LGM](https://github.com/3DTopia/LGM) - 3D高斯生成
- [GLM-4V](https://github.com/THUDM/GLM-4) - GUI Agent
- [SerpAPI](https://serpapi.com/) - 商品检索
