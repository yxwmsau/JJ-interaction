/**
 * Depth Processor Header
 *
 * 深度估计与遮挡处理
 * 基于Depth Anything V2 (Small)
 */

#ifndef DEPTH_PROCESSOR_H
#define DEPTH_PROCESSOR_H

#include <vector>
#include <string>

/**
 * Depth Processor
 *
 * 使用ONNX Runtime运行Depth Anything V2模型
 * 进行实时深度估计
 */
class DepthProcessor {
public:
    DepthProcessor();
    ~DepthProcessor();

    /**
     * 加载ONNX模型
     *
     * @param modelPath Depth Anything V2 ONNX模型路径
     */
    bool loadModel(const std::string& modelPath);

    /**
     * 估计深度
     *
     * @param imageData RGB图像数据 (HWC格式)
     * @param width 图像宽度
     * @param height 图像高度
     * @param outputDepth 输出深度图
     */
    bool estimateDepth(const uint8_t* imageData,
                       int width, int height,
                       std::vector<float>& outputDepth);

    /**
     * 检查环境深度与虚拟物体的遮挡关系
     *
     * @param envDepth 环境深度值 (0-1归一化)
     * @param virtualDepth 虚拟物体深度值
     * @return true 如果虚拟物体被遮挡
     */
    static bool isOccluded(float envDepth, float virtualDepth);

private:
    // ONNX Runtime session
    // Ort::Session* m_session;
    // Ort::Env m_env;

    int m_inputWidth = 518;   // Depth Anything V2 Small input size
    int m_inputHeight = 518;
    bool m_loaded = false;
};

#endif // DEPTH_PROCESSOR_H
