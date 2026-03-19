package com.realitylink.ui.checkout

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import com.realitylink.ui.FlowState
import com.realitylink.ui.SharedFlowViewModel
import com.realitylink.ui.components.StepProgressBar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckoutScreen(
    state: FlowState,
    viewModel: SharedFlowViewModel,
) {
    val context = LocalContext.current
    val product = state.selectedProduct
    var showConfirmDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("以图搜同款") },
                navigationIcon = {
                    IconButton(onClick = { viewModel.goBack() }) {
                        Icon(Icons.Default.ArrowBack, "返回")
                    }
                },
            )
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            StepProgressBar(
                currentStep = 4,
                modifier = Modifier.padding(vertical = 12.dp),
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Product summary card
            if (product != null) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(2.dp),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val imgUrl = (product.imageUrl ?: "").trim()
                            Box(
                                modifier = Modifier
                                    .size(80.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (imgUrl.isNotBlank()) {
                                    SubcomposeAsyncImage(
                                        model = imgUrl,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                        error = { Text("图") },
                                        success = { SubcomposeAsyncImageContent() },
                                    )
                                } else {
                                    Text("无图", fontSize = 10.sp)
                                }
                            }
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    product.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                if (product.priceCny != null) {
                                    Text(
                                        "¥${product.priceCny}",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.error,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        Divider()
                        Spacer(modifier = Modifier.height(12.dp))

                        // Dimensions
                        val dimParts = listOfNotNull(
                            product.widthCm?.let { "宽 ${it.toInt()}cm" },
                            product.depthCm?.let { "深 ${it.toInt()}cm" },
                            product.heightCm?.let { "高 ${it.toInt()}cm" },
                        )
                        if (dimParts.isNotEmpty()) {
                            Row {
                                Text("尺寸: ", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                                Text(dimParts.joinToString(" × "), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Row {
                            Text("来源: ", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                            Text(
                                platformLabel(product.platform),
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Platform selection
            Text(
                "选择平台（自动以图搜同款）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(12.dp))

            val platforms = listOf("taobao" to "淘宝", "jd" to "京东", "pdd" to "拼多多")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                platforms.forEach { (key, label) ->
                    FilterChip(
                        selected = key in state.selectedPlatforms,
                        onClick = { viewModel.togglePlatform(key) },
                        label = { Text(label) },
                        leadingIcon = if (key in state.selectedPlatforms) {
                            { Icon(Icons.Default.Check, null, modifier = Modifier.size(16.dp)) }
                        } else null,
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            val searchKeyword = product?.title?.takeIf { it.isNotBlank() }
                ?: state.analysisSearchQuery.takeIf { it.isNotBlank() }
                ?: state.searchQuery.takeIf { it.isNotBlank() }

            if (searchKeyword != null) {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    ),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "可直接唤起已安装平台并搜索：$searchKeyword",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            state.selectedPlatforms.forEach { platform ->
                                OutlinedButton(
                                    onClick = {
                                        launchPlatformSearch(
                                            platform = platform,
                                            keyword = searchKeyword,
                                            context = context,
                                        )
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Text("打开${platformLabel(platform)}")
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Agent execution status
            if (state.agentStatus != "idle") {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = when (state.agentStatus) {
                            "completed" -> Color(0xFF2E7D32).copy(alpha = 0.1f)
                            "failed" -> MaterialTheme.colorScheme.error.copy(alpha = 0.1f)
                            else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                        },
                    ),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        when (state.agentStatus) {
                            "running" -> {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(32.dp),
                                    strokeWidth = 3.dp,
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                            }
                            "completed" -> {
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = Color(0xFF2E7D32),
                                    modifier = Modifier.size(40.dp),
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                            }
                            "failed" -> {
                                Icon(
                                    Icons.Default.Error,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(40.dp),
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                            }
                            "waiting_confirmation" -> {
                                Icon(
                                    Icons.Default.HourglassTop,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(40.dp),
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                            }
                        }

                        Text(
                            state.agentMessage ?: "代理执行中...",
                            textAlign = TextAlign.Center,
                            fontWeight = FontWeight.Medium,
                        )

                        if (state.agentCurrentStep != null && state.agentTotalSteps != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = state.agentCurrentStep.toFloat() / state.agentTotalSteps.toFloat(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                "步骤 ${state.agentCurrentStep}/${state.agentTotalSteps}",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        if (state.agentStatus == "waiting_confirmation") {
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = { showConfirmDialog = true },
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text("继续自动化")
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Main action
            if (state.agentStatus == "idle" || state.agentStatus == "failed") {
                Button(
                    onClick = { viewModel.executeAgent() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(Icons.Default.ImageSearch, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (state.agentStatus == "failed") "重新执行以图搜" else "一键以图搜同款",
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            if (state.agentStatus == "completed") {
                Button(
                    onClick = { viewModel.resetFlow() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(Icons.Default.Home, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("返回首页", fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }

    // Confirm dialog
    if (showConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmDialog = false },
            title = { Text("确认继续自动化") },
            text = {
                Text(
                    "将使用当前商品图，在你勾选的平台自动执行以图搜同款。" +
                        "\n商品：${product?.title ?: ""}" +
                        if (product?.priceCny != null) "\n参考价: ¥${product.priceCny}" else "",
                )
            },
            confirmButton = {
                Button(onClick = {
                    showConfirmDialog = false
                    viewModel.confirmPurchase()
                }) {
                    Text("开始")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmDialog = false }) {
                    Text("取消")
                }
            },
        )
    }
}

private fun platformLabel(platform: String): String = when (platform.lowercase()) {
    "taobao" -> "淘宝"
    "jd" -> "京东"
    "pdd" -> "拼多多"
    "google_shopping" -> "Google Shopping"
    else -> platform
}

private fun launchPlatformSearch(
    platform: String,
    keyword: String,
    context: android.content.Context,
) {
    val encoded = Uri.encode(keyword)

    val intents = when (platform.lowercase()) {
        "taobao" -> listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse("taobao://s.taobao.com?q=$encoded")).apply {
                setPackage("com.taobao.taobao")
            },
            Intent(Intent.ACTION_VIEW, Uri.parse("https://s.m.taobao.com/h5?q=$encoded")).apply {
                setPackage("com.taobao.taobao")
            },
            Intent(Intent.ACTION_VIEW, Uri.parse("https://s.taobao.com/search?q=$encoded")),
        )

        "jd" -> listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse("openapp.jdmobile://virtual?params={\"des\":\"productList\",\"keyWord\":\"$encoded\"}")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://so.m.jd.com/ware/search.action?keyword=$encoded")).apply {
                setPackage("com.jingdong.app.mall")
            },
            Intent(Intent.ACTION_VIEW, Uri.parse("https://so.m.jd.com/ware/search.action?keyword=$encoded")),
        )

        "pdd" -> listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse("pinduoduo://com.xunmeng.pinduoduo/search_result.html?search_key=$encoded")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://mobile.yangkeduo.com/search_result.html?search_key=$encoded")).apply {
                setPackage("com.xunmeng.pinduoduo")
            },
            Intent(Intent.ACTION_VIEW, Uri.parse("https://mobile.yangkeduo.com/search_result.html?search_key=$encoded")),
        )

        else -> listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.bing.com/search?q=$encoded")),
        )
    }

    val launched = intents.any { intent ->
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    if (!launched) {
        Toast.makeText(context, "未找到可用应用，已尝试网页回退", Toast.LENGTH_SHORT).show()
    }
}
