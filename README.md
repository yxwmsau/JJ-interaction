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
| **多视角生成** | `multiview_generation.py` | ✅ Windows CUDA 已跑通 | 使用 diffusers custom pipeline 加载 Zero123++（`inference.py`） |
| **3DGS生成** | `gaussian_generation.py` | ✅ Windows CUDA 已跑通 | server 侧子进程调用 `models/lgm/LGM-main` 生成真实 PLY |
| **视觉定位** | `agent_service.py` | **返回固定坐标** | GLM-4V grounding未集成，见下文详解 |
| **商品检索** | `retrieval.py` | Mock数据 | 需要对接电商API |
| **AR渲染** | `android/cpp/` | 头文件占位 | 需要完整Vulkan实现 |  

###### https://github.com/endlessbh/AR_test
---

## 重要：运行环境（本机测试 vs 云端部署）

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
   - `LGM_PYTHON=E:\ruanchaung\RealityLink\models\lgm\LGM-main\.conda\lgm\python.exe`
   - `LGM_VIEW_INDICES=0,1,2,3`

启动方法（PowerShell）：
```powershell
conda activate E:\ruanchaung\RealityLink\realitylink
cd E:\ruanchaung\RealityLink\server
python -m pip install -r requirements.txt
python -m uvicorn app.main:app --host 0.0.0.0 --port 8000
```

如果你在 Windows 上遇到“工作目录不一致导致 `ModuleNotFoundError: No module named 'app'` / 代理影响本地请求”等问题，推荐用仓库脚本启动：

```powershell
./scripts/run_server.ps1
```

Android 模拟器访问本机后端请使用：`http://10.0.2.2:8000/`

---

## Windows 本机复现（三模型串联）

如果你要在任意机器上复现 “去背(BiRefNet) → 多视角(Zero123++) → 3DGS(LGM)” 并做端到端验证：

- 云端单环境部署（权威）： [docs/reproducible_pipeline.md](docs/reproducible_pipeline.md)
- 端到端测试脚本： [test_pipeline.py](test_pipeline.py)

示例（指定任意测试图片并保存输出）：

```powershell
E:\ruanchaung\RealityLink\realitylink\python.exe test_pipeline.py --image E:\path\to\input.jpg --out-dir E:\path\to\outputs --save-rmbg
```

---

## 未完成模块详解

### 1. LGM 3D高斯生成 (gaussian_generation.py)

**现状**: ✅ Windows CUDA 已跑通并输出真实 `.ply`。

实现说明：
- server 侧通过子进程调用 `models/lgm/LGM-main/infer_from_views.py`
- 输入：Zero123++ 生成的多视角图（默认取 4 张喂给 LGM）
- 输出：`models/outputs/<task_id>/<task_id>.ply`

如果你的机器跑不起来，优先按 [docs/reproducible_pipeline.md](docs/reproducible_pipeline.md) 排查（重点是安装/编译 `diff-gaussian-rasterization-main`）。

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

**现状**: ✅ Windows CUDA 已跑通。

注意：必须用包含 `inference.py` 的 HuggingFace repo（例如 `sudo-ai/zero123plus-v1.1`），否则会缺自定义 pipeline 并加载失败。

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
│   │       ├── multiview_generation.py # ✅ Windows CUDA 已跑通
│   │       ├── gaussian_generation.py  # ✅ Windows CUDA 已跑通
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

# 3DGS 生成（真实 PLY ✅）
curl -X POST "http://localhost:8000/api/v1/reconstruction/pipeline" \
   -F "image=@test.jpg"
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
private const val BASE_URL = "http://10.0.2.2:8000/"  // 默认值
```

**修改为**：
- **模拟器访问本机**: `http://10.0.2.2:8000/`
- **真机访问局域网电脑**: `http://192.168.x.x:8000/` (替换为你的电脑IP)
  - Windows 查看IP: `ipconfig`
  - Mac/Linux 查看IP: `ifconfig`
- **真机访问云服务器**: `http://你的服务器IP:8000/`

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
| Phase 1 界面 | ✅ | 意图感知与检索占位 |
| Phase 2 界面 | ✅ | 3D重构流程展示 |
| Phase 3 界面 | ✅ | AR渲染提示页面 |
| Phase 4 界面 | ✅ | Agent执行界面 |
| 网络请求 | 🔄 | 需启动云端服务 |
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
