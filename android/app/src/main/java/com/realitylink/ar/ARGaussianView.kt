package com.realitylink.ar

import android.content.Context
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import com.google.ar.core.*
import com.google.ar.core.exceptions.*
import com.realitylink.ar.rendering.BackgroundRenderer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.EnumSet
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * AR View - 3D Gaussian Splatting渲染视图
 *
 * 技术栈:
 * - ARCore: 环境感知、SLAM、光照估计
 * - 3DGS.cpp (Vulkan): 高斯溅射渲染
 * - Depth Anything V2: 深度估计/遮挡处理
 */
class ARGaussianView(context: Context) : GLSurfaceView(context) {

    private var session: Session? = null
    private val renderer = ARGaussianRenderer()

    // Native pointer to 3DGS renderer
    private var nativeRendererPtr: Long = 0
    private var nativeAvailable: Boolean = false
    
    // 追踪状态监听器
    private var trackingStateListener: ((String) -> Unit)? = null

    init {
        // 配置 OpenGL ES 上下文 - 高画质设置（参考ARCore官方示例）
        setEGLContextClientVersion(2)
        preserveEGLContextOnPause = true
        
        // 设置高质量的 EGL 配置：RGBA8888 + 16位深度缓冲 + 无模板缓冲
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        
        // 相机背景直接绘制在当前 GL Surface 上，保持 opaque 更稳定，避免真机出现黑底/空白预览。
        holder.setFormat(android.graphics.PixelFormat.OPAQUE)
        keepScreenOn = true
        
        // 传递Context给渲染器
        renderer.setContext(context)
        
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        
        android.util.Log.d("ARGaussianView", "✅ OpenGL配置: ES 2.0 + RGBA8888 + 16位深度缓冲（高画质模式）")
    }
    
    /**
     * 设置追踪状态监听器
     */
    fun setTrackingStateListener(listener: (String) -> Unit) {
        trackingStateListener = listener
        renderer.trackingStateListener = listener
    }

    /**
     * 初始化ARCore Session
     */
    fun setupARSession(context: Context) {
        session?.let { existingSession ->
            renderer.session = existingSession
            return
        }

        try {
            android.util.Log.d("ARGaussianView", "开始初始化 ARCore Session")
            val sess = Session(context)
            session = sess
            
            // 配置相机 - 选择接近屏幕比例的适中分辨率（避免过度裁剪）
            // 获取所有可用配置
            val allConfigs = sess.getSupportedCameraConfigs()
            android.util.Log.d("ARGaussianView", "📋 所有可用配置数量: ${allConfigs.size}")
            
            // 打印所有配置供调试
            allConfigs.forEachIndexed { index, config ->
                val size = config.imageSize
                val fps = config.fpsRange
                val aspectRatio = size.width.toFloat() / size.height.toFloat()
                android.util.Log.d("ARGaussianView", "[$index] ${size.width}x${size.height} @ ${fps.lower}-${fps.upper}fps (${size.width * size.height / 1000000.0f}MP, 比例:${"%.2f".format(aspectRatio)})")
            }
            
            // 选择策略：优先选择接近16:9或4:3比例，且分辨率适中的配置（避免过高分辨率被裁剪）
            val targetAspectRatio = 16.0f / 9.0f // 或 4.0f / 3.0f
            val bestConfig = allConfigs.minByOrNull { config ->
                val size = config.imageSize
                val aspectRatio = size.width.toFloat() / size.height.toFloat()
                val aspectDiff = kotlin.math.abs(aspectRatio - targetAspectRatio)
                
                // 评分：比例差异 + 分辨率惩罚（太高的分辨率会被裁剪）
                val pixels = size.width * size.height
                val resolutionPenalty = if (pixels > 1920 * 1080) {
                    (pixels - 1920 * 1080) / 1000000.0f * 0.5f // 超过1080p惩罚
                } else {
                    0.0f
                }
                
                aspectDiff + resolutionPenalty
            }
            
            if (bestConfig != null) {
                sess.cameraConfig = bestConfig
                val size = bestConfig.imageSize
                val fps = bestConfig.fpsRange
                val aspectRatio = size.width.toFloat() / size.height.toFloat()
                android.util.Log.w("ARGaussianView", "========================================")
                android.util.Log.w("ARGaussianView", "✅ 已选择最佳配置（接近原生相机视野）")
                android.util.Log.w("ARGaussianView", "✅ 已选择最佳配置（接近原生相机视野）")
                android.util.Log.w("ARGaussianView", "📐 分辨率: ${size.width}x${size.height} (比例: ${"%.2f".format(aspectRatio)})")
                android.util.Log.w("ARGaussianView", "🎞️ 帧率: ${fps.lower}-${fps.upper}fps")
                android.util.Log.w("ARGaussianView", "📊 总像素: ${size.width * size.height / 1000000.0f}MP")
                android.util.Log.w("ARGaussianView", "💡 提示: 16:9比例可减少画面裁剪，更接近原生相机")
                android.util.Log.w("ARGaussianView", "========================================")
            } else {
                android.util.Log.e("ARGaussianView", "❌ 未找到任何相机配置！")
            }
            
            // 配置 ARCore 功能
            val config = Config(sess).apply {
                // 启用深度API
                depthMode = Config.DepthMode.AUTOMATIC
                // 启用光照估计
                lightEstimationMode = Config.LightEstimationMode.ENVIRONMENTAL_HDR
                // 启用平面检测
                planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                // 启用 Instant Placement
                instantPlacementMode = Config.InstantPlacementMode.LOCAL_Y_UP
                // 启用自动对焦
                focusMode = Config.FocusMode.AUTO
            }
            sess.configure(config)
            
            renderer.session = sess
            android.util.Log.i("ARGaussianView", "ARCore Session 初始化成功")
        } catch (e: Exception) {
            android.util.Log.e("ARGaussianView", "ARCore Session 初始化失败", e)
            e.printStackTrace()
            throw e  // 重新抛出异常，让 Activity 能捕获
        }
    }

    fun hasSession(): Boolean = session != null

    /** Resume ARCore tracking (call alongside GLSurfaceView.onResume()). */
    fun resumeAR() {
        try {
            android.util.Log.d("ARGaussianView", "恢复 ARCore tracking")
            session?.resume()
            android.util.Log.i("ARGaussianView", "ARCore tracking 已恢复")
        } catch (e: Exception) {
            android.util.Log.e("ARGaussianView", "恢复 ARCore tracking 失败", e)
            e.printStackTrace()
        }
    }

    /** Pause ARCore tracking (call alongside GLSurfaceView.onPause()). */
    fun pauseAR() {
        try {
            android.util.Log.d("ARGaussianView", "暂停 ARCore tracking")
            session?.pause()
        } catch (e: Exception) {
            android.util.Log.e("ARGaussianView", "暂停 ARCore tracking 失败", e)
            e.printStackTrace()
        }
    }

    /**
     * 加载3DGS模型
     *
     * @param plyPath PLY文件路径
     */
    fun loadGaussianModel(plyPath: String) {
        // Prefer native if available
        if (nativeAvailable) {
            nativeRendererPtr = nativeLoadGaussianModel(plyPath)
            renderer.setNativeRenderer(nativeRendererPtr)
        } else {
            // Fallback to simple renderer for testing
            android.util.Log.i("ARGaussianView", "Native renderer unavailable, using SimplePlyRenderer for test.")
            renderer.loadSimpleModel(plyPath, renderer.targetMaxDimensionMeters)
        }
    }

    fun setExpectedPhysicalSizeCm(widthCm: Float?, heightCm: Float?, depthCm: Float?) {
        val values = listOfNotNull(widthCm, heightCm, depthCm).filter { it > 0f }
        val maxDimCm = values.maxOrNull() ?: return
        renderer.targetMaxDimensionMeters = (maxDimCm / 100f).coerceIn(0.05f, 3.0f)
        android.util.Log.i(
            "ARGaussianView",
            "Using expected physical size for AR scaling: w=$widthCm cm, h=$heightCm cm, d=$depthCm cm, max=${renderer.targetMaxDimensionMeters}m",
        )
    }

    /**
     * 设置模型位置 (在AR空间中)
     */
    fun setModelPose(pose: Pose) {
        renderer.modelPose = pose
    }

    /**
     * 更新环境光照参数
     * 用于3DGS重光照
     */
    fun updateLightEstimate(lightEstimate: LightEstimate) {
        // 获取球谐系数
        val sphericalHarmonics = lightEstimate.environmentalHdrAmbientSphericalHarmonics
        nativeUpdateLighting(nativeRendererPtr, sphericalHarmonics)
    }

    /**
     * 处理触摸事件 - 缩放和放置模型
     */
    private var lastSpacing = 0f
    
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // 单指点击 - 放置模型
                renderer.queueTap(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // 双指开始 - 记录初始距离
                if (event.pointerCount == 2) {
                    lastSpacing = getSpacing(event)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                // 双指移动 - 缩放功能已移除（Google官方渲染器不支持动态缩放）
                // 如需缩放，请使用ARCore的相机配置来选择不同分辨率
                if (event.pointerCount == 2) {
                    val currentSpacing = getSpacing(event)
                    if (lastSpacing > 0) {
                        // 缩放手势检测保留，但不执行操作
                        android.util.Log.d("ARGaussianView", "检测到缩放手势（官方渲染器不支持运行时缩放）")
                    }
                    lastSpacing = currentSpacing
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                lastSpacing = 0f
                return true
            }
        }
        return super.onTouchEvent(event)
    }
    
    private fun getSpacing(event: MotionEvent): Float {
        val x = event.getX(0) - event.getX(1)
        val y = event.getY(0) - event.getY(1)
        return kotlin.math.sqrt(x * x + y * y)
    }

    /**
     * 释放资源
     */
    fun release() {
        renderer.releaseAnchors()
        session?.close()
        session = null
        if (nativeRendererPtr != 0L) {
            nativeReleaseRenderer(nativeRendererPtr)
            nativeRendererPtr = 0
        }
    }

    // ==================== Native Methods ====================

    /**
     * 加载3DGS模型 (Native)
     */
    private external fun nativeLoadGaussianModel(plyPath: String): Long

    /**
     * 更新光照参数 (Native)
     */
    private external fun nativeUpdateLighting(rendererPtr: Long, sphericalHarmonics: FloatArray)

    /**
     * 渲染一帧 (Native)
     */
    private external fun nativeRenderFrame(
        rendererPtr: Long,
        viewMatrix: FloatArray,
        projectionMatrix: FloatArray,
        modelMatrix: FloatArray
    )

    /**
     * 设置深度纹理用于遮挡 (Native)
     */
    private external fun nativeSetDepthTexture(rendererPtr: Long, depthData: FloatArray, width: Int, height: Int)

    /**
     * 释放渲染器 (Native)
     */
    private external fun nativeReleaseRenderer(rendererPtr: Long)

    companion object {
        init {
            // Loading native library may fail during early development; keep AR camera usable.
            try {
                System.loadLibrary("realitylink_native")
            } catch (_: UnsatisfiedLinkError) {
                // ignore
            }
        }
    }
}

/**
 * AR Gaussian Renderer
 * GLSurfaceView.Renderer实现
 */
class ARGaussianRenderer : GLSurfaceView.Renderer {

    var session: Session? = null
    var modelPose: Pose? = null
    private var nativeRendererPtr: Long = 0
    private var context: Context? = null
    
    // 追踪状态监听器
    var trackingStateListener: ((String) -> Unit)? = null
    private var lastTrackingState: TrackingState? = null

    private val viewMatrix = FloatArray(16)
    private val projectionMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)

    private val queuedTap = AtomicReference<TapEvent?>(null)
    private val arConfigured = AtomicBoolean(false)
    private var anchor: Anchor? = null
    private var backgroundInitialized = false
    var targetMaxDimensionMeters: Float? = null
    
    // 使用 Google 官方优化的 BackgroundRenderer
    internal val backgroundRenderer = BackgroundRenderer()

    // Simple renderer for testing
    private val simplePlyRenderer = com.realitylink.ar.rendering.SimplePlyRenderer()
    private var pendingSimpleModelPath: String? = null
    private var pendingSimpleModelTargetMeters: Float? = null
    private var simpleRendererInitialized = false
    
    /**
     * 设置Context（用于初始化渲染器）
     */
    fun setContext(ctx: Context) {
        context = ctx
    }

    fun loadSimpleModel(path: String, targetMaxDimensionMeters: Float? = null) {
        pendingSimpleModelPath = path
        pendingSimpleModelTargetMeters = targetMaxDimensionMeters
    }
    
    private data class TapEvent(val x: Float, val y: Float)

    fun setNativeRenderer(ptr: Long) {
        nativeRendererPtr = ptr
    }

    fun queueTap(x: Float, y: Float) {
        queuedTap.set(TapEvent(x, y))
    }

    fun releaseAnchors() {
        anchor?.detach()
        anchor = null
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        android.util.Log.d("ARGaussianRenderer", "onSurfaceCreated - 初始化 OpenGL")
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        
        // 启用抗锯齿和深度测试以提升画质
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        
        try {
            if (context != null && !backgroundInitialized) {
                backgroundRenderer.createOnGlThread(context!!)
                backgroundInitialized = true
                android.util.Log.i("ARGaussianRenderer", "✅ Google官方BackgroundRenderer初始化成功（高性能、高画质）")
            } else if (context == null) {
                android.util.Log.w("ARGaussianRenderer", "⚠️ Context为空，无法初始化BackgroundRenderer")
            }
        } catch (e: Exception) {
            android.util.Log.e("ARGaussianRenderer", "❌ 背景渲染器初始化失败", e)
        }
        arConfigured.set(false)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        android.util.Log.d("ARGaussianRenderer", "onSurfaceChanged - 分辨率: ${width}x${height}")
        GLES20.glViewport(0, 0, width, height)
        
        // 设置显示几何并记录相机分辨率
        session?.let { sess ->
            sess.setDisplayGeometry(0, width, height)
            sess.cameraConfig?.let { config ->
                val camSize = config.imageSize
                android.util.Log.i("ARGaussianRenderer", "相机分辨率: ${camSize.width}x${camSize.height}")
            }
        }
    }

    override fun onDrawFrame(gl: GL10?) {
        val sess = session
        if (sess == null) {
            android.util.Log.w("ARGaussianRenderer", "Session 为空，跳过渲染")
            return
        }

        if (!arConfigured.get()) {
            try {
                sess.setCameraTextureName(backgroundRenderer.getTextureId())
                arConfigured.set(true)
                android.util.Log.i("ARGaussianRenderer", "✅ ARCore相机纹理配置成功 (texture ID: ${backgroundRenderer.getTextureId()})")
            } catch (e: Exception) {
                android.util.Log.e("ARGaussianRenderer", "配置相机纹理失败", e)
                return
            }
        }

        // 启用深度测试和更好的混合模式（提升渲染质量）
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glDepthMask(true)
        
        // 清除缓冲区（深度缓冲提升 3D 渲染质量）
        GLES20.glClearColor(0.0f, 0.0f, 0.0f, 1.0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        
        val frame = try {
            sess.update()
        } catch (e: com.google.ar.core.exceptions.SessionPausedException) {
            // Session 暂停，这是正常的（用户退出或初始化中）
            android.util.Log.d("ARGaussianRenderer", "Session 已暂停，等待恢复")
            return
        } catch (e: Exception) {
            android.util.Log.e("ARGaussianRenderer", "更新 ARCore frame 失败", e)
            return
        }
        
        val camera = frame.camera

        if (camera.trackingState != lastTrackingState) {
            lastTrackingState = camera.trackingState
            trackingStateListener?.invoke(camera.trackingState.name)
        }

        if (camera.trackingState != TrackingState.TRACKING) {
            android.util.Log.d("ARGaussianRenderer", "相机追踪状态: ${camera.trackingState}")
            // 仍然绘制背景，避免黑屏
            try {
                backgroundRenderer.draw(frame)
            } catch (e: Exception) {
                android.util.Log.e("ARGaussianRenderer", "绘制背景失败", e)
            }
            return
        }

        // Draw camera background first
        try {
            backgroundRenderer.draw(frame)
        } catch (e: Exception) {
            android.util.Log.e("ARGaussianRenderer", "绘制相机背景失败", e)
        }

        // Get camera matrices
        camera.getViewMatrix(viewMatrix, 0)
        camera.getProjectionMatrix(projectionMatrix, 0, 0.1f, 100f)

        // Handle tap -> create/replace Anchor
        queuedTap.getAndSet(null)?.let { tap ->
            try {
                // 使用 ARCore 的 hitTest (支持 Instant Placement)
                val hitResults = frame.hitTest(tap.x, tap.y)
                var handled = false
                
                for (hit in hitResults) {
                    val trackable = hit.trackable
                    // 检查是否击中了平面
                    val isPlane = (trackable is Plane && trackable.isPoseInPolygon(hit.hitPose))
                    // 检查是否是 Instant Placement 点
                    val isInstantPlacement = (trackable is InstantPlacementPoint)

                    if (isPlane || isInstantPlacement) {
                        anchor?.detach()
                        anchor = hit.createAnchor()
                        modelPose = hit.hitPose
                        android.util.Log.i("ARGaussianRenderer", "✅ HIT Success: ${if(isPlane) "Plane" else "InstantPlacement"}")
                        handled = true
                        break
                    }
                }
                
                if (!handled) {
                    android.util.Log.w("ARGaussianRenderer", "⚠️ 点击未命中任何平面或特征点。请多移动设备。")
                }
                Unit // 显式返回 Unit，避免 if 被视为表达式且缺省 else 分支的编译错误
            } catch (e: Exception) {
                // 捕获 hitTest 可能抛出的 FatalException (如 depth不可用)
                android.util.Log.e("ARGaussianRenderer", "❌ hitTest 异常: ${e.message}")
            }
        }

        // Get model pose matrix (prefer Anchor pose if available)
        if (anchor == null && modelPose == null && camera.trackingState == TrackingState.TRACKING) {
            modelPose = camera.displayOrientedPose.compose(Pose.makeTranslation(0f, -0.05f, -0.8f))
            android.util.Log.i("ARGaussianRenderer", "Auto-placed model 0.8m ahead as fallback")
        }

        val pose = anchor?.pose ?: modelPose
        pose?.toMatrix(modelMatrix, 0)

        // Init simple renderer if pending
        if (pendingSimpleModelPath != null && !simpleRendererInitialized && context != null) {
            try {
                simplePlyRenderer.createOnGlThread(
                    context!!,
                    pendingSimpleModelPath!!,
                    pendingSimpleModelTargetMeters,
                )
                simpleRendererInitialized = true
                android.util.Log.i("ARGaussianRenderer", "Initialized SimplePlyRenderer with ${pendingSimpleModelPath}")
            } catch (e: Exception) {
                android.util.Log.e("ARGaussianRenderer", "Failed to init SimplePlyRenderer", e)
            }
        }

        // Render 3DGS model
        if (nativeRendererPtr != 0L && pose != null) {
            nativeRenderFrame(nativeRendererPtr, viewMatrix, projectionMatrix, modelMatrix)
        } else if (simpleRendererInitialized && pose != null) {
            simplePlyRenderer.draw(viewMatrix, projectionMatrix, modelMatrix)
        }

        // Update light estimation
        frame.lightEstimate?.let { lightEstimate ->
            // Update 3DGS lighting
        }
    }
    private external fun nativeRenderFrame(
        rendererPtr: Long,
        viewMatrix: FloatArray,
        projectionMatrix: FloatArray,
        modelMatrix: FloatArray,
    )
}

// 使用外部的Google官方优化BackgroundRenderer (com.realitylink.ar.rendering包)
