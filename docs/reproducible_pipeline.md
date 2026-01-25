# 云端单环境部署指南：BiRefNet → Zero123++ → LGM（输出 PLY）

假设：你刚在一台新机器上 `git clone` 了本仓库，现在要用 **一个** Python/conda 环境把“去背 → 多视角 → 3DGS(PLY)”跑通。

产物验收标准：
- 能生成 6 张多视角图：`models/outputs/<task_id>/multiview/view_00.png ... view_05.png`
- 能生成真实 PLY：`<out-dir>/test_output_<task_id>.ply`

> 备注
> - Zero123++ 单图多视角本质是“推断补全”。
> - 本仓库提供自检脚本 [scripts/doctor.py](../scripts/doctor.py) 与端到端脚本 [test_pipeline.py](../test_pipeline.py)。

---

## 1. 前置要求

- 推荐：Linux/Windows + NVIDIA GPU（CUDA 可用）
- 允许：CPU 也能跑，但 Zero123++/LGM 会非常慢（不建议云端 CPU）

验证 CUDA（可选）：
- Windows：`nvidia-smi`

---

## 2. 目录约定

仓库根目录称为 `REPO_ROOT`。

模型目录约定：
- 所有模型放在 `REPO_ROOT/models/`
- 运行输出会写入 `REPO_ROOT/models/outputs/<task_id>/...`

---

## 3. 创建单一运行环境

建议 conda + Python 3.10（云端更稳定）。

Windows（PowerShell）：

```powershell
conda create -y -n realitylink-one python=3.10
conda activate realitylink-one
```

Linux（bash）：

```bash
conda create -y -n realitylink-one python=3.10
conda activate realitylink-one
```

## 4. 安装依赖（以 server/requirements.txt 为准）

在 `REPO_ROOT`：

```bash
python -m pip install -U pip
python -m pip install -r server/requirements.txt
```

关键 pin（不要随便改）：
- `diffusers==0.24.0`：Zero123++ 需要
- `huggingface_hub==0.20.3`：避免兼容问题
- `numpy==1.26.4`：避免 numpy2/ABI 问题

## 5. 编译安装 LGM 渲染扩展（必须）

不装这个会导致 LGM 无法产出 PLY（或 import 失败）。

```powershell
# Windows：在 REPO_ROOT 执行
python -m pip install -v --no-build-isolation .\models\lgm\LGM-main\diff-gaussian-rasterization-main
```

```bash
# Linux：在 REPO_ROOT 执行
python -m pip install -v --no-build-isolation ./models/lgm/LGM-main/diff-gaussian-rasterization-main
```

验证扩展能 import：

```bash
python -c "import diff_gaussian_rasterization; print('diff_gaussian_rasterization ok')"
```

---

## 6. 模型下载（必须项）

### 6.1 BiRefNet（去背）

- 放置：`REPO_ROOT/models/birefnet/`
- 来源：HuggingFace `ZhengPeng7/BiRefNet`

### 6.2 Zero123++（多视角，必须用带 inference.py 的 repo）

关键点：本项目需要加载 **包含自定义 pipeline 代码** 的 repo（`inference.py`）。推荐：
- HuggingFace：`sudo-ai/zero123plus-v1.1`

⚠️ 注意：不要把 `ZERO123_MODEL` 配成仓库内的 `models/zero123plus-v1.2/` 目录。
因为该目录只有权重/配置，没有 `inference.py`，会导致加载失败。

若你在国内网络环境，建议设置：
- `HF_ENDPOINT=https://hf-mirror.com`

并建议把 HuggingFace cache 放到非系统盘：
- `HF_HOME=<somewhere>/huggingface`
- `HUGGINGFACE_HUB_CACHE=<somewhere>/huggingface/hub`

### 6.3 LGM（3DGS）

- 放置：`REPO_ROOT/models/lgm/LGM-main/`
- checkpoint：`REPO_ROOT/models/lgm/LGM-main/pretrained/model_fp16_fixrot.safetensors`

### 6.4（推荐）用 HuggingFace 预拉模型（避免首次请求超时）

Zero123++（必须）：会下载到 HF cache，首次运行较慢。

```powershell
python -c "from huggingface_hub import snapshot_download; snapshot_download('sudo-ai/zero123plus-v1.1'); print('zero123 ok')"
```

- BiRefNet（可选）：如果 `REPO_ROOT/models/birefnet/model.safetensors` 不存在再下载

```powershell
python -c "from huggingface_hub import snapshot_download; snapshot_download('ZhengPeng7/BiRefNet', local_dir='models/birefnet', local_dir_use_symlinks=False); print('birefnet ok')"
```

> 说明：可通过 `HF_ENDPOINT/HF_HOME/HUGGINGFACE_HUB_CACHE` 把缓存放到大盘（建议云盘数据盘）。

---

## 7. 配置（只围绕云端单环境）

把 [server/.env.example](../server/.env.example) 复制为 `server/.env`，并至少确认：
- `ZERO123_MODEL=sudo-ai/zero123plus-v1.1`
- （可选）`HF_ENDPOINT=https://hf-mirror.com`
- （可选）把 HF cache 指到大盘

Windows 也可以用脚本一键生成：

```powershell
powershell -ExecutionPolicy Bypass -File scripts\gen_local_env.ps1
```

Linux（bash）也可以用脚本一键生成：

```bash
bash scripts/gen_local_env.sh
```

它会：
- 自动推导 `REPO_ROOT`
- 生成 `server/.env`
- 把 HuggingFace 缓存写到 `REPO_ROOT/.cache/`（避免默认写系统盘）
- 写入 `ZERO123_MODEL=sudo-ai/zero123plus-v1.1`

---

## 8. 启动服务

在 `REPO_ROOT/server` 下启动：

```powershell
python -m uvicorn app.main:app --host 127.0.0.1 --port 8000
```

健康检查：
- `GET http://127.0.0.1:8000/api/v1/health`

---

## 9. 端到端验证（强制做，验收用）

先跑自检（建议）：

```bash
python scripts/doctor.py
```

期望看到：
- `Result` 为 `OK`

如果 `FAIL`，请把整段输出原样贴回（用于定位缺依赖/缺文件/torch 是否 CUDA 版/扩展是否编译成功）。

再跑端到端：

```powershell
# 在 REPO_ROOT 执行
python test_pipeline.py --image path/to/input.jpg --out-dir path/to/outputs --save-rmbg
```

你会得到：
- `<out-dir>/rmbg_<name>.png`
- `<out-dir>/test_output_<task_id>.ply`

服务端会保存 6 视角到：
- `REPO_ROOT/models/outputs/<task_id>/multiview/view_00.png ... view_05.png`


---

## 10. 查看结果

- 多视角：直接打开 `REPO_ROOT/models/outputs/<task_id>/multiview/`
- PLY：用 CloudCompare / MeshLab 打开 `<out-dir>/test_output_<task_id>.ply`


---

## 11. 常见问题（按优先级）

- Zero123++ 报 `Zero123PlusPipeline` 不存在：通常是 `ZERO123_MODEL` 配错（必须是 `sudo-ai/zero123plus-v1.1`）或 HF 下载失败。
- LGM 报 `diff_gaussian_rasterization` import 失败：说明第 5 步没装好（或换了 torch 版本导致 ABI 不匹配）。
- `torch.cuda.is_available() == False`：说明装成 CPU torch 或驱动/环境不匹配。
