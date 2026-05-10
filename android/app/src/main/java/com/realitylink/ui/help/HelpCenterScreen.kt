package com.realitylink.ui.help

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.realitylink.ui.FlowScreen
import com.realitylink.ui.FlowState
import com.realitylink.ui.SharedFlowViewModel

private data class HelpFaq(
    val question: String,
    val answer: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpCenterScreen(
    state: FlowState,
    viewModel: SharedFlowViewModel,
) {
    val reconstructionRunning = state.reconstructionStage in setOf(
        "uploading",
        "removing_bg",
        "multiview",
        "generating",
        "downloading",
    )
    val modelReady = state.reconstructionStage == "done" && state.selectedProduct != null

    val faqs = listOf(
        HelpFaq(
            question = "为什么有时 3D 建模会秒开？",
            answer = "因为同一张商品图和尺寸曾经建模过，系统命中了 Phase3 缓存，直接复用了已有 .ply 模型。",
        ),
        HelpFaq(
            question = "AR 预览打不开怎么办？",
            answer = "先看设备是否支持 ARCore，其次确认相机权限是否开启；如果仍失败，可以跳过 AR，直接进入商品确认。",
        ),
        HelpFaq(
            question = "商品确认页要看什么？",
            answer = "商品确认页会展示当前选中的商品、尺寸、价格和来源。购买前请打开原商品页复核最新价格、库存、尺寸和配送信息。",
        ),
        HelpFaq(
            question = "没有原商品页链接怎么办？",
            answer = "这说明当前候选缺少可跳转链接。建议返回推荐页或历史记录，重新选择带有商品页链接的候选。",
        ),
        HelpFaq(
            question = "历史记录除了查看，还有什么价值？",
            answer = "历史记录不仅是日志，还能复用候选图、商品页链接和 Phase3 缓存，是你最快的二次操作入口。",
        ),
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("帮助中心") },
                navigationIcon = {
                    IconButton(onClick = { viewModel.goBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (reconstructionRunning || modelReady) {
                item {
                    Card(shape = RoundedCornerShape(18.dp)) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "当前有待处理任务",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = when {
                                    reconstructionRunning -> "3D 建模仍在后台进行，你可以回到建模页继续查看。"
                                    else -> "3D 模型已经就绪，建议直接进入 AR 预览做最后确认。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    onClick = {
                                        when {
                                            reconstructionRunning -> viewModel.navigateTo(FlowScreen.Reconstruction)
                                            else -> viewModel.goToARPreview()
                                        }
                                    },
                                ) {
                                    Text(
                                        when {
                                            reconstructionRunning -> "继续查看建模"
                                            else -> "进入 AR 预览"
                                        },
                                    )
                                }
                                TextButton(onClick = { viewModel.navigateTo(FlowScreen.Home) }) {
                                    Text("返回首页")
                                }
                            }
                        }
                    }
                }
            }

            item {
                HelpSectionCard(
                    title = "首次使用建议",
                    icon = Icons.Default.HelpOutline,
                    lines = listOf(
                        "先在首页拍摄目标区域，并补充风格、预算或尺寸需求。",
                        "在推荐页优先选择主图清晰、尺寸信息完整的商品。",
                        "建模完成后，用 AR 重点检查比例、动线和遮挡关系。",
                        "最后进入商品确认页，并打开原商品页复核购买信息。",
                    ),
                )
            }

            item {
                HelpSectionCard(
                    title = "AR 预览前检查",
                    icon = Icons.Default.ViewInAr,
                    lines = listOf(
                        "优先使用支持 ARCore 的真机；模拟器仅适合开发调试。",
                        "确保相机权限已授权，并尽量在光线充足、有纹理的平面上操作。",
                        "如果系统提示需要安装或更新 ARCore，可以继续启动并按提示完成。",
                        "若设备不支持 AR，可直接跳过，进入商品确认页复核商品信息。",
                    ),
                    actionText = if (modelReady) "返回 AR 预览" else null,
                    onAction = if (modelReady) ({ viewModel.goToARPreview() }) else null,
                )
            }

            item {
                HelpSectionCard(
                    title = "为什么有时会秒开",
                    icon = Icons.Default.History,
                    lines = listOf(
                        "系统会根据商品图、尺寸和关键建模参数生成缓存键。",
                        "如果命中 Phase3 缓存，就会直接复用历史模型，而不是重新建模。",
                        "最快的复用途径是历史详情页，它会提前标出是否预计秒开。",
                    ),
                    actionText = "打开历史记录",
                    onAction = { viewModel.goToHistory() },
                )
            }

            item {
                HelpSectionCard(
                    title = "商品确认页会做什么",
                    icon = Icons.Default.OpenInNew,
                    lines = listOf(
                        "展示当前选中的商品、价格、尺寸和来源。",
                        "保留原商品页跳转，方便你到真实商品页面复核。",
                        "应用内信息只做辅助，最终购买信息以原商品页为准。",
                    ),
                    actionText = if (state.selectedProduct != null) "进入商品确认" else null,
                    onAction = if (state.selectedProduct != null) ({ viewModel.navigateTo(FlowScreen.Checkout) }) else null,
                )
            }

            item {
                Card(shape = RoundedCornerShape(18.dp)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "常见问题",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "以下问题覆盖了当前版本最常见的卡点与恢复方式。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            items(faqs) { faq ->
                FaqCard(faq = faq)
            }

            item {
                Card(shape = RoundedCornerShape(18.dp)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "联系与排障",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "当前版本为比赛演示版。若你需要更细的排障信息，可优先查看仓库中的 README 与 AR 排障文档，或联系项目维护者。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        AssistChip(
                            onClick = { viewModel.navigateTo(FlowScreen.Home) },
                            label = { Text("返回首页继续使用") },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HelpSectionCard(
    title: String,
    icon: ImageVector,
    lines: List<String>,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Card(shape = RoundedCornerShape(18.dp)) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            lines.forEach { line ->
                Text(
                    text = "• $line",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!actionText.isNullOrBlank() && onAction != null) {
                FilledTonalButton(onClick = onAction) {
                    Text(actionText)
                }
            }
        }
    }
}

@Composable
private fun FaqCard(faq: HelpFaq) {
    var expanded by rememberSaveable(faq.question) { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(16.dp),
        onClick = { expanded = !expanded },
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = faq.question,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            if (expanded) {
                Text(
                    text = faq.answer,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = "点按展开查看处理建议",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
