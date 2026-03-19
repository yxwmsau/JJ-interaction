package com.realitylink.ar.rendering

import android.content.Context
import android.opengl.GLES20
import android.opengl.Matrix
import android.util.Log
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN

/**
 * A simple renderer for Point Cloud PLY files.
 * Used for testing when the full Gaussian Splatting renderer is not available.
 */
class SimplePlyRenderer {
    private val TAG = "SimplePlyRenderer"

    private var vboHandle = 0
    private var vertexCount = 0
    private var programHandle = 0
    
    // Shader handles
    private var mvpMatrixHandle = 0
    private var positionHandle = 0
    private var colorHandle = 0
    private var pointSizeHandle = 0

    private val modelMatrix = FloatArray(16)
    private val modelViewMatrix = FloatArray(16)
    private val modelViewProjectionMatrix = FloatArray(16)

    fun createOnGlThread(context: Context, plyFile: String, targetSizeMeters: Float? = null) {
        val vertices = loadPly(context, plyFile, targetSizeMeters) ?: return
        vertexCount = vertices.limit() / 7 // x,y,z, r,g,b,a (attributes structure)

        // Create VBO
        val buffers = IntArray(1)
        GLES20.glGenBuffers(1, buffers, 0)
        vboHandle = buffers[0]

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboHandle)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, vertices.capacity() * 4, vertices, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)

        // Compile shaders
        val vertexShader = loadShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fragmentShader = loadShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)

        programHandle = GLES20.glCreateProgram()
        GLES20.glAttachShader(programHandle, vertexShader)
        GLES20.glAttachShader(programHandle, fragmentShader)
        GLES20.glLinkProgram(programHandle)

        mvpMatrixHandle = GLES20.glGetUniformLocation(programHandle, "u_MVP")
        pointSizeHandle = GLES20.glGetUniformLocation(programHandle, "u_PointSize")
        positionHandle = GLES20.glGetAttribLocation(programHandle, "a_Position")
        colorHandle = GLES20.glGetAttribLocation(programHandle, "a_Color")
    }

    fun draw(viewMatrix: FloatArray, projectionMatrix: FloatArray, modelPoseMatrix: FloatArray) {
        if (vboHandle == 0) return

        GLES20.glUseProgram(programHandle)

        // Calculate MVP
        Matrix.multiplyMM(modelViewMatrix, 0, viewMatrix, 0, modelPoseMatrix, 0)
        Matrix.multiplyMM(modelViewProjectionMatrix, 0, projectionMatrix, 0, modelViewMatrix, 0)

        GLES20.glUniformMatrix4fv(mvpMatrixHandle, 1, false, modelViewProjectionMatrix, 0)
        GLES20.glUniform1f(pointSizeHandle, 10.0f) // Fixed point size for visibility

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboHandle)
        
        // Stride: 7 floats (3 pos + 4 color) * 4 bytes
        val stride = 7 * 4 

        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, stride, 0)

        GLES20.glEnableVertexAttribArray(colorHandle)
        GLES20.glVertexAttribPointer(colorHandle, 4, GLES20.GL_FLOAT, false, stride, 3 * 4)

        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, vertexCount)

        GLES20.glDisableVertexAttribArray(positionHandle)
        GLES20.glDisableVertexAttribArray(colorHandle)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    private fun loadPly(context: Context, filename: String, targetSizeMeters: Float? = null): FloatBuffer? {
        try {
            // Need a stream we can read lines from AND read bytes from reliably.
            val stream = java.io.BufferedInputStream(
                if (java.io.File(filename).exists()) {
                    java.io.FileInputStream(filename)
                } else {
                    context.assets.open(filename)
                },
            )
            
            // Read Header completely
            var isBinary = false
            var vertexCount = 0
            var properties = ArrayList<String>() // Name
            var propertyTypes = ArrayList<String>() // Type: float, uchar, etc.
            
            val headerBuilder = StringBuilder()
            var c: Int
            while (true) {
                c = stream.read()
                if (c == -1) break
                headerBuilder.append(c.toChar())
                if (c == '\n'.code) {
                    val line = headerBuilder.toString().trim()
                    headerBuilder.setLength(0) // Reset buffer
                    
                    if (line == "end_header") break
                    
                    val parts = line.split("\\s+".toRegex())
                    if (parts.isEmpty()) continue
                    
                    if (parts[0] == "format") {
                        if (parts.size > 1 && parts[1].contains("binary")) isBinary = true
                    } else if (parts[0] == "element") {
                        if (parts.size > 2 && parts[1] == "vertex") {
                            vertexCount = parts[2].toInt()
                        }
                    } else if (parts[0] == "property") {
                        if (parts.size > 2) {
                            // Format: property <type> <name>
                            // e.g., property float x
                            propertyTypes.add(parts[1])
                            properties.add(parts[2])
                        }
                    }
                }
            }

            Log.d(TAG, "Loading PLY: $vertexCount vertices, binary=$isBinary, props=${properties.size}")

            val outBuffer = ByteBuffer.allocateDirect(vertexCount * 7 * 4) // x,y,z,r,g,b,a * 4 bytes
            outBuffer.order(ByteOrder.nativeOrder())
            val floatBuffer = outBuffer.asFloatBuffer()

            // Map current properties indices
            var idxX = -1; var idxY = -1; var idxZ = -1
            var idxR = -1; var idxG = -1; var idxB = -1
            
            properties.forEachIndexed { i, name ->
                when(name) {
                    "x" -> idxX = i
                    "y" -> idxY = i
                    "z" -> idxZ = i
                    "red", "diffuse_red", "f_dc_0" -> idxR = i
                    "green", "diffuse_green", "f_dc_1" -> idxG = i
                    "blue", "diffuse_blue", "f_dc_2" -> idxB = i
                }
            }

            if (!isBinary) {
                // ASCII loader
                val reader = BufferedReader(InputStreamReader(stream)) // Wrap remaining stream
                for (i in 0 until vertexCount) {
                    val line = reader.readLine() ?: break
                    val parts = line.trim().split("\\s+".toRegex())
                    if (parts.size < properties.size) continue
                    
                    val x = if(idxX!=-1) parts[idxX].toFloat() else 0f
                    val y = if(idxY!=-1) parts[idxY].toFloat() else 0f
                    val z = if(idxZ!=-1) parts[idxZ].toFloat() else 0f
                    
                    var r = if(idxR!=-1) parts[idxR].toFloat() else 1.0f
                    var g = if(idxG!=-1) parts[idxG].toFloat() else 1.0f
                    var b = if(idxB!=-1) parts[idxB].toFloat() else 1.0f
                    
                    if (r > 1.0f) r /= 255f
                    if (g > 1.0f) g /= 255f
                    if (b > 1.0f) b /= 255f

                    floatBuffer.put(x); floatBuffer.put(y); floatBuffer.put(z)
                    floatBuffer.put(r); floatBuffer.put(g); floatBuffer.put(b); floatBuffer.put(1.0f)
                }
            } else {
                // Binary Loader
                // Calculate stride
                var stride = 0
                val offsets = IntArray(properties.size)
                
                for (i in properties.indices) {
                    offsets[i] = stride
                    val type = propertyTypes[i]
                    stride += when(type) {
                        "float", "float32", "int", "int32" -> 4
                        "double", "float64" -> 8
                        "uchar", "char", "uint8", "int8" -> 1
                        "short", "ushort" -> 2
                        else -> 4 // fallback
                    }
                }
                
                val vertexData = ByteArray(stride)
                for (i in 0 until vertexCount) {
                    var bytesRead = 0
                    while (bytesRead < stride) {
                        val res = stream.read(vertexData, bytesRead, stride - bytesRead)
                        if (res == -1) break
                        bytesRead += res
                    }
                    if (bytesRead < stride) break
                    
                    // Parse X, Y, Z (Assuming Little Endian Float)
                    val x = if (idxX != -1) wrapFloat(vertexData, offsets[idxX]) else 0f
                    val y = if (idxY != -1) wrapFloat(vertexData, offsets[idxY]) else 0f
                    val z = if (idxZ != -1) wrapFloat(vertexData, offsets[idxZ]) else 0f
                    
                    // Parse Color
                    // Note: In standard GS, f_dc are floats. In standard PLY, maybe uchar.
                    var r = 1.0f
                    var g = 1.0f
                    var b = 1.0f
                    
                    if (idxR != -1) {
                        val type = propertyTypes[idxR]
                        r = if (type.contains("float")) wrapFloat(vertexData, offsets[idxR]) 
                            else (vertexData[offsets[idxR]].toInt() and 0xFF) / 255.0f
                        
                        // SH Coeffs logic: 0.5 + 0.282(coeff) ... approximated.
                        // Raw SH0 (f_dc) is roughly color. But can be negative or >1.
                        // Usually for visualization: 0.5 + coeff * 0.28209
                        if (type.contains("float") && properties[idxR].startsWith("f_dc")) {
                            r = 0.5f + r * 0.28209f
                        }
                    }
                    
                    if (idxG != -1) {
                         val type = propertyTypes[idxG]
                        g = if (type.contains("float")) wrapFloat(vertexData, offsets[idxG]) 
                            else (vertexData[offsets[idxG]].toInt() and 0xFF) / 255.0f
                         if (type.contains("float") && properties[idxG].startsWith("f_dc")) {
                            g = 0.5f + g * 0.28209f
                        }
                    }
                    
                    if (idxB != -1) {
                        val type = propertyTypes[idxB]
                        b = if (type.contains("float")) wrapFloat(vertexData, offsets[idxB]) 
                            else (vertexData[offsets[idxB]].toInt() and 0xFF) / 255.0f
                        if (type.contains("float") && properties[idxB].startsWith("f_dc")) {
                            b = 0.5f + b * 0.28209f
                        }
                    }
                    
                    // Clamp
                    r = r.coerceIn(0f, 1f)
                    g = g.coerceIn(0f, 1f)
                    b = b.coerceIn(0f, 1f)

                    floatBuffer.put(x); floatBuffer.put(y); floatBuffer.put(z)
                    floatBuffer.put(r); floatBuffer.put(g); floatBuffer.put(b); floatBuffer.put(1.0f)
                }
            }
            
            floatBuffer.position(0)
            
            // If empty, generate fallback
            if (vertexCount == 0) {
                 return generateTestCube()
            }
            
            // ==========================================
            // 自动归一化: 将模型缩放到合理尺寸并居中
            // ==========================================
            // 如果传入了 explicitScale > 0，则缩放到该尺寸（最长边 = explicitScale 米）
            // 如果 explicitScale <= 0，则假设模型已经是米单位，只做居中处理
            val effectiveTarget = targetSizeMeters ?: 2.0f
            normalizePointCloud(floatBuffer, vertexCount, effectiveTarget)
            
            return floatBuffer

        } catch (e: Exception) {
            Log.e(TAG, "Failed to load PLY", e)
            return generateTestCube()
        }
    }

    /**
     * 将点云居中并缩放
     * @param targetSizeMeters 目标最长边长度（米）。如果 <= 0，则只居中不缩放（保持原始比例）。
     */
    private fun normalizePointCloud(buffer: FloatBuffer, count: Int, targetSizeMeters: Float) {
        if (count == 0) return

        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE

        // 1. 计算边界框 (Stride = 7 floats: x,y,z, r,g,b,a)
        val stride = 7
        for (i in 0 until count) {
            val offset = i * stride
            val x = buffer.get(offset + 0)
            val y = buffer.get(offset + 1)
            val z = buffer.get(offset + 2)

            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
        }

        // 2. 计算中心点和当前尺寸
        val centerX = (minX + maxX) / 2f
        val centerY = (minY + maxY) / 2f
        val centerZ = (minZ + maxZ) / 2f

        val width = maxX - minX
        val height = maxY - minY
        val depth = maxZ - minZ
        val maxDim = maxOf(width, height, depth)

        if (maxDim == 0f) return

        // 3. 计算缩放因子
        var scale = 1.0f
        if (targetSizeMeters > 0) {
            scale = targetSizeMeters / maxDim
             Log.i(TAG, "Auto-scaling model: Original Size=[$width, $height, $depth], Target=$targetSizeMeters, Scale Factor=$scale")
        } else {
             Log.i(TAG, "Keeping original scale relative to meters: Size=[$width, $height, $depth]")
        }

        // 4. 应用变换
        for (i in 0 until count) {
            val offset = i * stride
            val oldX = buffer.get(offset + 0)
            val oldY = buffer.get(offset + 1)
            val oldZ = buffer.get(offset + 2)

            // (Original - Center) * Scale
            // 注意：Y轴通常向上，根据需要可能要翻转，这里保持原始方向
            buffer.put(offset + 0, (oldX - centerX) * scale)
            buffer.put(offset + 1, (oldY - centerY) * scale) 
            buffer.put(offset + 2, (oldZ - centerZ) * scale)
        }
        
        buffer.position(0)
    }

    private fun wrapFloat(data: ByteArray, offset: Int): Float {
        return ByteBuffer.wrap(data, offset, 4).order(ByteOrder.LITTLE_ENDIAN).float
    }
    
    private fun generateTestCube(): FloatBuffer {
        Log.w(TAG, "Generating Test Cube Fallback")
        val size = 0.2f // 20cm
        val vertices = floatArrayOf(
            -size, -size, -size, 1f, 0f, 0f, 1f,
             size, -size, -size, 0f, 1f, 0f, 1f,
             size,  size, -size, 0f, 0f, 1f, 1f,
            -size,  size, -size, 1f, 1f, 0f, 1f,
            -size, -size,  size, 1f, 0f, 1f, 1f,
             size, -size,  size, 0f, 1f, 1f, 1f,
             size,  size,  size, 1f, 1f, 1f, 1f,
            -size,  size,  size, 0f, 0f, 0f, 1f
        )
        val buffer = ByteBuffer.allocateDirect(vertices.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buffer.put(vertices)
        buffer.position(0)
        return buffer
    }

    private fun loadShader(type: Int, shaderCode: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, shaderCode)
        GLES20.glCompileShader(shader)
        return shader
    }

    companion object {
        private const val VERTEX_SHADER = """
            uniform mat4 u_MVP;
            uniform float u_PointSize;
            attribute vec4 a_Position;
            attribute vec4 a_Color;
            varying vec4 v_Color;
            void main() {
                v_Color = a_Color;
                gl_Position = u_MVP * a_Position;
                gl_PointSize = u_PointSize;
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            varying vec4 v_Color;
            void main() {
                gl_FragColor = v_Color;
            }
        """
    }
}
