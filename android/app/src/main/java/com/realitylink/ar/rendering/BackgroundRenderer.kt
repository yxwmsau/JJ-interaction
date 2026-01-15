package com.realitylink.ar.rendering

import android.content.Context
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLES30
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Google ARCore 官方优化的 BackgroundRenderer
 * 
 * 基于 ARCore SDK 示例代码，经过 Google 优化的相机背景渲染器
 * 相比自定义实现，提供更好的画质和性能
 */
class BackgroundRenderer {
    private var quadCoords: FloatBuffer? = null
    private var quadTexCoords: FloatBuffer? = null

    private var cameraProgram = 0
    private var depthProgram = 0

    private var cameraPositionAttrib = 0
    private var cameraTexCoordAttrib = 0
    private var cameraTextureUniform = 0

    private var depthPositionAttrib = 0
    private var depthTexCoordAttrib = 0
    private var depthTextureUniform = 0

    private var cameraTextureId = -1
    private var depthTextureId = -1

    private var suppressTimestampZeroRendering = true
    private var isFirstFrame = true

    /**
     * 获取相机纹理ID
     */
    fun getTextureId(): Int = cameraTextureId

    /**
     * 创建OpenGL资源
     */
    fun createOnGlThread(context: Context) {
        // 生成相机纹理（External OES）
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        cameraTextureId = textures[0]
        val textureTarget = GLES11Ext.GL_TEXTURE_EXTERNAL_OES
        GLES20.glBindTexture(textureTarget, cameraTextureId)
        GLES20.glTexParameteri(textureTarget, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(textureTarget, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(textureTarget, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(textureTarget, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)

        // 创建顶点和纹理坐标缓冲
        val numVertices = 4
        if (numVertices != QUAD_COORDS.size / COORDS_PER_VERTEX) {
            throw RuntimeException("Unexpected number of vertices in BackgroundRenderer.")
        }

        val bbCoords = ByteBuffer.allocateDirect(QUAD_COORDS.size * FLOAT_SIZE)
        bbCoords.order(ByteOrder.nativeOrder())
        quadCoords = bbCoords.asFloatBuffer()
        quadCoords!!.put(QUAD_COORDS)
        quadCoords!!.position(0)

        val bbTexCoordsTransformed =
            ByteBuffer.allocateDirect(numVertices * TEXCOORDS_PER_VERTEX * FLOAT_SIZE)
        bbTexCoordsTransformed.order(ByteOrder.nativeOrder())
        quadTexCoords = bbTexCoordsTransformed.asFloatBuffer()

        // 编译着色器程序
        val vertexShader = ShaderUtil.loadGLShader(
            TAG, context, GLES20.GL_VERTEX_SHADER, CAMERA_VERTEX_SHADER_NAME
        )
        val fragmentShader = ShaderUtil.loadGLShader(
            TAG, context, GLES20.GL_FRAGMENT_SHADER, CAMERA_FRAGMENT_SHADER_NAME
        )

        cameraProgram = GLES20.glCreateProgram()
        GLES20.glAttachShader(cameraProgram, vertexShader)
        GLES20.glAttachShader(cameraProgram, fragmentShader)
        GLES20.glLinkProgram(cameraProgram)
        GLES20.glUseProgram(cameraProgram)
        ShaderUtil.checkGLError(TAG, "Program creation")

        cameraPositionAttrib = GLES20.glGetAttribLocation(cameraProgram, "a_Position")
        cameraTexCoordAttrib = GLES20.glGetAttribLocation(cameraProgram, "a_TexCoord")
        ShaderUtil.checkGLError(TAG, "Program parameters")

        cameraTextureUniform = GLES20.glGetUniformLocation(cameraProgram, "sTexture")
        ShaderUtil.checkGLError(TAG, "Program parameters")

        android.util.Log.d(TAG, "✅ Google官方BackgroundRenderer初始化成功")
    }

    /**
     * 绘制相机背景
     */
    fun draw(frame: Frame) {
        // 如果帧时间戳为0，跳过渲染（避免黑屏）
        if (frame.timestamp == 0L && suppressTimestampZeroRendering) {
            return
        }

        if (frame.hasDisplayGeometryChanged() || isFirstFrame) {
            NDC_QUAD_COORDS_BUFFER.position(0)
            quadTexCoords?.position(0)
            frame.transformCoordinates2d(
                Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
                NDC_QUAD_COORDS_BUFFER,
                Coordinates2d.TEXTURE_NORMALIZED,
                quadTexCoords
            )
            isFirstFrame = false
        }

        if (quadCoords == null || quadTexCoords == null) {
            return
        }

        // 禁用深度写入（相机背景在最底层）
        GLES20.glDepthMask(false)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)

        GLES20.glUseProgram(cameraProgram)
        GLES20.glUniform1i(cameraTextureUniform, 0)

        // 绘制全屏四边形
        quadCoords!!.position(0)
        GLES20.glVertexAttribPointer(
            cameraPositionAttrib, COORDS_PER_VERTEX, GLES20.GL_FLOAT, false, 0, quadCoords
        )
        quadTexCoords!!.position(0)
        GLES20.glVertexAttribPointer(
            cameraTexCoordAttrib, TEXCOORDS_PER_VERTEX, GLES20.GL_FLOAT, false, 0, quadTexCoords
        )

        GLES20.glEnableVertexAttribArray(cameraPositionAttrib)
        GLES20.glEnableVertexAttribArray(cameraTexCoordAttrib)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(cameraPositionAttrib)
        GLES20.glDisableVertexAttribArray(cameraTexCoordAttrib)

        // 恢复深度写入
        GLES20.glDepthMask(true)

        ShaderUtil.checkGLError(TAG, "BackgroundRendererDraw")
    }

    companion object {
        private const val TAG = "BackgroundRenderer"

        private const val COORDS_PER_VERTEX = 2
        private const val TEXCOORDS_PER_VERTEX = 2
        private const val FLOAT_SIZE = 4

        private const val CAMERA_VERTEX_SHADER_NAME = "shaders/screenquad.vert"
        private const val CAMERA_FRAGMENT_SHADER_NAME = "shaders/screenquad.frag"

        private val QUAD_COORDS = floatArrayOf(
            -1.0f, -1.0f,
            +1.0f, -1.0f,
            -1.0f, +1.0f,
            +1.0f, +1.0f
        )

        private val NDC_QUAD_COORDS_BUFFER: FloatBuffer by lazy {
            ByteBuffer.allocateDirect(QUAD_COORDS.size * FLOAT_SIZE).apply {
                order(ByteOrder.nativeOrder())
            }.asFloatBuffer().apply {
                put(QUAD_COORDS)
                position(0)
            }
        }
    }
}

/**
 * Shader工具类
 */
object ShaderUtil {
    fun loadGLShader(tag: String, context: Context, type: Int, filename: String): Int {
        val code = try {
            context.assets.open(filename).bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            android.util.Log.e(tag, "❌ 无法加载shader: $filename", e)
            // 如果assets中没有，使用内置shader
            if (type == GLES20.GL_VERTEX_SHADER) {
                DEFAULT_VERTEX_SHADER
            } else {
                DEFAULT_FRAGMENT_SHADER
            }
        }

        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, code)
        GLES20.glCompileShader(shader)

        val compileStatus = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compileStatus, 0)

        if (compileStatus[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            android.util.Log.e(tag, "❌ Shader编译失败: $filename\n$log")
            GLES20.glDeleteShader(shader)
            throw RuntimeException("Shader编译失败: $filename")
        }

        return shader
    }

    fun checkGLError(tag: String, label: String) {
        var error = GLES20.glGetError()
        var hasError = false
        while (error != GLES20.GL_NO_ERROR) {
            android.util.Log.e(tag, "$label: glError $error")
            hasError = true
            error = GLES20.glGetError()
        }
        if (hasError) {
            throw RuntimeException("$label: glError occurred")
        }
    }

    // 内置默认shader（如果assets中没有文件）
    private const val DEFAULT_VERTEX_SHADER = """
        attribute vec4 a_Position;
        attribute vec2 a_TexCoord;
        varying vec2 v_TexCoord;
        void main() {
            gl_Position = a_Position;
            v_TexCoord = a_TexCoord;
        }
    """

    private const val DEFAULT_FRAGMENT_SHADER = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;
        varying vec2 v_TexCoord;
        uniform samplerExternalOES sTexture;
        void main() {
            gl_FragColor = texture2D(sTexture, v_TexCoord);
        }
    """
}
