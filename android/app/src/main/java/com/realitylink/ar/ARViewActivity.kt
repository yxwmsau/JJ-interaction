package com.realitylink.ar

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.TextView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.ar.core.ArCoreApk
import com.google.ar.core.exceptions.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * AR entry activity.
 *
 * Handles ARCore availability/install + camera permission, and hosts [ARGaussianView].
 */
class ARViewActivity : ComponentActivity() {

    private var arView: ARGaussianView? = null
    private var installRequested: Boolean = false
    private var overlayText: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this)
        setContentView(root)

        arView = ARGaussianView(this).apply {
            // 设置追踪状态监听器
            setTrackingStateListener { trackingState ->
                runOnUiThread {
                    when (trackingState) {
                        "TRACKING" -> hideOverlay()
                        "PAUSED" -> showOverlay(
                            "🔄 正在初始化 AR 追踪...\n\n" +
                            "💡 提示：\n" +
                            "• 缓慢左右移动手机\n" +
                            "• 确保光线充足\n" +
                            "• 对准有纹理的表面（不要对着白墙）"
                        )
                        "STOPPED" -> showOverlay("AR 追踪已停止")
                    }
                }
            }
            val localModelPath = intent.getStringExtra(EXTRA_MODEL_LOCAL_PATH)
            val taskId = intent.getStringExtra(EXTRA_TASK_ID)
            val widthCm = intent.getFloatExtra(EXTRA_WIDTH_CM, -1f).takeIf { it > 0f }
            val heightCm = intent.getFloatExtra(EXTRA_HEIGHT_CM, -1f).takeIf { it > 0f }
            val depthCm = intent.getFloatExtra(EXTRA_DEPTH_CM, -1f).takeIf { it > 0f }

            if (widthCm != null || heightCm != null || depthCm != null) {
                setExpectedPhysicalSizeCm(widthCm, heightCm, depthCm)
            }

            if (!localModelPath.isNullOrBlank() && File(localModelPath).exists()) {
                loadGaussianModel(localModelPath)
            } else if (!taskId.isNullOrBlank()) {
                downloadAndLoadLatestModel(taskId)
            } else {
                // Fallback only when no reconstruction result is provided.
                loadGaussianModel("bird_rgba.ply")
            }
        }
        root.addView(
            arView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )

        overlayText = TextView(this).apply {
            visibility = View.GONE
            setPadding(24, 24, 24, 24)
            setBackgroundColor(0xDD000000.toInt())  // 更不透明
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 16f
            gravity = Gravity.CENTER
        }
        root.addView(
            overlayText,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,  // 改为居中显示
            ),
        )

        if (!hasCameraPermission()) {
            requestCameraPermission()
        }
    }

    override fun onResume() {
        super.onResume()

        if (!hasCameraPermission()) {
            requestCameraPermission()
            showOverlay("需要相机权限才能进入 AR。请授权后重试。")
            return
        }

        // Quick availability check first; emulator often reports unsupported.
        when (val availability = ArCoreApk.getInstance().checkAvailability(this)) {
            ArCoreApk.Availability.SUPPORTED_INSTALLED,
            ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD,
            ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED -> {
                // continue
            }
            else -> {
                showOverlay(
                    "当前设备/模拟器不支持 ARCore。\n" +
                        "建议：使用真机（支持 ARCore）或创建支持 AR 的 Emulator 镜像（Google APIs）并在 Extended Controls 启用 AR。",
                )
                // Keep activity visible (no crash), but don't attempt to start AR session.
                return
            }
        }

        // Ensure ARCore is installed/available.
        try {
            when (ArCoreApk.getInstance().requestInstall(this, !installRequested)) {
                ArCoreApk.InstallStatus.INSTALL_REQUESTED -> {
                    installRequested = true
                    showOverlay("正在请求安装/更新 ARCore…安装完成后返回即可。")
                    return
                }
                ArCoreApk.InstallStatus.INSTALLED -> {
                    // continue
                }
            }
        } catch (_: UnavailableUserDeclinedInstallationException) {
            showOverlay("你拒绝了 ARCore 安装/更新，无法进入 AR。")
            return
        }

        try {
            arView?.setupARSession(this)
        } catch (e: UnavailableArcoreNotInstalledException) {
            showOverlay("ARCore 未安装。\n请从 Google Play 安装 'Google Play Services for AR'")
            android.util.Log.e("ARViewActivity", "ARCore not installed", e)
            return
        } catch (e: UnavailableApkTooOldException) {
            showOverlay("ARCore 版本过旧，需要更新。\n请更新 Google Play Services for AR")
            android.util.Log.e("ARViewActivity", "ARCore too old", e)
            return
        } catch (e: UnavailableSdkTooOldException) {
            showOverlay("当前 APK 依赖的 ARCore SDK 版本过新/不兼容。")
            android.util.Log.e("ARViewActivity", "SDK incompatible", e)
            return
        } catch (e: UnavailableDeviceNotCompatibleException) {
            showOverlay("设备不兼容 ARCore。\n请访问 developers.google.com/ar/devices 查看兼容设备列表")
            android.util.Log.e("ARViewActivity", "Device not compatible", e)
            return
        } catch (e: SecurityException) {
            showOverlay("缺少相机权限，无法进入 AR。\n请在设置中授予相机权限")
            android.util.Log.e("ARViewActivity", "Camera permission denied", e)
            return
        } catch (e: Exception) {
            showOverlay("AR 初始化失败：${e.message}\n请查看 Logcat 了解详情")
            android.util.Log.e("ARViewActivity", "AR setup failed", e)
            return
        }

        if (arView?.hasSession() != true) {
            showOverlay(
                "AR Session 初始化失败（模拟器常见）。\n" +
                    "请使用真机验证 AR 路径。",
            )
            return
        }

        hideOverlay()

        arView?.resumeAR()
        arView?.onResume()
    }

    override fun onPause() {
        arView?.pauseAR()
        arView?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        arView?.release()
        arView = null
        overlayText = null
        super.onDestroy()
    }

    private fun showOverlay(message: String) {
        overlayText?.text = message
        overlayText?.visibility = View.VISIBLE
    }

    private fun hideOverlay() {
        overlayText?.visibility = View.GONE
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CAMERA_PERMISSION) {
            // onResume will re-attempt setup.
        }
    }

    private fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestCameraPermission() {
        ActivityCompat.requestPermissions(
            this,
            arrayOf(Manifest.permission.CAMERA),
            REQUEST_CAMERA_PERMISSION,
        )
    }

    private fun downloadAndLoadLatestModel(taskId: String) {
        lifecycleScope.launch {
            try {
                showOverlay("正在加载最新模型...\n任务ID: $taskId")

                val outputFile = withContext(Dispatchers.IO) {
                    val response = com.realitylink.network.ApiClient.api.downloadModel(taskId = taskId, format = "ply")
                    if (!response.isSuccessful || response.body() == null) {
                        throw IllegalStateException("下载模型失败: HTTP ${response.code()}")
                    }

                    val dir = File(cacheDir, "reconstruction_models")
                    dir.mkdirs()

                    val file = File(dir, "model_${taskId}_${System.currentTimeMillis()}.ply")
                    response.body()!!.byteStream().use { input ->
                        file.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    file
                }

                arView?.loadGaussianModel(outputFile.absolutePath)
                hideOverlay()
            } catch (e: Exception) {
                android.util.Log.e("ARViewActivity", "Failed to download latest model for AR", e)
                showOverlay("加载最新模型失败，已使用默认模型。\n${e.message}")
                arView?.loadGaussianModel("bird_rgba.ply")
            }
        }
    }

    companion object {
        const val EXTRA_TASK_ID = "extra_task_id"
        const val EXTRA_MODEL_LOCAL_PATH = "extra_model_local_path"
        const val EXTRA_WIDTH_CM = "extra_width_cm"
        const val EXTRA_HEIGHT_CM = "extra_height_cm"
        const val EXTRA_DEPTH_CM = "extra_depth_cm"
        const val REQUEST_CAMERA_PERMISSION = 1001
    }
}
