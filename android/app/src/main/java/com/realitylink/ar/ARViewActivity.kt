package com.realitylink.ar

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.TextView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.ar.core.ArCoreApk
import com.google.ar.core.exceptions.*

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

        arView = ARGaussianView(this)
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
            setBackgroundColor(0x99000000.toInt())
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 14f
        }
        root.addView(
            overlayText,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP,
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
        } catch (_: UnavailableArcoreNotInstalledException) {
            showOverlay("ARCore 未安装。")
            return
        } catch (_: UnavailableApkTooOldException) {
            showOverlay("ARCore 版本过旧，需要更新。")
            return
        } catch (_: UnavailableSdkTooOldException) {
            showOverlay("当前 APK 依赖的 ARCore SDK 版本过新/不兼容。")
            return
        } catch (_: UnavailableDeviceNotCompatibleException) {
            showOverlay("设备不兼容 ARCore。")
            return
        } catch (_: SecurityException) {
            showOverlay("缺少相机权限，无法进入 AR。")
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

    private companion object {
        const val REQUEST_CAMERA_PERMISSION = 1001
    }
}
