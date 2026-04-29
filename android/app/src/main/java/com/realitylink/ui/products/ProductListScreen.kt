package com.realitylink.ui.products

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.realitylink.ui.components.FeedbackPanel
import com.realitylink.ui.FlowState
import com.realitylink.ui.SharedFlowViewModel
import com.realitylink.ui.components.ProductCard
import com.realitylink.ui.components.resolveSearchFeedback
import com.realitylink.ui.components.StepProgressBar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductListScreen(
    state: FlowState,
    viewModel: SharedFlowViewModel,
) {
    var showSearch by remember { mutableStateOf(false) }
    var searchText by remember(state.searchQuery) { mutableStateOf(state.searchQuery) }
    var showAnalysisDetails by remember { mutableStateOf(false) }
    val hasAnalysisDetails =
        state.sceneSummary.isNotBlank() ||
            state.targetZone.isNotBlank() ||
            state.lightingSummary.isNotBlank() ||
            state.reasoningBrief.isNotBlank() ||
            state.followUpQuestions.isNotEmpty()
    val recommendedQuery = state.analysisSearchQuery.takeIf { it.isNotBlank() }
    val retryQuery = searchText.ifBlank { recommendedQuery ?: state.searchQuery }
    val searchFeedback = state.searchError?.let(::resolveSearchFeedback)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("智能推荐") },
                navigationIcon = {
                    IconButton(onClick = { viewModel.goBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { showSearch = !showSearch }) {
                        Icon(
                            if (showSearch) Icons.Default.Close else Icons.Default.Search,
                            "搜索",
                        )
                    }
                },
            )
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
        ) {
            // Step progress
            StepProgressBar(
                currentStep = 1,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )

            Surface(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "下一步：先选商品，再自动进入 3D 建模",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "如果结果不理想，不需要重新拍摄，直接修改检索词即可继续筛选。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (recommendedQuery != null) {
                        AssistChip(
                            onClick = {
                                searchText = recommendedQuery
                                viewModel.updateSearchQuery(recommendedQuery)
                                showSearch = true
                            },
                            label = { Text("使用推荐词：$recommendedQuery") },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Style badge
            if (state.styleDetected.isNotBlank()) {
                Surface(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Default.Palette,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "检测到风格: ${state.styleDetected}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            AnimatedVisibility(visible = state.searchLoading) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                )
            }

            if (state.searchLoading) {
                Spacer(modifier = Modifier.height(8.dp))
            }

            if (
                state.voiceCommand.isNotBlank() ||
                state.analysisSearchQuery.isNotBlank() ||
                state.sceneSummary.isNotBlank() ||
                state.reasoningBrief.isNotBlank() ||
                state.followUpQuestions.isNotEmpty()
            ) {
                Surface(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (state.voiceCommand.isNotBlank()) {
                            Text(
                                text = "语音转写/需求：${state.voiceCommand}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        if (state.analysisSearchQuery.isNotBlank()) {
                            Text(
                                text = "推荐检索词：${state.analysisSearchQuery}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (hasAnalysisDetails) {
                            TextButton(
                                onClick = { showAnalysisDetails = !showAnalysisDetails },
                                modifier = Modifier.align(Alignment.End),
                            ) {
                                Text(if (showAnalysisDetails) "收起详情" else "展开详情")
                            }

                            AnimatedVisibility(visible = showAnalysisDetails) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (state.sceneSummary.isNotBlank()) {
                                        Text(
                                            text = "场景理解：${state.sceneSummary}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (state.targetZone.isNotBlank()) {
                                        Text(
                                            text = "目标区域：${state.targetZone}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (state.lightingSummary.isNotBlank()) {
                                        Text(
                                            text = "光照判断：${state.lightingSummary}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (state.reasoningBrief.isNotBlank()) {
                                        Text(
                                            text = "推荐理由：${state.reasoningBrief}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (state.followUpQuestions.isNotEmpty()) {
                                        Text(
                                            text = "建议补充：${state.followUpQuestions.joinToString("；")}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            // Search bar (expandable)
            AnimatedVisibility(visible = showSearch) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = searchText,
                        onValueChange = {
                            searchText = it
                            viewModel.updateSearchQuery(it)
                        },
                        placeholder = { Text("修改关键词重新搜索...") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { viewModel.searchProducts(searchText) },
                        enabled = searchText.isNotBlank() && !state.searchLoading,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        if (state.searchLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Text("搜索")
                        }
                    }
                }
            }

            // Error
            if (searchFeedback != null) {
                FeedbackPanel(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .fillMaxWidth(),
                    title = searchFeedback.title,
                    message = searchFeedback.message,
                    tone = searchFeedback.tone,
                    actions = {
                        TextButton(
                            onClick = {
                                if (retryQuery.isNotBlank()) {
                                    viewModel.searchProducts(retryQuery)
                                }
                            },
                        ) {
                            Text("按当前词重试")
                        }
                        TextButton(onClick = { showSearch = true }) {
                            Text("修改关键词")
                        }
                    },
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Product list
            if (state.candidates.isEmpty() && !state.searchLoading && !state.analyzeLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.SearchOff,
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            "没有找到匹配的商品",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "你可以直接沿用推荐词，或者手动修改关键词继续检索。",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        if (recommendedQuery != null) {
                            Button(
                                onClick = {
                                    searchText = recommendedQuery
                                    viewModel.updateSearchQuery(recommendedQuery)
                                    viewModel.searchProducts(recommendedQuery)
                                },
                            ) {
                                Text("用推荐词重试")
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        TextButton(onClick = { showSearch = true }) {
                            Text("修改关键词")
                        }
                    }
                }
            } else {
                Text(
                    text = "为你找到 ${state.candidates.size} 个商品，任选一项即可进入 3D 建模",
                    modifier = Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(state.candidates) { _, product ->
                        ProductCard(
                            product = product,
                            onClick = { viewModel.selectProduct(product) },
                            actionSlot = {
                                FilledTonalButton(
                                    onClick = { viewModel.selectProduct(product) },
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Icon(
                                        Icons.Default.ViewInAr,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("AR预览", fontSize = 12.sp)
                                }
                            },
                        )
                    }
                    item { Spacer(modifier = Modifier.height(16.dp)) }
                }
            }
        }
    }
}
