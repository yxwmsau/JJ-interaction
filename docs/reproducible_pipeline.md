# Windows 本地部署指南：BiRefNet → Zero123++ → LGM

> 本文档通过标准化脚本解决 Windows 下 CUDA 扩展编译困难的问题。
> **核心策略**：使用 VS 2019 工具集 + 官方 CUDA 11.8 + 自动化修补脚本。
> **注意**：本文档所有命令请在 **Command Prompt (cmd)** 中执行，勿用 PowerShell。

---

## 0. 核心依赖准备（必须手动安装）

在开始之前，请务必安装以下三个系统级软件。这是成功的关键。

### 0.1 显卡驱动
确保 NVIDIA 显卡驱动已更新到最新版本。

### 0.2 Visual Studio 2022 Build Tools (关键)
下载并安装 **Visual Studio 2022 生成工具**。
在安装界面中：
1.  勾选 **“使用 C++ 的桌面开发”**。
2.  **重要**：在右侧“安装详细信息”或“单个组件”中，搜索并勾选 **`MSVC v142 - VS 2019 C++ x64/x86 生成工具`**。  
    *(原因：VS 2022 的默认编译器与 CUDA 11.8 不兼容，必须使用 v142 版本)*

### 0.3 CUDA Toolkit 11.8 (官方版)
去 NVIDIA 官网下载并安装 **CUDA Toolkit 11.8**。
*(请勿使用 `conda install cuda`，会导致头文件缺失)*

---

## 1. 正确启动工作区

为了让 VS Code 能找到编译器，**不要直接点击图标启动**。

1.  在 Windows 开始菜单搜索 **`x64 Native Tools Command Prompt for VS 2022`** 并打开。
2.  在弹出的黑框中输入命令跳转到项目并启动 VS Code：

```cmd
cd /d E:\1\RC\RealityLink
code .
```

3.  **VS Code 终端设置**：
    打开 VS Code 后，使用快捷键 `` Ctrl + ` `` 打开终端。
    **请检查终端右上角图标，确保使用的是 `Command Prompt` (cmd) 而不是 `PowerShell`。**
    如果是 PowerShell，请点击下拉箭头选择 "Select Default Profile" -> "Command Prompt"，然后点击垃圾桶图标关闭当前终端并新建一个。

---

## 2. Python 环境配置

在 VS Code 的 **CMD 终端** 中执行：

```cmd
:: 1. 创建并激活环境
conda create -y -n RC python=3.10
conda activate RC

:: 2. 安装 PyTorch (指定 CUDA 11.8 版本)
python -m pip install torch==2.2.0 torchvision==0.17.0 --index-url https://download.pytorch.org/whl/cu118

:: 3. 安装项目依赖
python -m pip install -r server/requirements.txt
```

---

## 3. 编译核心扩展 (一键完成)

我们提供了一个自动化脚本，它会处理所有的编译器版本检测、路径设置和依赖修复。

请直接运行：

```cmd
.\scripts\install_cuda_extensions.bat
```

**脚本包含的功能：**
*   自动切换到 VS 2019 (v142) 编译器。
*   强制使用系统级 CUDA 11.8。
*   修正 `ninja` 和 `numpy` 版本冲突。
*   执行 `diff-gaussian-rasterization` 的编译安装。

若看到 `[SUCCESS] Installation Completed!` 即表示成功。

**验证命令：**
```cmd
python -c "import diff_gaussian_rasterization; print('Extension load success!')"
```

---

## 4. 下载模型权重 (CMD 语法)

```cmd
:: 设置国内镜像加速
set HF_ENDPOINT=https://hf-mirror.com

:: 重要：强制使用 0.20.3 版本以兼容 transformer/tokenizers
python -m pip install huggingface_hub==0.20.3

:: 1. BiRefNet (去除背景)
huggingface-cli download ZhengPeng7/BiRefNet --local-dir .\models\birefnet --local-dir-use-symlinks False

:: 2. Zero123++ (单图转多视角)
huggingface-cli download sudo-ai/zero123plus-v1.2 --local-dir .\models\zero123plus-v1.2 --local-dir-use-symlinks False

:: 3. LGM (3D 高斯生成) - 自动创建目录
if not exist ".\models\lgm\LGM-main\pretrained" mkdir ".\models\lgm\LGM-main\pretrained"
huggingface-cli download ashawkey/LGM model_fp16_fixrot.safetensors --local-dir .\models\lgm\LGM-main\pretrained --local-dir-use-symlinks False
```

---

## 5. 启动服务

```cmd
:: 1. 生成本地配置文件 (.env) - 调用 PowerShell 脚本
powershell -ExecutionPolicy Bypass -File .\scripts\gen_local_env.ps1

:: 2. 启动服务端
cd server
python -m uvicorn app.main:app --host 0.0.0.0 --port 38000 --reload
```

---

## 6. 功能测试

新建一个终端窗口（确保已激活 `RC` 环境）：

```cmd
:: 环境自检
python scripts\doctor.py

:: 端到端生成测试
python test_pipeline.py --image test_input.png --save-rmbg
```


