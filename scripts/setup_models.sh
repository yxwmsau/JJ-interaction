#!/bin/bash
#
# RealityLink - 模型下载脚本 (2025-2026 最新版本)
# 下载所有需要的AI模型
#

set -e

echo "=========================================="
echo "RealityLink - AI模型下载脚本"
echo "技术栈版本: 2025-2026"
echo "=========================================="

# 模型存储目录
MODEL_DIR="${MODEL_DIR:-./models}"
mkdir -p $MODEL_DIR

# 检查huggingface-cli
if ! command -v huggingface-cli &> /dev/null; then
    echo "安装 huggingface_hub..."
    pip install huggingface_hub
fi

# 选择技术栈版本
echo ""
echo "请选择技术栈版本:"
echo "1) 2025最新版 (推荐) - SHARP + FastVLM + DA3"
echo "2) 2024稳定版 - LGM + MiniCPM-V + DA2"
read -p "请输入选项 [1/2]: " STACK_VERSION

if [ "$STACK_VERSION" == "1" ]; then
    USE_NEW_STACK=true
    echo "使用2025最新技术栈"
else
    USE_NEW_STACK=false
    echo "使用2024稳定技术栈"
fi

echo ""
echo "开始下载模型..."
echo ""

# ==================== 1. 背景移除模型 ====================
echo "[1/6] 下载背景移除模型..."

echo "  下载 RMBG-2.0..."
/e/ruanchaung/RealityLink/realitylink/Scripts/hf.exe download briaai/RMBG-2.0 \
    --local-dir $MODEL_DIR/rmbg-2.0 \
    

echo "  下载 BiRefNet (高分辨率备选)..."
/e/ruanchaung/RealityLink/realitylink/Scripts/hf.exe download ZhengPeng7/BiRefNet \
    --local-dir $MODEL_DIR/birefnet \
     || echo "BiRefNet下载失败，跳过"

# ==================== 2. 3D重构模型 ====================
echo "[2/6] 下载3D重构模型..."

if [ "$USE_NEW_STACK" = true ]; then
    echo "  Apple SHARP 需要从官方渠道获取..."
    echo "  请访问: https://machinelearning.apple.com/research"
    mkdir -p $MODEL_DIR/sharp
    echo "placeholder" > $MODEL_DIR/sharp/.placeholder
else
    echo "  下载 Zero123++ v1.2..."
    /e/ruanchaung/RealityLink/realitylink/Scripts/hf.exe download sudo-ai/zero123plus-v1.2 \
        --local-dir $MODEL_DIR/zero123plus-v1.2 \
        

    echo "  下载 LGM..."
    echo "  LGM需要从GitHub release下载:"
    echo "  访问: https://github.com/3DTopia/LGM/releases"
    mkdir -p $MODEL_DIR/lgm
fi

# ==================== 3. VLM模型 ====================
echo "[3/6] 下载VLM模型..."

if [ "$USE_NEW_STACK" = true ]; then
    echo "  下载 FastVLM (Apple CVPR 2025)..."
    # FastVLM可能需要从Apple ML Research获取
    # /e/ruanchaung/RealityLink/realitylink/Scripts/hf.exe download apple/FastVLM-1.5B \
    #     --local-dir $MODEL_DIR/fastvlm-1.5b \
    #     
    echo "  FastVLM GitHub: https://github.com/apple/ml-fastvlm"
    mkdir -p $MODEL_DIR/fastvlm
fi

echo "  下载 MiniCPM-V 2.6 (备选/端侧)..."
/e/ruanchaung/RealityLink/realitylink/Scripts/hf.exe download openbmb/MiniCPM-V-2_6 \
    --local-dir $MODEL_DIR/minicpm-v-2.6 \
    

# ==================== 4. 深度估计模型 ====================
echo "[4/6] 下载深度估计模型..."

if [ "$USE_NEW_STACK" = true ]; then
    echo "  下载 Depth Anything 3..."
    # DA3可能需要从官方渠道获取
    # /e/ruanchaung/RealityLink/realitylink/Scripts/hf.exe download depth-anything/Depth-Anything-V3 \
    #     --local-dir $MODEL_DIR/depth-anything-v3 \
    #     
    echo "  DA3项目: https://depth-anything-3.github.io/"
    mkdir -p $MODEL_DIR/depth-anything-v3
fi

echo "  下载 Depth Anything V2 Small (备选)..."
/e/ruanchaung/RealityLink/realitylink/Scripts/hf.exe download depth-anything/Depth-Anything-V2-Small \
    --local-dir $MODEL_DIR/depth-anything-v2-small \
    

# ==================== 5. GUI Agent模型 ====================
echo "[5/6] 下载GUI Agent模型..."

if [ "$USE_NEW_STACK" = true ]; then
    echo "  下载 GUI-Owl-7B (Mobile-Agent-v3)..."
    # /e/ruanchaung/RealityLink/realitylink/Scripts/hf.exe download X-PLUG/GUI-Owl-7B \
    #     --local-dir $MODEL_DIR/gui-owl-7b \
    #     
    echo "  Mobile-Agent-v3 GitHub: https://github.com/X-PLUG/MobileAgent"
    mkdir -p $MODEL_DIR/gui-owl
fi

echo "  下载 AutoGLM-Phone-9B (备选)..."
/e/ruanchaung/RealityLink/realitylink/Scripts/hf.exe download zai-org/AutoGLM-Phone-9B \
    --local-dir $MODEL_DIR/autoglm-phone-9b \
     || echo "AutoGLM下载失败，跳过"

# ==================== 6. 导出ONNX (Android端) ====================
echo "[6/6] 导出ONNX模型 (Android端)..."

python3 << 'EOF'
import os
import sys

MODEL_DIR = os.environ.get('MODEL_DIR', './models')

try:
    from transformers import AutoModelForDepthEstimation
    import torch

    da2_path = os.path.join(MODEL_DIR, 'depth-anything-v2-small')
    if os.path.exists(da2_path):
        print('导出 Depth Anything V2 ONNX...')
        model = AutoModelForDepthEstimation.from_pretrained(da2_path)
        model.eval()

        dummy_input = torch.randn(1, 3, 518, 518)
        onnx_path = os.path.join(da2_path, 'depth_anything_v2_small.onnx')

        torch.onnx.export(
            model,
            dummy_input,
            onnx_path,
            input_names=['input'],
            output_names=['output'],
            dynamic_axes={'input': {0: 'batch'}, 'output': {0: 'batch'}},
            opset_version=14
        )
        print(f'ONNX模型已保存到: {onnx_path}')
    else:
        print('跳过ONNX导出: DA2模型未下载')

except Exception as e:
    print(f'ONNX导出失败: {e}')
    print('请手动安装: pip install transformers torch onnx')
EOF

echo ""
echo "=========================================="
echo "模型下载完成！"
echo ""
echo "模型目录结构:"
ls -la $MODEL_DIR
echo ""
echo "=========================================="
echo "下一步操作:"
echo ""
echo "1. 启动云端服务:"
echo "   cd server && python -m uvicorn app.main:app --reload"
echo ""
echo "2. 编译Android客户端:"
echo "   cd android && ./gradlew assembleDebug"
echo ""
echo "3. 查看技术栈升级文档:"
echo "   docs/tech_upgrade_2025.md"
echo "=========================================="
