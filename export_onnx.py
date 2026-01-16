import os
import torch
from transformers import AutoModelForDepthEstimation

# 1. 设置路径
model_dir = "models/depth-anything-v2-small"
onnx_path = os.path.join(model_dir, "depth_anything_v2_small.onnx")

# 2. 检查模型是否存在
if not os.path.exists(model_dir):
    print(f"❌ 错误：找不到模型文件夹: {model_dir}")
    print("请检查前面的下载步骤是否完成，或者路径是否正确。")
    exit()

print(f"正在加载模型: {model_dir} ...")

try:
    # 3. 加载 PyTorch 模型
    model = AutoModelForDepthEstimation.from_pretrained(model_dir)
    model.eval()

    # 4. 创建虚拟输入 (1张图, 3通道, 518x518)
    dummy_input = torch.randn(1, 3, 518, 518)

    # 5. 导出 ONNX
    print("开始导出 ONNX (这可能需要几秒钟)...")
    torch.onnx.export(
        model,
        dummy_input,
        onnx_path,
        input_names=['input'],
        output_names=['output'],
        dynamic_axes={'input': {0: 'batch'}, 'output': {0: 'batch'}},
        opset_version=14
    )
    print(f"\n✅ 大功告成！ONNX 模型已保存到: {onnx_path}")

except Exception as e:
    print(f"\n❌ 导出过程中出错: {e}")
    print("建议尝试更新库: pip install --upgrade transformers torch")