package com.realitylink.ui.reconstruction

import androidx.compose.animation.core.*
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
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
import com.realitylink.ui.components.FeedbackTone
import com.realitylink.ui.components.StepProgressBar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReconstructionScreen(
    state: FlowState,
    viewModel: SharedFlowViewModel,
) {
    val context = LocalContext.current
    val product = state.selectedProduct
    val reconstructionRunning = state.reconstructionStage in setOf(
        "uploading",
        "removing_bg",
        "multiview",
        "generating",
        "downloading",
    )

    LaunchedEffect(Unit) {
        if (state.reconstructionStage == "idle" && product != null) {
            viewModel.startReconstruction(context)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("3D 重构") },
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
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            StepProgressBar(
                currentStep = 2,
                modifier = Modifier.padding(vertical = 12.dp),
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Product info card
            if (product != null) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val imgUrl = (product.imageUrl ?: "").trim()
                        Box(
                            modifier = Modifier
                                .size(60.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surface),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (imgUrl.isNotBlank()) {
                                SubcomposeAsyncImage(
                                    model = imgUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                    error = { Text("图", fontSize = 12.sp) },
                                    success = { SubcomposeAsyncImageContent() },
                                )
                            } else {
                                Text("无图", fontSize = 10.sp)
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                product.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                            )
                            if (product.priceCny != null) {
                                Text(
                                    "¥${product.priceCny}",
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                )
                            }
                            val dimSummary = listOfNotNull(
                                product.widthCm?.let { "宽 ${it.toInt()}cm" },
                                product.depthCm?.let { "深 ${it.toInt()}cm" },
                                product.heightCm?.let { "高 ${it.toInt()}cm" },
                            ).joinToString("  ")
                            if (dimSummary.isNotBlank()) {
                                Text(
                                    text = dimSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (product.platform.isNotBlank()) {
                                Text(
                                    text = "来源：${product.platform}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))

            // Pipeline progress visualization
            PipelineProgress(
                stage = state.reconstructionStage,
                progress = state.reconstructionProgress,
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Status message
            Text(
                text = stageMessage(state.reconstructionStage),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(12.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            ) {
                Text(
                    text = stageSupportingMessage(
                        stage = state.reconstructionStage,
                        cacheHit = state.reconstructionCacheHit,
                    ),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }

            if (reconstructionRunning) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = { viewModel.navigateTo(FlowScreen.Home) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("返回首页，后台继续")
                    }
                    FilledTonalButton(
                        onClick = { viewModel.goToHelp() },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("查看帮助")
                    }
                }
            }

            if (state.reconstructionStage == "done" && state.reconstructionCacheHit) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "已复用历史模型（Phase3缓存命中）",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                )
            }

            if (state.reconstructionError != null) {
                Spacer(modifier = Modifier.height(8.dp))
                FeedbackPanel(
                    title = "重构失败",
                    message = state.reconstructionError,
                    tone = FeedbackTone.Error,
                )
                Spacer(modifier = Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.goBack() },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("返回候选")
                    }
                    Button(
                        onClick = { viewModel.startReconstruction(context) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("重试")
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Bottom action
            if (state.reconstructionStage == "done") {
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
                        Text("看其他候选")
                    }
                    Button(
                        onClick = { viewModel.goToARPreview() },
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Icon(Icons.Default.ViewInAr, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("进入 AR 预览", fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun PipelineProgress(stage: String, progress: Float) {
    val steps = listOf(
        "removing_bg" to "去除背景",
        "multiview" to "多视角生成",
        "generating" to "3D 建模",
    )

    val currentIndex = when (stage) {
        "uploading", "removing_bg" -> 0
        "multiview" -> 1
        "generating" -> 2
        "downloading", "done" -> 3
        else -> -1
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Animated progress ring
        val infiniteTransition = rememberInfiniteTransition(label = "ring")
        val ringScale by infiniteTransition.animateFloat(
            initialValue = 1f,
            targetValue = 1.1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1000),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "scale",
        )

        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = progress,
                modifier = Modifier
                    .size(120.dp)
                    .then(
                        if (stage !in listOf("done", "error", "idle"))
                            Modifier.scale(ringScale) else Modifier
                    ),
                strokeWidth = 6.dp,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
            Text(
                text = "${(progress * 100).toInt()}%",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Step indicators
        steps.forEachIndexed { index, (_, label) ->
            val isComplete = index < currentIndex
            val isCurrent = index == currentIndex
            val color = when {
                isComplete -> Color(0xFF2E7D32)
                isCurrent -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.outline
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp, horizontal = 32.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .background(color.copy(alpha = 0.15f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isComplete) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = null,
                            tint = color,
                            modifier = Modifier.size(14.dp),
                        )
                    } else {
                        Text(
                            "${index + 1}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = color,
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = label,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                    color = if (isCurrent || isComplete)
                        MaterialTheme.colorScheme.onBackground
                    else
                        MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.weight(1f))
                if (isComplete) {
                    Text("✓", color = color, fontWeight = FontWeight.Bold)
                } else if (isCurrent) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                }
            }
        }
    }
}

private fun stageMessage(stage: String): String = when (stage) {
    "idle" -> "正在准备建模任务"
    "uploading" -> "正在提交商品信息"
    "removing_bg" -> "正在识别商品主体"
    "multiview" -> "正在补全更多视角"
    "generating" -> "正在生成可预览的 3D 模型"
    "downloading" -> "正在整理模型文件"
    "done" -> "3D 模型已准备完成"
    "error" -> "重构失败"
    else -> "处理中..."
}

private fun stageSupportingMessage(stage: String, cacheHit: Boolean): String = when (stage) {
    "idle" -> "系统会自动拉取商品主图和尺寸数据，准备开始重建。"
    "uploading" -> "正在把商品图和尺寸发送到服务端，这一步通常很快完成。"
    "removing_bg" -> "BiRefNet 正在分离商品主体与背景，能减少后续建模误差。"
    "multiview" -> "Zero123++ 正在推断更多观察角度，方便生成更稳定的 3D 结果。"
    "generating" -> "LGM 正在生成最终模型。通常需要 20~60 秒，命中缓存会更快。"
    "downloading" -> "模型已生成，正在整理为可预览文件。"
    "done" -> if (cacheHit) {
        "这次直接复用了历史 Phase3 缓存，无需再次执行完整建模。下一步可进入 AR 预览确认摆放效果。"
    } else {
        "模型已经就绪。下一步可进入 AR 预览，在真实空间中确认尺寸和位置。"
    }
    "error" -> "你可以直接重试；如果仍失败，建议返回候选列表换一张主图更清晰的商品。"
    else -> "请保持网络稳定，系统会自动继续当前步骤。"
}
