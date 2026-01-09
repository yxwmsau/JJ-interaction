package com.realitylink

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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

        // Load native libraries for 3DGS rendering
        System.loadLibrary("realitylink_native")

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
            onStartAR = { currentScreen = Screen.AR },
            onOpenSearch = { currentScreen = Screen.Search }
        )
        Screen.AR -> ARScreen(
            onBack = { currentScreen = Screen.Home }
        )
        Screen.Search -> SearchScreen(
            onBack = { currentScreen = Screen.Home }
        )
    }
}

enum class Screen {
    Home, AR, Search
}

@Composable
fun HomeScreen(
    onStartAR: () -> Unit,
    onOpenSearch: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "RealityLink",
            style = MaterialTheme.typography.headlineLarge
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "混合现实导购智能体",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(48.dp))

        Button(
            onClick = onStartAR,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp)
        ) {
            Text("开始AR体验")
        }

        Spacer(modifier = Modifier.height(16.dp))

        OutlinedButton(
            onClick = onOpenSearch,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp)
        ) {
            Text("商品搜索")
        }
    }
}

@Composable
fun ARScreen(onBack: () -> Unit) {
    // Placeholder for AR view
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("AR View - Coming Soon")
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = onBack) {
            Text("返回")
        }
    }
}

@Composable
fun SearchScreen(onBack: () -> Unit) {
    // Placeholder for search
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("Search - Coming Soon")
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = onBack) {
            Text("返回")
        }
    }
}
