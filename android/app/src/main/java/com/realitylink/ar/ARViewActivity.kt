package com.realitylink.ar

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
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

        if (!hasCameraPermission()) {
            requestCameraPermission()
        }
    }

    override fun onResume() {
        super.onResume()

        if (!hasCameraPermission()) {
            requestCameraPermission()
            return
        }

        // Ensure ARCore is installed/available.
        try {
            when (ArCoreApk.getInstance().requestInstall(this, !installRequested)) {
                ArCoreApk.InstallStatus.INSTALL_REQUESTED -> {
                    installRequested = true
                    return
                }
                ArCoreApk.InstallStatus.INSTALLED -> {
                    // continue
                }
            }
        } catch (_: UnavailableUserDeclinedInstallationException) {
            return
        }

        try {
            arView?.setupARSession(this)
        } catch (_: UnavailableArcoreNotInstalledException) {
            return
        } catch (_: UnavailableApkTooOldException) {
            return
        } catch (_: UnavailableSdkTooOldException) {
            return
        } catch (_: UnavailableDeviceNotCompatibleException) {
            return
        } catch (_: SecurityException) {
            return
        }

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
        super.onDestroy()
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
