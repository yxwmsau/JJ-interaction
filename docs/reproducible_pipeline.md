# 云端单环境部署步骤：BiRefNet → Zero123++ → LGM（输出 PLY）

下面以 Windows（PowerShell）为主，按顺序一步一步执行即可

---

## 0. 安装 NVIDIA Driver（必须）

这一步需要手动安装显卡驱动（装完通常要重启）。安装完成后验证：

```powershell
nvidia-smi
```

---

## 1. 安装 `cl`（VS 2022 Build Tools，必须，用于编译扩展）

### 1.1 安装

方式 A（有 `winget` 时最省事）：

```powershell
winget --version
winget install --id Microsoft.VisualStudio.2022.BuildTools -e
```

方式 B（没有 winget）：
- 手动安装 “Visual Studio 2022 Build Tools”
- 勾选工作负载：`Desktop development with C++`
- 组件确认包含：MSVC v143、Windows 10/11 SDK

### 1.2 验证（重要）

从开始菜单打开：`x64 Native Tools Command Prompt for VS 2022`，然后执行：

```powershell
where cl
cl
```

---

## 2. 安装 `nvcc`（CUDA 编译器，必须，用于编译扩展）

### 2.1 方案 A：安装 CUDA Toolkit（推荐）

手动安装 CUDA Toolkit 11.8，安装完成后重开终端：

```powershell
where nvcc
nvcc --version
`` 

### 2.2 方案 B：仅在 conda 环境中提供 nvcc（不改系统）

后面创建 conda 环境后执行：

```powershell
conda install -y -c nvidia cuda-nvcc=11.8
where nvcc
nvcc --version
```

---

## 3. 安装 Git 与 Conda

这两步你可以用图形界面安装（最稳）。安装完成后确保命令可用：

```powershell
git --version
conda --version
```

---

## 4. 获取代码

```powershell
git clone 
cd RealityLink
```

---

## 5. 创建并激活单一 conda 环境

```powershell
conda create -y -n realitylink-one python=3.10
conda activate realitylink-one
python --version
```

如果你选择了上面的“方案 B（conda nvcc）”，现在执行第 2.2。

---

## 6. 安装 Python 依赖

```powershell
python -m pip install -U pip
python -m pip install -r server/requirements.txt
```

---

## 7. 编译安装 diff-gaussian-rasterization 扩展（必须）

请在 **VS 开发者终端**（能找到 `cl` 的那个）里执行；并确保 `nvcc` 也能找到：

```powershell
where cl
where nvcc
python -m pip install -v --no-build-isolation .\models\lgm\LGM-main\diff-gaussian-rasterization-main
python -c "import diff_gaussian_rasterization; print('diff_gaussian_rasterization ok')"
```

---

## 8. 下载模型

```powershell
# 可选：国内网络
$env:HF_ENDPOINT = "https://hf-mirror.com"

python -m pip install -U huggingface_hub

huggingface-cli download ZhengPeng7/BiRefNet --local-dir .\models\birefnet --local-dir-use-symlinks False
huggingface-cli download sudo-ai/zero123plus-v1.2 --local-dir .\models\zero123plus-v1.2 --local-dir-use-symlinks False

New-Item -ItemType Directory -Force -Path .\models\lgm\LGM-main\pretrained | Out-Null
huggingface-cli download ashawkey/LGM model_fp16_fixrot.safetensors --local-dir .\models\lgm\LGM-main\pretrained --local-dir-use-symlinks False
```

---

## 9. 生成服务端配置并启动

```powershell
# 说明：这个脚本会按“你本机的仓库所在目录”生成 server/.env（机器相关的绝对路径）。
# 不要从别人机器拷贝 server/.env；每台机器都应自己运行一次。
powershell -ExecutionPolicy Bypass -File .\scripts\gen_local_env.ps1

cd .\server
python -m uvicorn app.main:app --host 0.0.0.0 --port 8000
```

---

## 10. 运行自检与端到端

```powershell
# 在 REPO_ROOT 执行
python scripts\doctor.py
python test_pipeline.py --image path\to\input.jpg --out-dir path\to\outputs --save-rmbg
```


