package com.realitylink.ar

import android.content.Context
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import com.google.ar.core.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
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

    init {
        // Configure OpenGL ES context
        setEGLContextClientVersion(3)
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    /**
     * 初始化ARCore Session
     */
    fun setupARSession(context: Context) {
        try {
            session = Session(context).apply {
                val config = Config(this).apply {
                    // 启用深度API
                    depthMode = Config.DepthMode.AUTOMATIC
                    // 启用光照估计
                    lightEstimationMode = Config.LightEstimationMode.ENVIRONMENTAL_HDR
                    // 启用平面检测
                    planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                }
                configure(config)
            }
            renderer.session = session
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun hasSession(): Boolean = session != null

    /** Resume ARCore tracking (call alongside GLSurfaceView.onResume()). */
    fun resumeAR() {
        try {
            session?.resume()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /** Pause ARCore tracking (call alongside GLSurfaceView.onPause()). */
    fun pauseAR() {
        try {
            session?.pause()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * 加载3DGS模型
     *
     * @param plyPath PLY文件路径
     */
    fun loadGaussianModel(plyPath: String) {
        if (!nativeAvailable) {
            return
        }
        nativeRendererPtr = nativeLoadGaussianModel(plyPath)
        renderer.setNativeRenderer(nativeRendererPtr)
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
     * 处理触摸事件 - 放置/移动模型
     */
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                // Queue tap; real hitTest must be done with the frame inside onDrawFrame.
                renderer.queueTap(event.x, event.y)
                return true
            }
        }
        return super.onTouchEvent(event)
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

    private val viewMatrix = FloatArray(16)
    private val projectionMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)

    private val queuedTap = AtomicReference<TapEvent?>(null)
    private val arConfigured = AtomicBoolean(false)
    private var anchor: Anchor? = null
    private val backgroundRenderer = BackgroundRenderer()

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
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        backgroundRenderer.createOnGlThread()
        arConfigured.set(false)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        // Best-effort display geometry; if rotation mismatch, ARCore will still track.
        session?.setDisplayGeometry(0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        val sess = session ?: return

        if (!arConfigured.get()) {
            try {
                sess.setCameraTextureName(backgroundRenderer.textureId)
                arConfigured.set(true)
            } catch (_: Exception) {
                return
            }
        }

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val frame = sess.update()
        val camera = frame.camera

        if (camera.trackingState != TrackingState.TRACKING) {
            return
        }

        // Draw camera background first
        backgroundRenderer.draw(frame)

        // Get camera matrices
        camera.getViewMatrix(viewMatrix, 0)
        camera.getProjectionMatrix(projectionMatrix, 0, 0.1f, 100f)

        // Handle tap -> create/replace Anchor
        queuedTap.getAndSet(null)?.let { tap ->
            val hitResults = frame.hitTest(tap.x, tap.y)
            for (hit in hitResults) {
                val trackable = hit.trackable
                if (trackable is Plane && trackable.isPoseInPolygon(hit.hitPose)) {
                    anchor?.detach()
                    anchor = hit.createAnchor()
                    modelPose = hit.hitPose
                    break
                }
            }
        }

        // Get model pose matrix (prefer Anchor pose if available)
        val pose = anchor?.pose ?: modelPose
        pose?.toMatrix(modelMatrix, 0)

        // Render 3DGS model
        if (nativeRendererPtr != 0L && pose != null) {
            nativeRenderFrame(nativeRendererPtr, viewMatrix, projectionMatrix, modelMatrix)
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

/** Minimal ARCore camera background renderer (OpenGL). */
private class BackgroundRenderer {

    var textureId: Int = -1
        private set

    private var program: Int = 0
    private var positionAttrib: Int = -1
    private var texCoordAttrib: Int = -1
    private var textureUniform: Int = -1

    private val quadVertices: FloatBuffer = ByteBuffer
        .allocateDirect(4 * 4 * 2)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            // Fullscreen quad in NDC
            put(floatArrayOf(
                -1f, -1f,
                1f, -1f,
                -1f, 1f,
                1f, 1f,
            ))
            position(0)
        }

    private val quadTexCoords: FloatBuffer = ByteBuffer
        .allocateDirect(4 * 4 * 2)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            // Note: ARCore provides transformed UVs via frame.transformCoordinates2d if needed.
            put(floatArrayOf(
                0f, 1f,
                1f, 1f,
                0f, 0f,
                1f, 0f,
            ))
            position(0)
        }

    fun createOnGlThread() {
        textureId = createExternalTexture()
        program = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        positionAttrib = GLES20.glGetAttribLocation(program, "a_Position")
        texCoordAttrib = GLES20.glGetAttribLocation(program, "a_TexCoord")
        textureUniform = GLES20.glGetUniformLocation(program, "u_Texture")
    }

    fun draw(frame: Frame) {
        // If you need correct UVs under all rotations/aspect ratios, use frame.transformCoordinates2d.
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glUniform1i(textureUniform, 0)

        GLES20.glEnableVertexAttribArray(positionAttrib)
        GLES20.glVertexAttribPointer(positionAttrib, 2, GLES20.GL_FLOAT, false, 0, quadVertices)

        GLES20.glEnableVertexAttribArray(texCoordAttrib)
        GLES20.glVertexAttribPointer(texCoordAttrib, 2, GLES20.GL_FLOAT, false, 0, quadTexCoords)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(positionAttrib)
        GLES20.glDisableVertexAttribArray(texCoordAttrib)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
    }

    private fun createExternalTexture(): Int {
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        val texId = textures[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
        return texId
    }

    private fun createProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vertexShader = loadShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fragmentShader = loadShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        val programId = GLES20.glCreateProgram()
        GLES20.glAttachShader(programId, vertexShader)
        GLES20.glAttachShader(programId, fragmentShader)
        GLES20.glLinkProgram(programId)
        return programId
    }

    private fun loadShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        return shader
    }

    private companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 a_Position;
            attribute vec2 a_TexCoord;
            varying vec2 v_TexCoord;
            void main() {
              gl_Position = a_Position;
              v_TexCoord = a_TexCoord;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external_essl3 : require
            precision mediump float;
            uniform samplerExternalOES u_Texture;
            varying vec2 v_TexCoord;
            void main() {
              gl_FragColor = texture2D(u_Texture, v_TexCoord);
            }
        """
    }
}
