package com.realitylink

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.realitylink.ui.theme.RealityLinkTheme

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
                        "使用Qwen2-VL理解场景意图",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = { /* TODO: 启动相机 */ },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Face, null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("启动相机分析")
                    }
                }
            }

            // 检索区域
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("🔍 商品检索", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    OutlinedTextField(
                        value = "",
                        onValueChange = { },
                        placeholder = { Text("描述您想要的商品...") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    
                    Spacer(modifier = Modifier.height(12.dp))
                    
                    Button(
                        onClick = { /* TODO: 检索商品 */ },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Search, null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("检索商品")
                    }
                }
            }

            // 结果预览区域（占位）
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "检索结果将显示在这里",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreeDReconstructionScreen(onBack: () -> Unit) {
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
            // 流程步骤
            ReconstructionStep("1. 背景移除", "BiRefNet", "✅ 已实现")
            ReconstructionStep("2. 深度估计", "Depth Anything V2", "✅ 已实现")
            ReconstructionStep("3. 多视角生成", "Zero123++", "⚠️ 未测试")
            ReconstructionStep("4. 3DGS生成", "LGM", "🔴 待完成")

            Spacer(modifier = Modifier.weight(1f))

            // 操作按钮
            Button(
                onClick = { /* TODO: 选择图片 */ },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Add, null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("选择商品图片")
            }

            OutlinedButton(
                onClick = { /* TODO: 开始重构 */ },
                modifier = Modifier.fillMaxWidth(),
                enabled = false
            ) {
                Icon(Icons.Default.Create, null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("开始3D重构（服务器未启动）")
            }
        }
    }
}

@Composable
fun ReconstructionStep(title: String, tech: String, status: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    tech,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(status, fontSize = 12.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ARRenderingScreen(onBack: () -> Unit) {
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
                    onClick = { /* TODO: 启动AR */ },
                    enabled = false
                ) {
                    Text("启动AR相机（待实现）")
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
