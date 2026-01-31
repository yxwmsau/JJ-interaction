package com.realitylink

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import android.content.Intent
import android.widget.ProgressBar
import com.realitylink.ar.ARViewActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import com.realitylink.ui.IntentPerceptionViewModel
import com.realitylink.ui.IntentUiState
import com.realitylink.ui.ReconstructionStepId
import com.realitylink.ui.StepInfo
import com.realitylink.ui.StepStatus
import com.realitylink.ui.ReconstructionViewModel
import com.realitylink.ui.theme.RealityLinkTheme
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale

/**
 * RealityLink - 混合现实导购智能体
 *
 * 主Activity，作为应用入口点
 *
 * 核心功能模块:
 * - Phase 1: 意图感知与多模态检索 (端侧VLM)
 * - Phase 2: 瞬时3D重构 (云端处理)
 * - Phase 3: 虚实融合与渲染 (端侧3DGS)
 * - Phase 4: 代理执行 (AutoGLM)
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Load native libraries for 3DGS rendering (commented out for now)
        try {
            System.loadLibrary("realitylink_native")
        } catch (e: UnsatisfiedLinkError) {
            // Native library not available yet
            println("Native library not loaded: ${e.message}")
        }

        setContent {
            RealityLinkTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    RealityLinkApp()
                }
            }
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
    val u = (url ?: "").trim()
    if (u.isBlank()) {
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
        model = u,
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

@Composable
fun RealityLinkApp() {
    var currentScreen by remember { mutableStateOf(Screen.Home) }

    when (currentScreen) {
        Screen.Home -> HomeScreen(
            onNavigateTo = { screen -> currentScreen = screen }
        )
        Screen.IntentPerception -> IntentPerceptionScreen(
            onBack = { currentScreen = Screen.Home }
        )
        Screen.ThreeDReconstruction -> ThreeDReconstructionScreen(
            onBack = { currentScreen = Screen.Home }
        )
        Screen.ARRendering -> ARRenderingScreen(
            onBack = { currentScreen = Screen.Home }
        )
        Screen.AgentExecution -> AgentExecutionScreen(
            onBack = { currentScreen = Screen.Home }
        )
    }
}

enum class Screen {
    Home, IntentPerception, ThreeDReconstruction, ARRendering, AgentExecution
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onNavigateTo: (Screen) -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { 
                    Column {
                        Text("RealityLink", fontWeight = FontWeight.Bold)
                        Text(
                            "混合现实导购智能体",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                )
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "四大核心功能模块",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(vertical = 8.dp)
            )

            // Phase 1: 意图感知与检索
            FeatureCard(
                title = "Phase 1: 意图感知与检索",
                description = "通过VLM理解用户空间意图，检索商品SKU",
                icon = Icons.Default.Search,
                status = "就绪",
                statusColor = Color(0xFF4CAF50),
                onClick = { onNavigateTo(Screen.IntentPerception) }
            )

            // Phase 2: 3D重构
            FeatureCard(
                title = "Phase 2: 瞬时3D重构",
                description = "背景移除 → 多视角生成 → 3D高斯模型",
                icon = Icons.Default.Create,
                status = "开发中",
                statusColor = Color(0xFFFFA726),
                onClick = { onNavigateTo(Screen.ThreeDReconstruction) }
            )

            // Phase 3: AR渲染
            FeatureCard(
                title = "Phase 3: AR虚实融合",
                description = "ARCore定位 + Vulkan 3DGS渲染",
                icon = Icons.Default.Face,
                status = "待实现",
                statusColor = Color(0xFFEF5350),
                onClick = { onNavigateTo(Screen.ARRendering) }
            )

            // Phase 4: 代理执行
            FeatureCard(
                title = "Phase 4: 智能购物Agent",
                description = "AutoGLM自动化跨APP购买流程",
                icon = Icons.Default.ShoppingCart,
                status = "开发中",
                statusColor = Color(0xFFFFA726),
                onClick = { onNavigateTo(Screen.AgentExecution) }
            )
        }
    }
}

@Composable
fun FeatureCard(
    title: String,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    status: String,
    statusColor: Color,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(120.dp),
        onClick = onClick,
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Icon
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .background(
                        MaterialTheme.colorScheme.primaryContainer,
                        RoundedCornerShape(12.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp)
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            // Content
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    
                    // Status badge
                    Box(
                        modifier = Modifier
                            .background(statusColor.copy(alpha = 0.1f), RoundedCornerShape(4.dp))
                            .border(1.dp, statusColor.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = status,
                            fontSize = 10.sp,
                            color = statusColor,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(8.dp))
                
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp
                )
            }

            Icon(
                imageVector = Icons.Default.KeyboardArrowRight,
                contentDescription = "进入",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IntentPerceptionScreen(onBack: () -> Unit) {
    val vm: IntentPerceptionViewModel = viewModel()
    val state by vm.state.collectAsState()
    val searchState by vm.searchState.collectAsState()
    val context = LocalContext.current
    var voiceText by remember { mutableStateOf("") }
    var selectedImageUri by remember { mutableStateOf<Uri?>(null) }
    var manualSearchQuery by remember { mutableStateOf("") }
    var showManualSearchResult by remember { mutableStateOf(false) }

    val pickImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
        onResult = { uri -> selectedImageUri = uri }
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
        }
    )

    fun startSpeechToText() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "说出你的需求，比如：这里放个落地灯")
        }
        speechLauncher.launch(intent)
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

        vm.analyze(imagePart, voiceBody)
    }

    fun runManualSearch() {
        showManualSearchResult = true
        vm.searchProductsByText(manualSearchQuery)
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Phase 1: 意图感知与检索") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, "返回")
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // VLM分析区域
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("📷 VLM环境分析", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "可选上传图片 + 文本/语音(转文字)，服务端会输出5个候选商品与尺寸",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp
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

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

            // 检索区域
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("🔍 商品检索", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    OutlinedTextField(
                        value = manualSearchQuery,
                        onValueChange = { manualSearchQuery = it },
                        placeholder = { Text("描述您想要的商品...") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    
                    Spacer(modifier = Modifier.height(12.dp))
                    
                    Button(
                        onClick = { runManualSearch() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Search, null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("检索商品")
                    }
                }
            }

            // 结果预览区域
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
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
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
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
                                                                    context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                                                                } catch (_: Exception) {
                                                                }
                                                            }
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
                } else when (state) {
                    is IntentUiState.Idle -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("等待分析", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }

                    is IntentUiState.Loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        NativeLoadingIndicator()
                    }

                    is IntentUiState.Error -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "失败：${(state as IntentUiState.Error).message}",
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    is IntentUiState.Success -> {
                        val data = (state as IntentUiState.Success).data
                        val structured = (data.structuredQuery as? Map<*, *>) ?: emptyMap<Any?, Any?>()
                        val candidatesAny = structured["candidates"]
                        val candidates = (candidatesAny as? List<*>)
                            ?.mapNotNull { it as? Map<*, *> }
                            ?: emptyList()

                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            item {
                                Text(
                                    "风格：${data.styleDetected}",
                                    fontWeight = FontWeight.SemiBold,
                                )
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
                                val w = dims?.get("width_cm")?.toString()
                                val h = dims?.get("height_cm")?.toString()
                                val d = dims?.get("depth_cm")?.toString()
                                val dimLine = listOf(
                                    w?.let { "宽${it}cm" },
                                    d?.let { "深${it}cm" },
                                    h?.let { "高${it}cm" },
                                ).filterNotNull().joinToString(" ")

                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = !url.isNullOrBlank()) {
                                            try {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                                            } catch (_: Exception) {
                                            }
                                        }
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
                                            if (!url.isNullOrBlank()) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    Text(
                                                        "打开链接",
                                                        fontSize = 12.sp,
                                                        color = MaterialTheme.colorScheme.primary,
                                                    )
                                                    // TEST: Manual jump related code
                                                    Text(
                                                        "去建模",
                                                        fontSize = 12.sp,
                                                        color = MaterialTheme.colorScheme.tertiary,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.clickable {
                                                            // For testing: we can't easily download the URL to a Uri here without more logic.
                                                            // So we just jump to Phase 2 and let user pick or paste.
                                                            // In a real app we would download `imageUrl` to a cache file and pass the URI.
                                                            
                                                            // Placeholder toast or navigation
                                                            android.widget.Toast.makeText(context, "请在Phase 2手动选择此图片", android.widget.Toast.LENGTH_SHORT).show()
                                                        } 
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
        onResult = { uri -> vm.selectImage(uri) }
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Phase 2: 瞬时3D重构") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, "返回")
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Inputs: Image + Dimensions
            Card(modifier = Modifier.fillMaxWidth()) {
                 Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                     Text("1. 上传商品图片 & 真实尺寸", fontWeight = FontWeight.SemiBold)
                     
                     OutlinedButton(
                        onClick = { pickImageLauncher.launch("image/*") },
                        modifier = Modifier.fillMaxWidth()
                     ) {
                         Icon(Icons.Default.Add, null)
                         Spacer(modifier = Modifier.width(8.dp))
                         Text(if (state.imageUri == null) "选择图片" else "更换图片")
                     }
                     
                     if (state.imageUri != null) {
                         AsyncImage(
                             model = state.imageUri,
                             contentDescription = null,
                             modifier = Modifier.height(150.dp).fillMaxWidth()
                         )
                     }
                     
                     Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                         OutlinedTextField(
                             value = state.width,
                             onValueChange = { vm.updateDimensions(it, state.height, state.length) },
                             label = { Text("宽 (cm)") },
                             modifier = Modifier.weight(1f),
                             singleLine = true
                         )
                         OutlinedTextField(
                             value = state.height,
                             onValueChange = { vm.updateDimensions(state.width, it, state.length) },
                             label = { Text("高 (cm)") },
                             modifier = Modifier.weight(1f),
                             singleLine = true
                         )
                         OutlinedTextField(
                             value = state.length,
                             onValueChange = { vm.updateDimensions(state.width, state.height, it) },
                             label = { Text("长 (cm)") },
                             modifier = Modifier.weight(1f),
                             singleLine = true
                         )
                     }
                 }
            }

            // Status Stepper
            Card(modifier = Modifier.fillMaxWidth().weight(1f)) {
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

            // Action Buttons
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
                             // Default to start pipeline if we have image but not in the above states
                             vm.runFullPipeline(context)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !isRunning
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
                    modifier = Modifier.align(Alignment.CenterHorizontally)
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
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusDot(step.status)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(step.title, style = MaterialTheme.typography.titleSmall)
                Text(
                    step.tech,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!step.detail.isNullOrBlank()) {
                    Text(
                        step.detail!!,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(statusText(step.status), fontSize = 12.sp)
        }
    }
}

@Composable
private fun StatusDot(status: StepStatus) {
    val color = when (status) {
        StepStatus.NotStarted -> MaterialTheme.colorScheme.outline
        StepStatus.Running -> MaterialTheme.colorScheme.primary
        StepStatus.Success -> Color(0xFF2E7D32)
        StepStatus.Failed -> MaterialTheme.colorScheme.error
    }
    Box(
        modifier = Modifier
            .size(12.dp)
            .background(color, RoundedCornerShape(6.dp))
    )
}

private fun titleOf(step: ReconstructionStepId): String = when (step) {
    ReconstructionStepId.PickImage -> "选择商品图片"
    ReconstructionStepId.RemoveBackground -> "去底"
    ReconstructionStepId.GenerateMultiview -> "一生多"
    ReconstructionStepId.Generate3D -> "建模"
    ReconstructionStepId.DownloadModel -> "下载模型"
    ReconstructionStepId.OpenAR -> "进入 AR"
}

private fun actionLabel(step: ReconstructionStepId): String = when (step) {
    ReconstructionStepId.PickImage -> "选择商品图片（占位）"
    ReconstructionStepId.RemoveBackground -> "执行去底"
    ReconstructionStepId.GenerateMultiview -> "生成多视角"
    ReconstructionStepId.Generate3D -> "生成 3D"
    ReconstructionStepId.DownloadModel -> "下载模型"
    ReconstructionStepId.OpenAR -> "进入 AR"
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
                }
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Face,
                    contentDescription = null,
                    modifier = Modifier.size(80.dp),
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                )
                Text(
                    "AR渲染模块",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    "需要真机支持ARCore + Vulkan",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                    enabled = true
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
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 目标APP选择
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("🎯 选择购物平台", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(12.dp))
                    
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = true,
                            onClick = { },
                            label = { Text("淘宝") }
                        )
                        FilterChip(
                            selected = false,
                            onClick = { },
                            label = { Text("京东") }
                        )
                        FilterChip(
                            selected = false,
                            onClick = { },
                            label = { Text("拼多多") }
                        )
                    }
                }
            }

            // Agent执行流程
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("🤖 Agent执行流程", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(12.dp))
                    
                    AgentStepItem("1. 启动目标APP", false)
                    AgentStepItem("2. 视觉定位搜索框", false)
                    AgentStepItem("3. 输入商品名称", false)
                    AgentStepItem("4. 选择商品", false)
                    AgentStepItem("5. 自动下单", false)
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // 控制按钮
            Button(
                onClick = { /* TODO: 启动Agent */ },
                modifier = Modifier.fillMaxWidth(),
                enabled = false
            ) {
                Icon(Icons.Default.PlayArrow, null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("启动购物Agent（ADB未连接）")
            }

            Text(
                "⚠️ 需要通过ADB连接Android设备",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth()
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
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (completed) Icons.Default.CheckCircle else Icons.Default.Info,
            contentDescription = null,
            tint = if (completed) Color(0xFF4CAF50) else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = text,
            fontSize = 14.sp,
            color = if (completed) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
