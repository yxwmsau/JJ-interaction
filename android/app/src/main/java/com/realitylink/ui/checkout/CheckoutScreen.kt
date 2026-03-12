package com.realitylink.ui.checkout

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
    val product = state.selectedProduct
    var showConfirmDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("确认下单") },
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
                "选择购物平台",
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
                                Text("确认购买")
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
                    Icon(Icons.Default.ShoppingCart, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (state.agentStatus == "failed") "重新下单" else "一键购买",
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
            title = { Text("确认购买") },
            text = {
                Text(
                    "确定要购买「${product?.title ?: ""}」吗？" +
                            if (product?.priceCny != null) "\n价格: ¥${product.priceCny}" else "",
                )
            },
            confirmButton = {
                Button(onClick = {
                    showConfirmDialog = false
                    viewModel.confirmPurchase()
                }) {
                    Text("确认")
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
