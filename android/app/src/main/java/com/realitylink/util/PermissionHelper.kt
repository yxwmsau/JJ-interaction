package com.realitylink.util

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

private const val RC_CAMERA_AUDIO = 3001

fun checkAndRequestPermissions(activity: Activity, onGranted: () -> Unit) {
    val requiredPermissions = arrayOf(
        Manifest.permission.CAMERA,
        Manifest.permission.RECORD_AUDIO,
    )

    val allGranted = requiredPermissions.all { permission ->
        ContextCompat.checkSelfPermission(activity, permission) == PackageManager.PERMISSION_GRANTED
    }

    if (allGranted) {
        onGranted()
        return
    }

    ActivityCompat.requestPermissions(activity, requiredPermissions, RC_CAMERA_AUDIO)
}
