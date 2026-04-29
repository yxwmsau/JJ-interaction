package com.realitylink.ui.ar

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.ar.core.ArCoreApk
import com.realitylink.ar.ARViewActivity
import com.realitylink.ui.FlowState
import com.realitylink.ui.SharedFlowViewModel
import com.realitylink.ui.components.FeedbackPanel
import com.realitylink.ui.components.resolveArFeedback

@Composable
fun ARPreviewScreen(
    state: FlowState,
    viewModel: SharedFlowViewModel,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val product = state.selectedProduct
    var arLaunched by remember { mutableStateOf(false) }
    var arLaunchError by remember { mutableStateOf<String?>(null) }
    var arReturnHint by remember { mutableStateOf<String?>(null) }
    var arReadiness by remember { mutableStateOf(evaluateArReadiness(context)) }
    val arFeedback = resolveArFeedback(arLaunchError, arReturnHint)
    val modelOriginText = if (state.reconstructionCacheHit) {
        "当前 AR 使用的是历史缓存模型，返回速度会更稳定。"
    } else {
        "当前 AR 使用的是刚生成的新模型，建议重点检查比例与摆放位置。"
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { arReadiness = evaluateArReadiness(context) },
    )

    fun launchArPreview() {
        arReadiness = evaluateArReadiness(context)
        if (!arReadiness.canLaunch) {
            arLaunchError = arReadiness.detail
            return
        }
        arLaunchError = null
        arReturnHint = null
        val intent = Intent(context, ARViewActivity::class.java).apply {
            putExtra(ARViewActivity.EXTRA_TASK_ID, state.reconstructionTaskId)
            putExtra(ARViewActivity.EXTRA_MODEL_LOCAL_PATH, state.modelLocalPath)
            state.selectedProduct?.widthCm?.toFloat()?.let {
                putExtra(ARViewActivity.EXTRA_WIDTH_CM, it)
            }
            state.selectedProduct?.heightCm?.toFloat()?.let {
                putExtra(ARViewActivity.EXTRA_HEIGHT_CM, it)
            }
            state.selectedProduct?.depthCm?.toFloat()?.let {
                putExtra(ARViewActivity.EXTRA_DEPTH_CM, it)
            }
        }

        try {
            arLaunched = true
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            arLaunched = false
            arLaunchError = "当前设备无法启动 AR 预览，请确认使用支持 ARCore 的真机。"
        } catch (_: Exception) {
            arLaunched = false
            arLaunchError = "AR 启动失败，你可以稍后重试，或先进入下单环节。"
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                arReadiness = evaluateArReadiness(context)
            }
            if (event == Lifecycle.Event.ON_RESUME && arLaunched) {
                arLaunched = false
                arReturnHint = "已从 AR 返回。你可以再次进入预览确认细节，或直接进入下单环节。"
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // AR launch area / placeholder
        if (!arLaunched) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
                                MaterialTheme.colorScheme.background,
                            ),
                        ),
                    )
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    Icons.Default.ViewInAr,
                    contentDescription = null,
                    modifier = Modifier.size(80.dp),
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                )
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    "AR 沉浸式预览",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "在真实环境中查看3D商品效果",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "支持拖拽移动 · 双指缩放 · 旋转调整",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                )
                Spacer(modifier = Modifier.height(16.dp))

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "开始前建议确认",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "1. 先看商品与地面的比例是否自然",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "2. 再看动线是否被遮挡，是否影响通行",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "3. 如果定位不稳，缓慢移动手机重新寻找平面",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = modelOriginText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "设备预检查：${arReadiness.headline}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = arReadiness.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (arReadiness.needsCameraPermission) {
                                FilledTonalButton(onClick = {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }) {
                                    Text("授予相机权限")
                                }
                            } else {
                                TextButton(onClick = { arReadiness = evaluateArReadiness(context) }) {
                                    Text("重新检测设备")
                                }
                            }

                            TextButton(onClick = { viewModel.goToHelp() }) {
                                Text("查看帮助")
                            }
                        }
                    }
                }

                if (arFeedback != null) {
                    Spacer(modifier = Modifier.height(16.dp))
                    FeedbackPanel(
                        title = arFeedback.title,
                        message = arFeedback.message,
                        tone = arFeedback.tone,
                        actions = {
                            if (!arLaunchError.isNullOrBlank()) {
                                if (arReadiness.needsCameraPermission) {
                                    TextButton(onClick = {
                                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                    }) {
                                        Text("授予权限")
                                    }
                                } else {
                                    TextButton(onClick = { arReadiness = evaluateArReadiness(context) }) {
                                        Text("重新检测")
                                    }
                                }
                                TextButton(onClick = { viewModel.goToHelp() }) {
                                    Text("查看帮助")
                                }
                            } else {
                                TextButton(onClick = { launchArPreview() }) {
                                    Text("再次进入")
                                }
                                TextButton(onClick = { viewModel.goToCheckout() }) {
                                    Text("进入下单")
                                }
                            }
                        },
                    )
                }

                Spacer(modifier = Modifier.height(32.dp))
                Button(
                    onClick = { launchArPreview() },
                    enabled = arReadiness.canLaunch,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (arReadiness.requiresInstallOrUpdate) "安装/更新 ARCore 后进入"
                        else "启动 AR 相机",
                        fontWeight = FontWeight.Bold,
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                OutlinedButton(
                    onClick = { viewModel.goToCheckout() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(Icons.Default.ShoppingCart, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("跳过 AR，直接进入下单")
                }

                Spacer(modifier = Modifier.height(16.dp))

                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    ),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("技术说明", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("• ARCore 空间追踪定位", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("• 3D Gaussian Splatting 渲染 (开发中)", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("• 需要支持 ARCore 的真机设备", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        // Bottom floating panel with product info and actions
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    MaterialTheme.colorScheme.surface,
                    RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                )
                .padding(20.dp),
        ) {
            // Product info
            if (product != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            product.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        if (product.priceCny != null) {
                            Text(
                                "¥${product.priceCny}",
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        val dimText = listOfNotNull(
                            product.widthCm?.let { "宽 ${it.toInt()}cm" },
                            product.depthCm?.let { "深 ${it.toInt()}cm" },
                            product.heightCm?.let { "高 ${it.toInt()}cm" },
                        ).joinToString("  ")
                        if (dimText.isNotBlank()) {
                            Text(
                                text = dimText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = modelOriginText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }

            // Action buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = { viewModel.goBack() },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("返回建模页")
                }
                Button(
                    onClick = { viewModel.goToCheckout() },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Default.ShoppingCart, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("进入下单环节")
                }
            }

            if (!product?.productUrl.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(
                    onClick = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(product?.productUrl)))
                        } catch (_: Exception) {
                            Toast.makeText(context, "无法打开原商品页", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text("打开原商品页复核参数")
                }
            }
        }

        // Top back button
        IconButton(
            onClick = { viewModel.goBack() },
            modifier = Modifier
                .statusBarsPadding()
                .padding(8.dp)
                .background(Color.Black.copy(alpha = 0.3f), CircleShape),
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Color.White)
        }

        IconButton(
            onClick = { viewModel.goToHelp() },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(8.dp)
                .background(Color.Black.copy(alpha = 0.3f), CircleShape),
        ) {
            Icon(Icons.Default.HelpOutline, "帮助中心", tint = Color.White)
        }
    }
}

private data class ArReadiness(
    val canLaunch: Boolean,
    val requiresInstallOrUpdate: Boolean,
    val needsCameraPermission: Boolean,
    val headline: String,
    val detail: String,
)

private fun evaluateArReadiness(context: Context): ArReadiness {
    val hasCameraPermission = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.CAMERA,
    ) == PackageManager.PERMISSION_GRANTED

    if (!hasCameraPermission) {
        return ArReadiness(
            canLaunch = false,
            requiresInstallOrUpdate = false,
            needsCameraPermission = true,
            headline = "缺少相机权限",
            detail = "AR 预览依赖相机权限。请先授权，再重新检测或启动 AR。",
        )
    }

    return when (ArCoreApk.getInstance().checkAvailability(context)) {
        ArCoreApk.Availability.SUPPORTED_INSTALLED -> ArReadiness(
            canLaunch = true,
            requiresInstallOrUpdate = false,
            needsCameraPermission = false,
            headline = "设备已就绪",
            detail = "当前设备支持 AR 预览，可以直接进入相机查看摆放效果。",
        )

        ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED,
        ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD -> ArReadiness(
            canLaunch = true,
            requiresInstallOrUpdate = true,
            needsCameraPermission = false,
            headline = "需要安装或更新 ARCore",
            detail = "点击启动后，系统会请求安装或更新 Google Play Services for AR。",
        )

        ArCoreApk.Availability.UNKNOWN_CHECKING,
        ArCoreApk.Availability.UNKNOWN_TIMED_OUT -> ArReadiness(
            canLaunch = false,
            requiresInstallOrUpdate = false,
            needsCameraPermission = false,
            headline = "仍在检测设备能力",
            detail = "请稍候重新检测；如果持续失败，建议直接查看帮助或跳过 AR。",
        )

        else -> ArReadiness(
            canLaunch = false,
            requiresInstallOrUpdate = false,
            needsCameraPermission = false,
            headline = "当前设备不支持 AR",
            detail = "建议改用支持 ARCore 的真机；你也可以直接进入下单环节，不影响其余流程。",
        )
    }
}

