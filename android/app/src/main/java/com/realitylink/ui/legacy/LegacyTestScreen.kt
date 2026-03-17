package com.realitylink.ui.legacy

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import android.widget.ProgressBar
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import com.realitylink.ar.ARViewActivity
import com.realitylink.data.UserSessionStore
import com.realitylink.ui.IntentPerceptionViewModel
import com.realitylink.ui.IntentUiState
import com.realitylink.ui.ReconstructionStepId
import com.realitylink.ui.ReconstructionViewModel
import com.realitylink.ui.StepInfo
import com.realitylink.ui.StepStatus
import com.realitylink.ui.components.StepProgressBar
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale

@Composable
fun LegacyTestScreen(onBack: () -> Unit) {
    var legacyPage by remember { mutableStateOf(LegacyPage.Home) }

    when (legacyPage) {
        LegacyPage.Home -> LegacyHomeScreen(
            onBack = onBack,
            onNavigate = { legacyPage = it },
        )

        LegacyPage.Phase1 -> IntentPerceptionScreen(onBack = { legacyPage = LegacyPage.Home })
        LegacyPage.Phase2 -> ThreeDReconstructionScreen(onBack = { legacyPage = LegacyPage.Home })
        LegacyPage.Phase3 -> ARRenderingScreen(onBack = { legacyPage = LegacyPage.Home })
        LegacyPage.Phase4 -> AgentExecutionScreen(onBack = { legacyPage = LegacyPage.Home })
    }
}

enum class LegacyPage { Home, Phase1, Phase2, Phase3, Phase4 }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LegacyHomeScreen(
    onBack: () -> Unit,
    onNavigate: (LegacyPage) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Legacy 测试入口") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StepProgressBar(currentStep = 1, totalSteps = 1)
            Text("旧版四阶段测试页面", color = MaterialTheme.colorScheme.onSurfaceVariant)

            LegacyEntryCard("Phase 1: 意图感知与检索", "VLM 分析 + 商品检索") { onNavigate(LegacyPage.Phase1) }
            LegacyEntryCard("Phase 2: 瞬时3D重构", "上传图片 + 分步/全流程") { onNavigate(LegacyPage.Phase2) }
            LegacyEntryCard("Phase 3: AR虚实融合", "ARCore 启动与渲染占位") { onNavigate(LegacyPage.Phase3) }
            LegacyEntryCard("Phase 4: 智能购物Agent", "平台选择 + 执行流程占位") { onNavigate(LegacyPage.Phase4) }
        }
    }
}

@Composable
private fun LegacyEntryCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(4.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun NativeLoadingIndicator() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView(factory = { ctx -> ProgressBar(ctx) })
    }
}

@Composable
private fun ImageThumb(
    url: String?,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    val normalizedUrl = (url ?: "").trim()
    if (normalizedUrl.isBlank()) {
        Box(
            modifier = modifier
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text("No\nImg", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    SubcomposeAsyncImage(
        model = normalizedUrl,
        contentDescription = contentDescription,
        modifier = modifier,
        loading = {
            Box(modifier = modifier, contentAlignment = Alignment.Center) {
                AndroidView(factory = { ctx -> ProgressBar(ctx) }, modifier = Modifier.size(20.dp))
            }
        },
        error = {
            Box(
                modifier = modifier
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text("Img\nErr", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        success = { SubcomposeAsyncImageContent() },
    )
}

private fun hasEnglish(text: String): Boolean = Regex("[A-Za-z]").containsMatchIn(text)

private fun zhStyle(style: String): String {
    val raw = style.trim()
    if (raw.isBlank()) return raw
    val lower = raw.lowercase()
    val dict = linkedMapOf(
        "neutral modern" to "中性现代",
        "modern" to "现代",
        "contemporary" to "当代",
        "minimalist" to "极简",
        "nordic" to "北欧",
        "scandinavian" to "斯堪的纳维亚",
        "industrial" to "工业",
        "japandi" to "侘寂北欧",
        "boho" to "波西米亚",
        "classic" to "经典",
        "vintage" to "复古",
        "cozy" to "温馨"
    )
    for ((k, v) in dict) {
        if (lower.contains(k)) return v
    }
    return raw
}

private fun zhOrFallback(text: String, fallback: String): String {
    val raw = text.trim()
    if (raw.isBlank()) return fallback
    return if (hasEnglish(raw)) fallback else raw
}

private fun zhFollowUpQuestion(question: String): String {
    val q = question.trim()
    if (q.isBlank()) return q
    if (!hasEnglish(q)) return q
    val lower = q.lowercase()
    return when {
        lower.contains("replace") || lower.contains("existing sofa") -> "你是想替换现有沙发，还是新增一套沙发？"
        lower.contains("dominant color") || lower.contains("style") -> "你偏好的主色调和风格是什么？"
        lower.contains("size") || lower.contains("dimension") || lower.contains("constraint") -> "你的空间尺寸或摆放限制大概是多少？"
        lower.contains("material") -> "你更倾向哪种材质（如布艺、皮质、科技布）？"
        lower.contains("storage") || lower.contains("reclining") || lower.contains("feature") -> "你需要收纳、可躺靠、可拆洗等功能吗？"
        else -> "你是否可以补充预算、尺寸和风格偏好，以便我给出更精准推荐？"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IntentPerceptionScreen(onBack: () -> Unit) {
    val vm: IntentPerceptionViewModel = viewModel()
    val state by vm.state.collectAsState()
    val searchState by vm.searchState.collectAsState()
    val context = LocalContext.current
    val authToken = remember { UserSessionStore.loadToken(context) }
    var voiceText by remember { mutableStateOf("") }
    var selectedImageUri by remember { mutableStateOf<Uri?>(null) }
    var manualSearchQuery by remember { mutableStateOf("") }
    var showManualSearchResult by remember { mutableStateOf(false) }

    val pickImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
        onResult = { uri -> selectedImageUri = uri },
    )

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
        onResult = { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val data = result.data
                val matches = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                if (!matches.isNullOrEmpty()) {
                    voiceText = matches[0]
                }
            }
        },
    )

    fun startSpeechToText() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "说出你的需求，比如：这里放个落地灯")
        }
        try {
            speechLauncher.launch(intent)
        } catch (_: Exception) {
            voiceText = "该设备不支持语音识别，请直接在文本框输入"
        }
    }

    fun runAnalyze() {
        showManualSearchResult = false
        val voiceBody = (voiceText.ifBlank { "请推荐适合的商品" })
            .toRequestBody("text/plain".toMediaTypeOrNull())

        val imagePart: MultipartBody.Part? = selectedImageUri
            ?.let { uri -> context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }
            ?.takeIf { it.isNotEmpty() }
            ?.let { bytes ->
                val mediaType = "image/*".toMediaTypeOrNull()
                val reqBody = bytes.toRequestBody(mediaType)
                MultipartBody.Part.createFormData("image", "scene.jpg", reqBody)
            }

        vm.analyze(authToken, imagePart, voiceBody)
    }

    fun runManualSearch() {
        showManualSearchResult = true
        vm.searchProductsByText(authToken, manualSearchQuery)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Phase 1: 意图感知与检索") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("VLM环境分析", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "可选上传图片 + 文本/语音(转文字)，服务端会输出5个候选商品与尺寸",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp,
                    )
                    Spacer(modifier = Modifier.height(16.dp))

                    OutlinedButton(
                        onClick = { pickImageLauncher.launch("image/*") },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Photo, null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (selectedImageUri == null) "选择图片" else "已选择图片，重新选择")
                    }

                    if (selectedImageUri != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        AsyncImage(
                            model = selectedImageUri,
                            contentDescription = "scene",
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp),
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedTextField(
                        value = voiceText,
                        onValueChange = { voiceText = it },
                        label = { Text("需求描述(可语音输入)") },
                        placeholder = { Text("例如：这个角落想放一盏北欧风落地灯，高度不要超过160cm") },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (voiceText.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "当前语音转写：$voiceText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { startSpeechToText() },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Mic, null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("语音转文字")
                        }
                        Button(
                            onClick = { runAnalyze() },
                            modifier = Modifier.weight(1f),
                            enabled = selectedImageUri != null || voiceText.isNotBlank(),
                        ) {
                            Icon(Icons.Default.Search, null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("开始分析")
                        }
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("商品检索", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedTextField(
                        value = manualSearchQuery,
                        onValueChange = { manualSearchQuery = it },
                        placeholder = { Text("描述您想要的商品...") },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = { runManualSearch() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Search, null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("检索商品")
                    }
                }
            }

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                if (showManualSearchResult) {
                    when (searchState) {
                        is com.realitylink.ui.ProductSearchUiState.Idle -> Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("请输入关键词并点击检索", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        is com.realitylink.ui.ProductSearchUiState.Loading -> Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            NativeLoadingIndicator()
                        }

                        is com.realitylink.ui.ProductSearchUiState.Error -> Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "失败：${(searchState as com.realitylink.ui.ProductSearchUiState.Error).message}",
                                color = MaterialTheme.colorScheme.error,
                            )
                        }

                        is com.realitylink.ui.ProductSearchUiState.Success -> {
                            val products = (searchState as com.realitylink.ui.ProductSearchUiState.Success).products
                            if (products.isEmpty()) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("没有搜到结果（可以换个关键词）", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            } else {
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    item {
                                        val artifactDir = products.firstOrNull()?.attributes?.get("artifact_dir")?.toString()
                                        if (!artifactDir.isNullOrBlank()) {
                                            Text("输出目录：$artifactDir", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    itemsIndexed(products) { idx, p ->
                                        Card(modifier = Modifier.fillMaxWidth()) {
                                            Row(
                                                modifier = Modifier.padding(12.dp),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                if (p.imageUrl.isNotBlank()) {
                                                    ImageThumb(
                                                        url = p.imageUrl,
                                                        contentDescription = "product",
                                                        modifier = Modifier.size(72.dp),
                                                    )
                                                } else {
                                                    ImageThumb(
                                                        url = null,
                                                        contentDescription = "product",
                                                        modifier = Modifier.size(72.dp),
                                                    )
                                                }

                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text("${idx + 1}. ${p.name}", fontWeight = FontWeight.SemiBold)
                                                    Text("价格：¥${p.price}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    Text("来源：${p.source}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    val attrs = (p.attributes as? Map<*, *>) ?: emptyMap<Any?, Any?>()
                                                    val url = attrs["product_url"]?.toString()
                                                    if (!url.isNullOrBlank()) {
                                                        Text(
                                                            "打开链接",
                                                            fontSize = 12.sp,
                                                            color = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.clickable {
                                                                try {
                                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                                                } catch (_: Exception) {
                                                                }
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    when (state) {
                        is IntentUiState.Idle -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("等待分析", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        is IntentUiState.Loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            NativeLoadingIndicator()
                        }

                        is IntentUiState.Error -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                "失败：${(state as IntentUiState.Error).message}",
                                color = MaterialTheme.colorScheme.error,
                            )
                        }

                        is IntentUiState.Success -> {
                            val data = (state as IntentUiState.Success).data
                            val structured = (data.structuredQuery as? Map<*, *>) ?: emptyMap<Any?, Any?>()
                            val sceneUnderstanding = (structured["scene_understanding"] as? Map<*, *>) ?: emptyMap<Any?, Any?>()
                            val followUpQuestions = (structured["follow_up_questions"] as? List<*>)
                                ?.mapNotNull { it?.toString()?.takeIf(String::isNotBlank) }
                                ?.map { zhFollowUpQuestion(it) }
                                ?: emptyList()
                            val candidatesAny = structured["candidates"]
                            val candidates = (candidatesAny as? List<*>)
                                ?.mapNotNull { it as? Map<*, *> }
                                ?: emptyList()

                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                item {
                                    Text(
                                        "风格：${zhStyle(data.styleDetected)}",
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    val searchQueryRaw = structured["search_query_zh"]?.toString()
                                        ?: structured["search_query"]?.toString().orEmpty()
                                    val reasoningBriefRaw = structured["reasoning_brief"]?.toString().orEmpty()
                                    val sceneSummaryRaw = sceneUnderstanding["scene_summary"]?.toString().orEmpty()
                                    val targetZoneRaw = sceneUnderstanding["target_zone"]?.toString().orEmpty()
                                    val roomTypeRaw = sceneUnderstanding["room_type"]?.toString().orEmpty()
                                    val userGoalRaw = sceneUnderstanding["user_goal"]?.toString().orEmpty()

                                    val searchQuery = zhOrFallback(searchQueryRaw, "沙发 现代风 客厅 适合小户型")
                                    val reasoningBrief = zhOrFallback(reasoningBriefRaw, "已结合你的需求和场景给出候选商品，可继续补充尺寸、材质和预算。")
                                    val sceneSummary = zhOrFallback(sceneSummaryRaw, "用户希望改善客厅坐卧体验，当前建议优先选择舒适、易搭配的沙发。")
                                    val targetZone = zhOrFallback(targetZoneRaw, "客厅主活动区域")
                                    val roomType = zhOrFallback(roomTypeRaw, "客厅")
                                    val userGoal = zhOrFallback(userGoalRaw, "提升舒适度与空间观感")
                                    if (searchQuery.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            "推荐检索词：$searchQuery",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    if (sceneSummary.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text("场景理解：$sceneSummary", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (targetZone.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text("目标区域：$targetZone", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (roomType.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text("房间类型：$roomType", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (userGoal.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text("用户目标：$userGoal", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (reasoningBrief.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text("推荐理由：$reasoningBrief", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (followUpQuestions.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            "建议补充：${followUpQuestions.joinToString("；")}",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    val artifact = structured["artifact"] as? Map<*, *>
                                    val artifactDir = artifact?.get("artifact_dir")?.toString()
                                    if (!artifactDir.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text("输出目录：$artifactDir", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }

                                itemsIndexed(candidates) { idx, c ->
                                    val title = c["title"]?.toString() ?: "候选商品"
                                    val platform = c["platform"]?.toString() ?: ""
                                    val url = c["product_url"]?.toString()
                                    val imageUrl = c["image_url"]?.toString()
                                    val priceAny = c["price_cny"]
                                    val priceText = when (priceAny) {
                                        null -> null
                                        is Number -> priceAny.toDouble().let { if (it > 0) "¥$it" else "¥0" }
                                        else -> priceAny.toString().takeIf { it.isNotBlank() }
                                    }
                                    val dims = c["dimensions"] as? Map<*, *>
                                    val width = dims?.get("width_cm")?.toString()
                                    val height = dims?.get("height_cm")?.toString()
                                    val depth = dims?.get("depth_cm")?.toString()
                                    val dimLine = listOf(
                                        width?.let { "宽${it}cm" },
                                        depth?.let { "深${it}cm" },
                                        height?.let { "高${it}cm" },
                                    ).filterNotNull().joinToString(" ")

                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = !url.isNullOrBlank()) {
                                                try {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                                } catch (_: Exception) {
                                                }
                                            },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            ImageThumb(
                                                url = imageUrl,
                                                contentDescription = "candidate",
                                                modifier = Modifier.size(72.dp),
                                            )

                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("${idx + 1}. $title", fontWeight = FontWeight.SemiBold)
                                                if (platform.isNotBlank()) {
                                                    Text("平台：$platform", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                if (!priceText.isNullOrBlank()) {
                                                    Text("价格：$priceText", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                if (dimLine.isNotBlank()) {
                                                    Text("尺寸：$dimLine", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                } else {
                                                    Text("尺寸：未解析（可后续从商品参数/详情页抽取）", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreeDReconstructionScreen(onBack: () -> Unit) {
    val vm: ReconstructionViewModel = viewModel()
    val state by vm.state.collectAsState()
    val context = LocalContext.current

    val pickImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
        onResult = { uri -> vm.selectImage(uri) },
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Phase 2: 瞬时3D重构") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("1. 上传商品图片 & 真实尺寸", fontWeight = FontWeight.SemiBold)

                    OutlinedButton(
                        onClick = { pickImageLauncher.launch("image/*") },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Add, null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (state.imageUri == null) "选择图片" else "更换图片")
                    }

                    if (state.imageUri != null) {
                        AsyncImage(
                            model = state.imageUri,
                            contentDescription = null,
                            modifier = Modifier
                                .height(150.dp)
                                .fillMaxWidth(),
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = state.width,
                            onValueChange = { vm.updateDimensions(it, state.height, state.length) },
                            label = { Text("宽 (cm)") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = state.height,
                            onValueChange = { vm.updateDimensions(state.width, it, state.length) },
                            label = { Text("高 (cm)") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = state.length,
                            onValueChange = { vm.updateDimensions(state.width, state.height, it) },
                            label = { Text("长 (cm)") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                        )
                    }
                }
            }

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                LazyColumn(modifier = Modifier.padding(12.dp)) {
                    item {
                        state.steps.forEach { step ->
                            ReconstructionStepCard(
                                step = step,
                                isActive = step.id == state.activeStep,
                            )
                        }
                    }
                }
            }

            val isRunning = state.steps.any { it.status == StepStatus.Running }
            Button(
                onClick = {
                    when {
                        state.activeStep == ReconstructionStepId.PickImage && state.imageUri == null -> {
                            pickImageLauncher.launch("image/*")
                        }

                        state.activeStep == ReconstructionStepId.DownloadModel -> {
                            vm.runDownloadModel()
                        }

                        state.activeStep == ReconstructionStepId.OpenAR -> {
                            vm.markOpenARReady()
                            context.startActivity(Intent(context, ARViewActivity::class.java))
                        }

                        state.imageUri != null -> {
                            vm.runFullPipeline(context)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !isRunning,
            ) {
                if (isRunning) {
                    NativeLoadingIndicator()
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("处理中...")
                } else if (state.activeStep == ReconstructionStepId.PickImage && state.imageUri == null) {
                    Icon(Icons.Default.Add, null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("选择图片")
                } else if (state.activeStep == ReconstructionStepId.DownloadModel) {
                    Icon(Icons.Default.KeyboardArrowDown, null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("下载模型")
                } else if (state.activeStep == ReconstructionStepId.OpenAR) {
                    Icon(Icons.Default.PlayArrow, null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("进入 AR View")
                } else {
                    Icon(Icons.Default.Refresh, null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("开始生成 (服务端全流程)")
                }
            }

            if (state.taskId != null) {
                Text(
                    text = "Task ID: ${state.taskId}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
        }
    }
}

@Composable
fun ReconstructionStepCard(step: StepInfo, isActive: Boolean) {
    val borderColor = when {
        isActive -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outline
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.background,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, borderColor, RoundedCornerShape(12.dp))
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusDot(step.status)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(step.title, style = MaterialTheme.typography.titleSmall)
                Text(
                    step.tech,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!step.detail.isNullOrBlank()) {
                    Text(
                        step.detail,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(statusText(step.status), fontSize = 12.sp)
        }
    }
}

@Composable
fun StatusDot(status: StepStatus) {
    val color = when (status) {
        StepStatus.NotStarted -> MaterialTheme.colorScheme.outline
        StepStatus.Running -> MaterialTheme.colorScheme.primary
        StepStatus.Success -> Color(0xFF2E7D32)
        StepStatus.Failed -> MaterialTheme.colorScheme.error
    }
    Box(
        modifier = Modifier
            .size(12.dp)
            .background(color, RoundedCornerShape(6.dp)),
    )
}

private fun statusText(status: StepStatus): String = when (status) {
    StepStatus.NotStarted -> "未开始"
    StepStatus.Running -> "运行中"
    StepStatus.Success -> "完成"
    StepStatus.Failed -> "失败"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ARRenderingScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Phase 3: AR虚实融合") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, "返回")
                    }
                },
            )
        },
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Face,
                    contentDescription = null,
                    modifier = Modifier.size(80.dp),
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                )
                Text(
                    "AR渲染模块",
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    "需要真机支持ARCore + Vulkan",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(modifier = Modifier.height(16.dp))

                Card(modifier = Modifier.padding(horizontal = 32.dp)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("技术要求：", fontWeight = FontWeight.Bold)
                        Text("• ARCore定位与追踪", fontSize = 14.sp)
                        Text("• Vulkan 3DGS渲染", fontSize = 14.sp)
                        Text("• C++ NDK实现", fontSize = 14.sp)
                    }
                }

                Button(
                    onClick = {
                        context.startActivity(Intent(context, ARViewActivity::class.java))
                    },
                    enabled = true,
                ) {
                    Text("启动AR相机")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentExecutionScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Phase 4: 智能购物Agent") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("选择购物平台", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = true,
                            onClick = { },
                            label = { Text("淘宝") },
                        )
                        FilterChip(
                            selected = false,
                            onClick = { },
                            label = { Text("京东") },
                        )
                        FilterChip(
                            selected = false,
                            onClick = { },
                            label = { Text("拼多多") },
                        )
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Agent执行流程", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(12.dp))

                    AgentStepItem("1. 启动目标APP", false)
                    AgentStepItem("2. 视觉定位搜索框", false)
                    AgentStepItem("3. 输入商品名称", false)
                    AgentStepItem("4. 选择商品", false)
                    AgentStepItem("5. 自动下单", false)
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Button(
                onClick = { },
                modifier = Modifier.fillMaxWidth(),
                enabled = false,
            ) {
                Icon(Icons.Default.PlayArrow, null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("启动购物Agent（ADB未连接）")
            }

            Text(
                "需要通过ADB连接Android设备",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun AgentStepItem(text: String, completed: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (completed) Icons.Default.CheckCircle else Icons.Default.Info,
            contentDescription = null,
            tint = if (completed) Color(0xFF4CAF50) else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = text,
            fontSize = 14.sp,
            color = if (completed) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
