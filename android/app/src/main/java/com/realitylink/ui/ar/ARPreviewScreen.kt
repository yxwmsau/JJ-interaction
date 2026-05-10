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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.ar.core.ArCoreApk
import com.realitylink.ar.ARViewActivity
import com.realitylink.ui.FlowState
import com.realitylink.ui.SharedFlowViewModel
import com.realitylink.ui.components.FeedbackPanel
import com.realitylink.ui.components.resolveArFeedback

@OptIn(ExperimentalMaterial3Api::class)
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
    val scrollState = rememberScrollState()
    val originalProductUrl = product?.productUrl?.takeIf { it.isNotBlank() }
    val dimensionText = listOfNotNull(
        product?.widthCm?.let { "宽 ${it.toInt()}cm" },
        product?.depthCm?.let { "深 ${it.toInt()}cm" },
        product?.heightCm?.let { "高 ${it.toInt()}cm" },
    ).joinToString("  ·  ")
    val productMetaText = listOfNotNull(
        product?.priceCny?.let { "¥$it" },
        dimensionText.takeIf { it.isNotBlank() },
    ).joinToString("  ·  ")
    val modelOriginText = if (state.reconstructionCacheHit) {
        "历史缓存模型已就绪"
    } else {
        "最新模型已就绪"
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { arReadiness = evaluateArReadiness(context) },
    )

    fun launchArPreview() {
        arReadiness = evaluateArReadiness(context)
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
            arLaunchError = "AR 启动失败，你可以稍后重试，或先进入商品确认。"
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                arReadiness = evaluateArReadiness(context)
            }
            if (event == Lifecycle.Event.ON_RESUME && arLaunched) {
                arLaunched = false
                arReturnHint = "已从 AR 返回。你可以再次进入预览确认细节，或直接进入商品确认。"
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AR 实景预览") },
                navigationIcon = {
                    IconButton(onClick = { viewModel.goBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.goToHelp() }) {
                        Icon(Icons.Default.HelpOutline, contentDescription = "帮助中心")
                    }
                },
            )
        },
        bottomBar = {
            Surface(shadowElevation = 8.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(
                        onClick = { launchArPreview() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("启动 AR 相机", fontWeight = FontWeight.Bold)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.goBack() },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("返回建模")
                        }
                        FilledTonalButton(
                            onClick = { viewModel.goToCheckout() },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.Default.ShoppingCart, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("商品确认")
                        }
                    }
                }
            }
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Card(
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = Color.Transparent),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.96f),
                                ),
                            ),
                        )
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                        ) {
                            Icon(
                                Icons.Default.ViewInAr,
                                contentDescription = null,
                                modifier = Modifier.padding(14.dp).size(28.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "进入相机查看真实摆放",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "重点看比例、遮挡和动线。定位不稳时缓慢移动手机。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!product?.title.isNullOrBlank()) {
                            Text(
                                text = product!!.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                            ) {
                                Text(
                                    text = modelOriginText,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }

                            if (arReadiness.requiresInstallOrUpdate) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.92f),
                                ) {
                                    Text(
                                        text = "首次进入会处理 ARCore",
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    )
                                }
                            }
                        }

                        if (productMetaText.isNotBlank()) {
                            Text(
                                text = productMetaText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                ),
            ) {
            Column(
                modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = arReadiness.headline,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = arReadiness.detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                                Text("重新检测")
                            }
                        }

                        TextButton(onClick = { viewModel.goToHelp() }) {
                            Text("查看帮助")
                        }
                    }
                }
            }

            Card(shape = RoundedCornerShape(22.dp)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "进入后先看这三点",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "1. 比例是否自然",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "2. 是否挡住行走动线",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "3. 点击地面可重新放置",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            if (arFeedback != null) {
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
                                Text("商品确认")
                            }
                        }
                    },
                )
            }

            if (product != null) {
                Card(shape = RoundedCornerShape(22.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "商品校对",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = product.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                        )
                        if (productMetaText.isNotBlank()) {
                            Text(
                                text = productMetaText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = modelOriginText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!originalProductUrl.isNullOrBlank()) {
                            TextButton(
                                onClick = {
                                    try {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(originalProductUrl)))
                                    } catch (_: Exception) {
                                        Toast.makeText(context, "无法打开原商品页", Toast.LENGTH_SHORT).show()
                                    }
                                },
                            ) {
                                Text("打开原商品页")
                            }
                        }
                    }
                }
            }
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
            detail = "先授予相机权限，再进入 AR 查看实时画面。",
        )
    }

    return when (ArCoreApk.getInstance().checkAvailability(context)) {
        ArCoreApk.Availability.SUPPORTED_INSTALLED -> ArReadiness(
            canLaunch = true,
            requiresInstallOrUpdate = false,
            needsCameraPermission = false,
            headline = "设备已就绪",
            detail = "当前设备支持 AR，可直接进入相机查看摆放效果。",
        )

        ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED,
        ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD -> ArReadiness(
            canLaunch = true,
            requiresInstallOrUpdate = true,
            needsCameraPermission = false,
            headline = "需要安装或更新 ARCore",
            detail = "点击启动后，系统会引导安装或更新 Google Play Services for AR。",
        )

        ArCoreApk.Availability.UNKNOWN_CHECKING,
        ArCoreApk.Availability.UNKNOWN_TIMED_OUT -> ArReadiness(
            canLaunch = false,
            requiresInstallOrUpdate = false,
            needsCameraPermission = false,
            headline = "仍在检测设备能力",
            detail = "请稍候重新检测；如果持续失败，可查看帮助或直接进入商品确认。",
        )

        else -> ArReadiness(
            canLaunch = false,
            requiresInstallOrUpdate = false,
            needsCameraPermission = false,
            headline = "当前设备不支持 AR",
            detail = "建议改用支持 ARCore 的真机，或直接进入商品确认。",
        )
    }
}

