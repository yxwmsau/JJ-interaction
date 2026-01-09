/**
 * RealityLink Native Library
 *
 * 3D Gaussian Splatting渲染引擎的JNI接口
 *
 * 技术栈:
 * - Vulkan Compute: 高性能GPU渲染
 * - 3DGS.cpp: 开源高斯溅射渲染器
 */

#include <jni.h>
#include <android/log.h>
#include <string>
#include <memory>

#include "gaussian_renderer.h"
#include "depth_processor.h"

#define LOG_TAG "RealityLinkNative"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

// Global renderer instance manager
static std::unique_ptr<GaussianRenderer> g_renderer;

extern "C" {

/**
 * Load 3D Gaussian model from PLY file
 *
 * @param env JNI environment
 * @param thiz Java object reference
 * @param plyPath Path to the PLY file
 * @return Native pointer to the renderer
 */
JNIEXPORT jlong JNICALL
Java_com_realitylink_ar_ARGaussianView_nativeLoadGaussianModel(
    JNIEnv *env,
    jobject thiz,
    jstring plyPath
) {
    const char *path = env->GetStringUTFChars(plyPath, nullptr);
    LOGI("Loading Gaussian model from: %s", path);

    try {
        auto renderer = std::make_unique<GaussianRenderer>();
        if (!renderer->loadModel(path)) {
            LOGE("Failed to load model");
            env->ReleaseStringUTFChars(plyPath, path);
            return 0;
        }

        GaussianRenderer* ptr = renderer.release();
        env->ReleaseStringUTFChars(plyPath, path);

        LOGI("Model loaded successfully, renderer ptr: %p", ptr);
        return reinterpret_cast<jlong>(ptr);

    } catch (const std::exception& e) {
        LOGE("Exception loading model: %s", e.what());
        env->ReleaseStringUTFChars(plyPath, path);
        return 0;
    }
}

/**
 * Update lighting parameters for relighting
 *
 * @param env JNI environment
 * @param thiz Java object reference
 * @param rendererPtr Native renderer pointer
 * @param sphericalHarmonics 9 SH coefficients from ARCore
 */
JNIEXPORT void JNICALL
Java_com_realitylink_ar_ARGaussianView_nativeUpdateLighting(
    JNIEnv *env,
    jobject thiz,
    jlong rendererPtr,
    jfloatArray sphericalHarmonics
) {
    if (rendererPtr == 0) return;

    auto* renderer = reinterpret_cast<GaussianRenderer*>(rendererPtr);

    jfloat* shCoeffs = env->GetFloatArrayElements(sphericalHarmonics, nullptr);
    jsize length = env->GetArrayLength(sphericalHarmonics);

    std::vector<float> coeffs(shCoeffs, shCoeffs + length);
    renderer->updateLighting(coeffs);

    env->ReleaseFloatArrayElements(sphericalHarmonics, shCoeffs, 0);
}

/**
 * Render a frame
 *
 * @param env JNI environment
 * @param thiz Java object reference
 * @param rendererPtr Native renderer pointer
 * @param viewMatrix 4x4 view matrix
 * @param projectionMatrix 4x4 projection matrix
 * @param modelMatrix 4x4 model matrix
 */
JNIEXPORT void JNICALL
Java_com_realitylink_ar_ARGaussianView_nativeRenderFrame(
    JNIEnv *env,
    jobject thiz,
    jlong rendererPtr,
    jfloatArray viewMatrix,
    jfloatArray projectionMatrix,
    jfloatArray modelMatrix
) {
    if (rendererPtr == 0) return;

    auto* renderer = reinterpret_cast<GaussianRenderer*>(rendererPtr);

    jfloat* view = env->GetFloatArrayElements(viewMatrix, nullptr);
    jfloat* proj = env->GetFloatArrayElements(projectionMatrix, nullptr);
    jfloat* model = env->GetFloatArrayElements(modelMatrix, nullptr);

    renderer->render(view, proj, model);

    env->ReleaseFloatArrayElements(viewMatrix, view, 0);
    env->ReleaseFloatArrayElements(projectionMatrix, proj, 0);
    env->ReleaseFloatArrayElements(modelMatrix, model, 0);
}

/**
 * Set depth texture for occlusion handling
 *
 * @param env JNI environment
 * @param thiz Java object reference
 * @param rendererPtr Native renderer pointer
 * @param depthData Depth values array
 * @param width Depth image width
 * @param height Depth image height
 */
JNIEXPORT void JNICALL
Java_com_realitylink_ar_ARGaussianView_nativeSetDepthTexture(
    JNIEnv *env,
    jobject thiz,
    jlong rendererPtr,
    jfloatArray depthData,
    jint width,
    jint height
) {
    if (rendererPtr == 0) return;

    auto* renderer = reinterpret_cast<GaussianRenderer*>(rendererPtr);

    jfloat* depth = env->GetFloatArrayElements(depthData, nullptr);

    renderer->setDepthTexture(depth, width, height);

    env->ReleaseFloatArrayElements(depthData, depth, 0);
}

/**
 * Release renderer resources
 *
 * @param env JNI environment
 * @param thiz Java object reference
 * @param rendererPtr Native renderer pointer
 */
JNIEXPORT void JNICALL
Java_com_realitylink_ar_ARGaussianView_nativeReleaseRenderer(
    JNIEnv *env,
    jobject thiz,
    jlong rendererPtr
) {
    if (rendererPtr == 0) return;

    auto* renderer = reinterpret_cast<GaussianRenderer*>(rendererPtr);
    delete renderer;

    LOGI("Renderer released");
}

/**
 * JNI OnLoad - Initialize Vulkan
 */
JNIEXPORT jint JNI_OnLoad(JavaVM* vm, void* reserved) {
    LOGI("RealityLink Native library loaded");

    // Initialize Vulkan here if needed
    // VulkanContext::initialize();

    return JNI_VERSION_1_6;
}

} // extern "C"
