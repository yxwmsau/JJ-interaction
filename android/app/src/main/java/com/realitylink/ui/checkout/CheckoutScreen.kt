package com.realitylink.ui.checkout

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import com.realitylink.ui.FlowScreen
import com.realitylink.ui.FlowState
import com.realitylink.ui.SharedFlowViewModel
import com.realitylink.ui.components.FeedbackPanel
import com.realitylink.ui.components.StepProgressBar
import com.realitylink.ui.components.resolveAgentFeedback

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CheckoutScreen(
    state: FlowState,
    viewModel: SharedFlowViewModel,
) {
    val context = LocalContext.current
    val product = state.selectedProduct
    var showConfirmDialog by remember { mutableStateOf(false) }
    val originalProductUrl = product?.productUrl?.takeIf { it.isNotBlank() }
    val selectedPlatformCount = state.selectedPlatforms.size
    val agentFeedback = resolveAgentFeedback(state.agentStatus, state.agentMessage)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("以图搜同款") },
                navigationIcon = {
                    IconButton(onClick = { viewModel.goBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.goToHelp() }) {
                        Icon(Icons.Default.HelpOutline, contentDescription = "帮助中心")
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

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                ),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "最后一步：决定怎么买",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "你可以直接让代理自动执行以图搜同款，也可以手动打开平台作为兜底方案。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        text = "当前已选择 $selectedPlatformCount 个平台；系统会自动防止你取消最后一个平台。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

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

                        if (!originalProductUrl.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            TextButton(onClick = {
                                openExternalUrl(
                                    url = originalProductUrl,
                                    context = context,
                                    errorMessage = "无法打开原商品页",
                                )
                            }) {
                                Text("打开原商品页复核参数")
                            }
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
            Text(
                "建议保留 2-3 个平台，方便对比价格与同款结果。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(12.dp))

            val platforms = listOf("taobao" to "淘宝", "jd" to "京东", "pdd" to "拼多多")
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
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
                            text = "手动兜底方式",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "如果自动代理失败，或你想自己判断结果，可直接唤起平台搜索：$searchKeyword",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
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

                            if (!originalProductUrl.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        openExternalUrl(
                                            url = originalProductUrl,
                                            context = context,
                                            errorMessage = "无法打开原商品页",
                                        )
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Text("原商品页")
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            if (agentFeedback != null && state.agentStatus != "running") {
                FeedbackPanel(
                    title = agentFeedback.title,
                    message = agentFeedback.message,
                    tone = agentFeedback.tone,
                    actions = {
                        when (state.agentStatus) {
                            "failed" -> {
                                TextButton(onClick = { viewModel.executeAgent() }) {
                                    Text("重新执行")
                                }
                                TextButton(onClick = { viewModel.goToHelp() }) {
                                    Text("查看帮助")
                                }
                            }

                            "waiting_confirmation" -> {
                                TextButton(onClick = { showConfirmDialog = true }) {
                                    Text("继续自动化")
                                }
                                TextButton(onClick = { viewModel.goToHelp() }) {
                                    Text("查看帮助")
                                }
                            }

                            "completed" -> {
                                TextButton(onClick = { viewModel.resetFlow() }) {
                                    Text("返回首页")
                                }
                                TextButton(onClick = { viewModel.goBack() }) {
                                    Text("回到 AR")
                                }
                            }
                        }
                    },
                )

                Spacer(modifier = Modifier.height(16.dp))
            }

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

                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = agentStatusSupportingText(state.agentStatus),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        if (state.agentCurrentStep != null && state.agentTotalSteps != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = if (state.agentTotalSteps > 0) {
                                    state.agentCurrentStep.toFloat() / state.agentTotalSteps.toFloat()
                                } else {
                                    0f
                                },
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

                        if (state.agentStatus in setOf("running", "waiting_confirmation")) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { viewModel.navigateTo(FlowScreen.Home) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("返回首页，稍后处理")
                                }
                                FilledTonalButton(
                                    onClick = { viewModel.goToHelp() },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("查看帮助")
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Main action
            if (state.agentStatus == "idle" || state.agentStatus == "failed") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = { viewModel.goBack() },
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Text("返回 AR")
                    }
                    Button(
                        onClick = { viewModel.executeAgent() },
                        modifier = Modifier
                            .weight(1f)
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
            }

            if (state.agentStatus == "completed") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = { viewModel.goBack() },
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Text("回到 AR 再确认")
                    }
                    Button(
                        onClick = { viewModel.resetFlow() },
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Icon(Icons.Default.Home, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("返回首页", fontWeight = FontWeight.Bold)
                    }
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

private fun agentStatusSupportingText(status: String): String = when (status) {
    "idle" -> "代理尚未开始；你也可以直接使用上面的手动入口。"
    "running" -> "系统正在多个平台执行同款检索，请保持当前页面。"
    "waiting_confirmation" -> "系统已经停在确认点，只有你明确允许后才会继续。"
    "completed" -> "自动检索已完成。你可以返回首页开始新一轮导购，或回到 AR 再确认效果。"
    "failed" -> "自动检索失败不会影响当前商品信息；你仍可使用手动入口继续。"
    else -> "系统正在处理中。"
}

private fun platformLabel(platform: String): String = when (platform.lowercase()) {
    "taobao" -> "淘宝"
    "jd" -> "京东"
    "pdd" -> "拼多多"
    "google_shopping" -> "Google Shopping"
    else -> platform
}

private fun openExternalUrl(
    url: String,
    context: android.content.Context,
    errorMessage: String,
) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: Exception) {
        Toast.makeText(context, errorMessage, Toast.LENGTH_SHORT).show()
    }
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

