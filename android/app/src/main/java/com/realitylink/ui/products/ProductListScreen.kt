package com.realitylink.ui.products

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.realitylink.ui.FlowState
import com.realitylink.ui.SharedFlowViewModel
import com.realitylink.ui.components.ProductCard
import com.realitylink.ui.components.StepProgressBar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductListScreen(
    state: FlowState,
    viewModel: SharedFlowViewModel,
) {
    var showSearch by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf(state.searchQuery) }
    var showAnalysisDetails by remember { mutableStateOf(false) }
    val hasAnalysisDetails =
        state.sceneSummary.isNotBlank() ||
            state.targetZone.isNotBlank() ||
            state.lightingSummary.isNotBlank() ||
            state.reasoningBrief.isNotBlank() ||
            state.followUpQuestions.isNotEmpty()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("智能推荐") },
                navigationIcon = {
                    IconButton(onClick = { viewModel.goBack() }) {
                        Icon(Icons.Default.ArrowBack, "返回")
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
            if (state.searchError != null) {
                Text(
                    text = state.searchError,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp),
                    fontSize = 13.sp,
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
                        TextButton(onClick = { showSearch = true }) {
                            Text("换个关键词试试")
                        }
                    }
                }
            } else {
                Text(
                    text = "为你找到 ${state.candidates.size} 个商品",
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
