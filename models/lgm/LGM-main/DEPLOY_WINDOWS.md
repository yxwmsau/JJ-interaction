# LGM-main Windows 部署与跑通流程（基于本仓库实战踩坑版）

> 目标：在 **Windows + NVIDIA GPU** 上跑通 `infer.py`，生成 `*.ply` 与 `*.mp4`。
>
> 本文是“按我们这次实际部署过程”总结的可复现流程，包含关键依赖版本与常见报错的对症处理。
  
---

## 0. 前置条件（必须）

### 硬件/驱动
- NVIDIA 显卡（我们环境：RTX 4060 Laptop）。
- 驱动已安装，`nvidia-smi` 正常。

### 编译链（用于编译 CUDA 扩展）
- **CUDA Toolkit 11.8**（必须有 `nvcc`）
  - 典型路径：`C:\Program Files\NVIDIA GPU Computing Toolkit\CUDA\v11.8\bin\nvcc.exe`
- **Visual Studio 2022 Build Tools / VS2022 Community**（必须有 `cl.exe`）
  - 验证：`where cl`
- 建议安装：`ninja`（PyTorch 扩展会用它加速编译）

> 说明：如果你只“使用别人编译好的 wheel”，可以不装这些。但 LGM 的 `diff-gaussian-rasterization` 在 Windows 上通常需要本地编译。

### Python/环境管理
- 建议用 **conda**（Miniforge/Miniconda/新版本 Anaconda 均可）。
- 我们这次遇到过：**老 conda 4.5.x** 解析不了新元数据（报 `Malformed version string '~'`），请确保 conda 版本足够新。

---

## 1. 进入目录

本文默认你在：
- `E:\ruanchaung\RealityLink\models\lgm\LGM-main`

命令行切目录：

### CMD / Developer Command Prompt
```bat
cd /d E:\ruanchaung\RealityLink\models\lgm\LGM-main
```

### PowerShell
```powershell
cd E:\ruanchaung\RealityLink\models\lgm\LGM-main
```

---

## 2. 创建 conda 环境（不落 C 盘的做法）

我们这次用的是“路径环境”（prefix env），直接建在项目目录下：

```bat
conda create -y -p .conda\lgm python=3.10
conda activate .conda\lgm
```

验证：
```bat
python --version
python -c "import sys; print(sys.executable)"
```

---

## 3. 安装 PyTorch（固定到 torch 2.1.0 + CUDA 11.8）

严格按 LGM 官方 `readme.md` 推荐组合：

```bat
python -m pip install --index-url https://download.pytorch.org/whl/cu118 torch==2.1.0 torchvision==0.16.0 torchaudio==2.1.0
```

验证 CUDA：
```bat
python -c "import torch; print(torch.__version__, torch.version.cuda, torch.cuda.is_available()); print(torch.cuda.get_device_name(0) if torch.cuda.is_available() else 'cpu')"
```

---

## 4. 固定 NumPy 版本（避免 torch 2.1 与 NumPy 2.x ABI 问题）

我们这次踩到过：NumPy 2.x 会导致 torch ABI 不兼容/各种奇怪行为。建议固定：

```bat
python -m pip install --no-cache-dir "numpy==1.26.4"
```

验证：
```bat
python -c "import numpy as np; import torch; print('numpy', np.__version__, 'torch', torch.__version__)"
```

---

## 5. 安装 xformers（避免“把环境带偏”）

我们这次踩坑：直接 `pip install -U xformers` 可能会 **把 torch 升级到 2.4.0**，导致与 `torchvision==0.16.0` 冲突。

正确做法：
1) 先确保 torch/torchvision/torchaudio 是上面固定版本。
2) 安装与 torch 2.1 兼容的 xformers，并加 `--no-deps` 防止它改 torch。

```bat
python -m pip install --index-url https://download.pytorch.org/whl/cu118 --no-deps xformers==0.0.23.post1
```

验证：
```bat
python -c "import torch, torchvision, xformers; print('torch', torch.__version__, 'tv', torchvision.__version__, 'xformers', xformers.__version__)"
```

> 备注：`infer.py -h` 里出现 `xFormers is available` 是正常、且代表安装成功。

---

## 6. 安装 LGM 其他 Python 依赖（并修复版本兼容问题）

仓库自带依赖文件：
- `requirements.txt`

建议先装：
```bat
python -m pip install -r requirements.txt
```

### 6.1 我们这次实际遇到的几个“必修补丁”

#### A) transformers 与 torch 2.1 的兼容
我们遇到过错误：
- `AttributeError: module 'torch.utils._pytree' has no attribute 'register_pytree_node'`

原因：`transformers` 太新，要求更高版本 torch。

解决（降级到与 torch 2.1 兼容的一组）：
```bat
python -m pip uninstall -y transformers tokenizers
python -m pip install --no-cache-dir transformers==4.36.2 tokenizers==0.15.2
```

#### B) diffusers 与 torch 2.1 的兼容
我们遇到过错误：
- `AttributeError: module 'torch' has no attribute 'xpu'`

原因：`diffusers` 太新。

解决（降级）：
```bat
python -m pip uninstall -y diffusers
python -m pip install --no-cache-dir diffusers==0.26.3
```

#### C) diffusers 老版本与 huggingface_hub 的兼容
我们遇到过错误：
- `ImportError: cannot import name 'cached_download' from 'huggingface_hub'`

原因：`huggingface_hub` 太新，移除了旧接口。

解决（降级 hub + 同步 accelerate）：
```bat
python -m pip install --no-cache-dir huggingface_hub==0.20.3
python -m pip uninstall -y accelerate
python -m pip install --no-cache-dir accelerate==0.27.2
```

#### D) rembg 依赖 onnxruntime
我们遇到过错误：
- `ModuleNotFoundError: No module named 'onnxruntime'`

解决（建议 GPU 版）：
```bat
python -m pip install --no-cache-dir onnxruntime-gpu==1.17.1
```

#### E) 推理时缺 roma
我们遇到过错误：
- `ModuleNotFoundError: No module named 'roma'`

解决：
```bat
python -m pip install roma
```

#### F) GUI 缺 dearpygui
我们遇到过错误：
- `ModuleNotFoundError: No module named 'dearpygui'`

解决：
```bat
python -m pip install dearpygui
```

### 6.2 一键自检（强烈建议）

每次装完一波依赖后做：
```bat
python -m pip check
```

---

## 7. 编译并安装 diff-gaussian-rasterization（关键 CUDA 扩展）

LGM 的高斯渲染依赖：`diff_gaussian_rasterization`。

### 7.1 源码准备
官方建议：
- `git clone --recursive https://github.com/ashawkey/diff-gaussian-rasterization`

但我们这次 GitHub 网络不稳定，所以用 zip 下载。

**最常见坑：缺 `glm/glm.hpp`**
我们遇到错误：
- `fatal error C1083: 无法打开包括文件: “glm/glm.hpp”`

原因：zip 没带子模块/third_party。

解决：确保这个文件存在：
- `diff-gaussian-rasterization-main\third_party\glm\glm\glm.hpp`

做法：
- 下载 https://github.com/g-truc/glm 的 zip
- 把解压后的 `glm` 文件夹拷到 `diff-gaussian-rasterization-main\third_party\glm\glm`

验证：
```bat
dir diff-gaussian-rasterization-main\third_party\glm\glm\glm.hpp
```

### 7.2 Windows 编译安装命令（避免 build isolation）
我们这次踩坑：PEP517 build isolation 会导致构建环境里找不到 torch。

因此用：
```bat
python -m pip install -v --no-build-isolation .\diff-gaussian-rasterization-main
```

验证 import：
```bat
python -c "import diff_gaussian_rasterization as d; print('ok', d)"
```

---

## 8. 下载 LGM 权重（必须）

LGM 权重来自 HF：`ashawkey/LGM`。

示例（下载 fp16_fixrot，约 792MB）：

```bat
mkdir pretrained
powershell -NoProfile -Command "Invoke-WebRequest -Uri https://huggingface.co/ashawkey/LGM/resolve/main/model_fp16_fixrot.safetensors -OutFile pretrained\model_fp16_fixrot.safetensors"
```

验证完整性（对比 Content-Length）：
```bat
powershell -NoProfile -Command "$u='https://huggingface.co/ashawkey/LGM/resolve/main/model_fp16_fixrot.safetensors'; (Invoke-WebRequest -UseBasicParsing -Method Head $u).Headers.'Content-Length'"

dir pretrained\model_fp16_fixrot.safetensors
```

---

## 9. 运行推理（生成 ply + mp4）

### 9.1 官方测试集
```bat
python infer.py big --resume pretrained\model_fp16_fixrot.safetensors --workspace workspace_test --test_path data_test
```

成功后你会在 `workspace_test` 看到：
- `*.ply`
- `*.mp4`

### 9.2 用你自己的图片
```bat
python infer.py big --resume pretrained\model_fp16_fixrot.safetensors --workspace workspace_my --test_path E:\path\to\your.png
```
或文件夹：
```bat
python infer.py big --resume pretrained\model_fp16_fixrot.safetensors --workspace workspace_my --test_path E:\path\to\images\
```

---

## 10. 查看结果

### 10.1 直接看视频
```bat
explorer workspace_test
```
双击 `*.mp4`。

### 10.2 看 PLY（LGM 自带 GUI）
```bat
python gui.py big --output_size 800 --test_path workspace_test\catstatue_rgba.ply
```

#### 如果遇到 OMP 报错：libiomp5md.dll already initialized
我们遇到过：
- `OMP: Error #15: Initializing libiomp5md.dll, but found libiomp5md.dll already initialized.`

解决（仅对当前终端生效）：
```bat
set KMP_DUPLICATE_LIB_OK=TRUE
python gui.py big --output_size 800 --test_path workspace_test\catstatue_rgba.ply
```

---

## 11. Hugging Face 下载相关问题（网络/缓存）

### 11.1 代理导致 ProxyError / WinError 10054
我们遇到过：
- `Cannot connect to proxy` / `ConnectionResetError(10054)`

检查代理环境变量：
```bat
set | findstr /I proxy
```

如代理配置是坏的，可临时清空后再运行：
```bat
set HTTP_PROXY=
set HTTPS_PROXY=
set http_proxy=
set https_proxy=
set ALL_PROXY=
set all_proxy=
```

### 11.2 HuggingFace 缓存文件损坏（Consistency check failed）
我们遇到过：
- `Consistency check failed: file should be of size ... but has size ... (model.safetensors)`

解决：删除对应 repo 的缓存目录，让它重新下载：
```bat
rmdir /s /q "%USERPROFILE%\.cache\huggingface\hub\models--ashawkey--imagedream-ipmv-diffusers"
```

然后用 python 强制重下（并发降到 1，降低中途断开概率）：
```bat
python -c "from huggingface_hub import snapshot_download; snapshot_download('ashawkey/imagedream-ipmv-diffusers', force_download=True, resume_download=False, max_workers=1); print('download ok')"
```

---

## 12. 可选项

### 12.1 triton
运行时提示：
- `A matching Triton is not available ... No module named 'triton'`

这是性能优化提示，**不影响推理跑通**。Windows 上 triton 经常不好装，建议先忽略。

### 12.2 mesh 转换（convert.py）
`readme.md` 建议安装 `nvdiffrast` 用于 mesh extraction：
```bash
pip install git+https://github.com/NVlabs/nvdiffrast
```
Windows 上可能安装困难；如果你只需要 `ply/mp4`，可以先不做 mesh。

---

## 13. 最小可复现命令（跑通版）

> 当你环境已经安装完成后，日常只需要这几条。

```bat
cd /d E:\ruanchaung\RealityLink\models\lgm\LGM-main
conda activate .conda\lgm

python infer.py big --resume pretrained\model_fp16_fixrot.safetensors --workspace workspace_test --test_path data_test
explorer workspace_test
```

---

## 版本快照（我们最终跑通的一套）

- torch: `2.1.0+cu118`
- torchvision: `0.16.0+cu118`
- torchaudio: `2.1.0+cu118`
- xformers: `0.0.23.post1+cu118`
- numpy: `1.26.4`
- transformers: `4.36.2`
- tokenizers: `0.15.2`
- diffusers: `0.26.3`
- huggingface_hub: `0.20.3`
- accelerate: `0.27.2`
- onnxruntime-gpu: `1.17.1`
- diff_gaussian_rasterization: `0.0.0`（本地编译安装）

> 备注：GUI 需要 `dearpygui`；推理过程还会用到 `roma / einops / Pillow` 等。

---

## RealityLink Server 串联（Zero123++ → LGM 外部多视角输入）

本仓库的 `server` 端已经支持把 Zero123++ 生成的多视角图 **直接喂给 LGM**（而不是让 `infer.py` 内部再生成 4 视角）。

实现方式：
- 新增脚本：`infer_from_views.py`
  - 输入：一个包含多视角图片（png/jpg/jpeg）的目录
  - 默认：取 `0,1,2,3` 四张视角图作为 LGM 输入（因为 LGM 默认 `num_input_views=4`）
- server 会把 Zero123++ 输出保存到：`models/outputs/<task_id>/multiview/`
- 然后子进程调用 `infer_from_views.py`，生成：`models/outputs/<task_id>/<task_id>.ply`

环境建议：
- 为避免 server 环境的 torch/diffusers 与 LGM 环境冲突，推荐在 server 配置里指定 LGM 专用解释器（或用环境变量注入）：
  - `LGM_PYTHON=E:\ruanchaung\RealityLink\models\lgm\LGM-main\.conda\lgm\python.exe`

如果你希望用不同的 4 张视角（例如从 6 张里挑 front/back/left/right），后续可以把 server 侧传入的 `view_indices` 改成你想要的组合。
