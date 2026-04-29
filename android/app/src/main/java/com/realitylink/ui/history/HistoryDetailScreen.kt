package com.realitylink.ui.history

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.realitylink.ui.CandidateProduct
import com.realitylink.ui.FlowState
import com.realitylink.ui.SharedFlowViewModel

private data class HistoryCandidate(
    val title: String,
    val platform: String,
    val imageUrl: String,
    val productUrl: String,
    val priceCny: String,
    val dimensionsText: String,
    val widthCm: Double?,
    val heightCm: Double?,
    val depthCm: Double?,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryDetailScreen(
    state: FlowState,
    viewModel: SharedFlowViewModel,
) {
    val context = LocalContext.current
    val record = state.selectedHistoryRecord
    if (record == null) {
        viewModel.goBack()
        return
    }

    val candidates = extractCandidates(record.rawResult)
    val candidateProducts = remember(candidates) {
        candidates.map {
            CandidateProduct(
                title = it.title,
                platform = it.platform,
                productUrl = it.productUrl,
                imageUrl = it.imageUrl,
                priceCny = it.priceCny.toDoubleOrNull(),
                widthCm = it.widthCm,
                heightCm = it.heightCm,
                depthCm = it.depthCm,
            )
        }
    }

    LaunchedEffect(record.id) {
        viewModel.precheckHistoryCandidates(candidateProducts)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("历史详情") },
                navigationIcon = {
                    IconButton(onClick = { viewModel.goBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Card(modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = when (record.actionType) {
                                "analyze" -> "场景分析"
                                "search" -> "商品检索"
                                else -> record.actionType
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text("查询词：${record.queryText}", style = MaterialTheme.typography.bodyMedium)
                        if (record.summary.isNotBlank()) {
                            Text("摘要：${record.summary}", style = MaterialTheme.typography.bodySmall)
                        }
                        record.rawResult["scene_summary"]?.toString()?.takeIf { it.isNotBlank() }?.let {
                            Text("场景：$it", style = MaterialTheme.typography.bodySmall)
                        }
                        record.rawResult["style_detected"]?.toString()?.takeIf { it.isNotBlank() }?.let {
                            Text("风格：$it", style = MaterialTheme.typography.bodySmall)
                        }
                        Text("时间：${record.createdAt}", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "共 ${candidates.size} 个候选结果",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "预计秒开：表示历史里已经有可复用的 3D 模型；需建模：会重新生成。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (state.historyCacheCheckingKeys.isNotEmpty()) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        TextButton(onClick = { viewModel.precheckHistoryCandidates(candidateProducts) }) {
                            Text("重新检测缓存")
                        }
                    }
                }
            }

            if (candidates.isEmpty()) {
                item {
                    Card(modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("本次记录暂无候选图片", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "提示：这是旧历史，或该次请求未返回候选图。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                item {
                    Text(
                        text = "候选结果（最多5条）",
                        modifier = Modifier.padding(horizontal = 12.dp),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }

                items(candidates) { c ->
                    val hintKey = historyCandidateHintKey(c)
                    val isChecking = state.historyCacheCheckingKeys.contains(hintKey)
                    val cacheHint = state.historyCacheHints[hintKey]
                    val candidateProduct = CandidateProduct(
                        title = c.title,
                        platform = c.platform,
                        productUrl = c.productUrl,
                        imageUrl = c.imageUrl,
                        priceCny = c.priceCny.toDoubleOrNull(),
                        widthCm = c.widthCm,
                        heightCm = c.heightCm,
                        depthCm = c.depthCm,
                    )
                    Card(modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (c.imageUrl.isNotBlank()) {
                                AsyncImage(
                                    model = c.imageUrl,
                                    contentDescription = c.title,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(180.dp),
                                    contentScale = ContentScale.Crop,
                                )
                            }
                            Text(c.title, style = MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("平台：${c.platform}", style = MaterialTheme.typography.bodySmall)
                                if (c.priceCny.isNotBlank()) {
                                    Text("价格：${c.priceCny}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            if (c.dimensionsText.isNotBlank()) {
                                Text("尺寸：${c.dimensionsText}", style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                text = when {
                                    isChecking -> "缓存状态：正在检查是否已有历史模型..."
                                    cacheHint == true -> "缓存状态：预计秒开，可直接复用历史 3D 模型。"
                                    cacheHint == false -> "缓存状态：未命中缓存，将重新执行建模。"
                                    else -> "缓存状态：尚未获取，请稍候。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = when {
                                    cacheHint == true -> MaterialTheme.colorScheme.primary
                                    cacheHint == false -> MaterialTheme.colorScheme.onSurfaceVariant
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            if (c.productUrl.isNotBlank()) {
                                Text(
                                    text = "商品页链接已保存，可直接回到原商品页查看。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilledTonalButton(
                                    onClick = { viewModel.selectProduct(candidateProduct) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    val btnText = when {
                                        isChecking -> "重新3D建模（检测中）"
                                        cacheHint == true -> "重新3D建模（预计秒开）"
                                        cacheHint == false -> "重新3D建模（需建模）"
                                        else -> "重新3D建模"
                                    }
                                    Text(btnText)
                                }
                                if (c.productUrl.isNotBlank()) {
                                    OutlinedButton(
                                        onClick = {
                                            try {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(c.productUrl)))
                                            } catch (_: Exception) {
                                                Toast.makeText(context, "无法打开商品页", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text("打开商品页")
                                    }
                                }
                            }
                        }
                    }
                }
                item { Spacer(modifier = Modifier.height(10.dp)) }
            }
        }
    }
}

private fun historyCandidateHintKey(c: HistoryCandidate): String {
    return listOf(
        c.imageUrl.trim(),
        c.widthCm?.toString().orEmpty(),
        c.heightCm?.toString().orEmpty(),
        c.depthCm?.toString().orEmpty(),
    ).joinToString("|")
}

private fun extractCandidates(raw: Map<String, Any>): List<HistoryCandidate> {
    val list = raw["candidates"] as? List<*> ?: return emptyList()
    return list.mapNotNull { item ->
        val m = item as? Map<*, *> ?: return@mapNotNull null
        val dims = m["dimensions"] as? Map<*, *>
        val w = dims?.get("width_cm")?.toString()?.takeIf { it.isNotBlank() }
        val h = dims?.get("height_cm")?.toString()?.takeIf { it.isNotBlank() }
        val d = dims?.get("depth_cm")?.toString()?.takeIf { it.isNotBlank() }
        val dimText = listOfNotNull(
            w?.let { "W $it cm" },
            h?.let { "H $it cm" },
            d?.let { "D $it cm" },
        ).joinToString(" | ")

        HistoryCandidate(
            title = m["title"]?.toString() ?: "",
            platform = m["platform"]?.toString() ?: "",
            imageUrl = m["image_url"]?.toString() ?: "",
            productUrl = m["product_url"]?.toString() ?: "",
            priceCny = m["price_cny"]?.toString() ?: "",
            dimensionsText = dimText,
            widthCm = w?.toDoubleOrNull(),
            heightCm = h?.toDoubleOrNull(),
            depthCm = d?.toDoubleOrNull(),
        )
    }
}
