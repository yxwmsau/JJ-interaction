# RealityLink 新前端实现进度

## 已完成的文件

### 主题层（全部完成 ✅）
- `ui/theme/Color.kt` — 已更新，新品牌色：蓝紫渐变系（`RLPrimary = #6C63FF`）+ 完整色板
- `ui/theme/Type.kt` — 已更新，完整字级体系（displayLarge → labelSmall）
- `ui/theme/Theme.kt` — 已更新，LightColorScheme 使用新色板所有 token

### 核心共享 ViewModel（完成 ✅）
- `ui/SharedFlowViewModel.kt` — **核心文件**，包含：
  - `FlowScreen` 枚举（Home / Products / Reconstruction / ARPreview / Checkout / Legacy）
  - `CandidateProduct` 数据类
  - `FlowState` 统一状态（贯穿全部5步）
  - `SharedFlowViewModel`：analyzeScene / searchProducts / selectProduct / startReconstruction / goToARPreview / goToCheckout / executeAgent / confirmPurchase / resetFlow

### 可复用组件（完成 ✅）
- `ui/components/StepProgressBar.kt` — 5步进度条，当前步高亮
- `ui/components/ProductCard.kt` — 商品卡片（图、价格、平台徽章、尺寸）
- `ui/components/LoadingOverlay.kt` — 脉冲动画加载遮罩
- `ui/components/VoiceInputButton.kt` — 麦克风按钮（带录音动画）

### Step 1 — HomeScreen（完成 ✅）
- `ui/home/HomeScreen.kt`
  - 全屏 CameraX 相机预览背景
  - 底部浮层：语音按钮 + 文字输入 + 发送按钮
  - 拍照 → 调用 `/api/v1/retrieval/analyze` → 导航到 Products
  - 右上角 ⚙️ 进入 Legacy 测试界面入口

### Step 2 — ProductListScreen（完成 ✅）
- `ui/products/ProductListScreen.kt`
  - 顶部显示 VLM 识别风格
  - 商品列表（LazyColumn + ProductCard）
  - 可展开搜索栏调用 `/api/v1/retrieval/search`
  - 点击"AR预览"按钮 → selectProduct → 跳转 Reconstruction

### Step 3 — ReconstructionScreen（完成 ✅）
- `ui/reconstruction/ReconstructionScreen.kt`
  - 进入时自动触发 `startReconstruction()`
  - 环形进度条 + 百分比
  - 三步指示器（去背 / 多视角 / 3D建模）
  - 完成后显示"进入 AR 预览"按钮

### Step 4 — ARPreviewScreen（完成 ✅）
- `ui/ar/ARPreviewScreen.kt`
  - 启动 `ARViewActivity`（已有的 ARCore 底层）
  - 底部浮层：商品信息 + "换一个" / "满意，去下单"

### Step 5 — CheckoutScreen（完成 ✅）
- `ui/checkout/CheckoutScreen.kt`
  - 商品摘要卡片（图、价格、尺寸、来源）
  - 平台选择 FilterChip（淘宝/京东/拼多多）
  - 调用 `/api/v1/agent/execute` + 步骤进度显示
  - 购买确认 AlertDialog → `/api/v1/agent/confirm`
  - 完成后"返回首页"

---

## 尚未完成的文件（需在新对话中继续）

### 1. `ui/legacy/LegacyTestScreen.kt` ❌

将原 `MainActivity.kt` 中的四个测试界面迁移到这个单独文件：

- `IntentPerceptionScreen`（Phase 1 测试）
- `ThreeDReconstructionScreen`（Phase 2 测试，含 `ReconstructionStepCard`、`StatusDot`）
- `ARRenderingScreen`（Phase 3 测试）
- `AgentExecutionScreen`（Phase 4 测试，含 `AgentStepItem`）
- 顶部加一个返回旧测试首页的导航

### 2. `util/PermissionHelper.kt` ❌

```kotlin
// 处理相机 + 麦克风权限请求的封装
fun checkAndRequestPermissions(activity: Activity, onGranted: () -> Unit)
```

### 3. `MainActivity.kt` — 需要完全重写 ❌

当前 `MainActivity.kt` 仍是旧版本（四Phase卡片首页）。需要替换为新版：

```kotlin
class MainActivity : ComponentActivity() {
    override fun onCreate(...) {
        // 请求相机 + 麦克风权限
        setContent {
            RealityLinkTheme {
                val viewModel: SharedFlowViewModel = viewModel()
                val state by viewModel.state.collectAsState()

                // 系统返回键处理
                BackHandler(enabled = state.currentScreen != FlowScreen.Home) {
                    viewModel.goBack()
                }

                when (state.currentScreen) {
                    FlowScreen.Home          -> HomeScreen(state, viewModel)
                    FlowScreen.Products      -> ProductListScreen(state, viewModel)
                    FlowScreen.Reconstruction -> ReconstructionScreen(state, viewModel)
                    FlowScreen.ARPreview     -> ARPreviewScreen(state, viewModel)
                    FlowScreen.Checkout      -> CheckoutScreen(state, viewModel)
                    FlowScreen.Legacy        -> LegacyTestScreen(onBack = { viewModel.goBack() })
                }
            }
        }
    }
}
```

### 4. `build.gradle.kts` — 确认依赖 ❌

当前实现用 `when(state.currentScreen)` 手动路由，**不需要** Navigation Compose。
确认以下依赖已存在（绝大部分已有，仅供核查）：

```kotlin
implementation("androidx.activity:activity-compose:1.8.2")          // BackHandler
implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.7.0")
implementation("androidx.camera:camera-core:1.3.1")
implementation("androidx.camera:camera-camera2:1.3.1")
implementation("androidx.camera:camera-lifecycle:1.3.1")
implementation("androidx.camera:camera-view:1.3.1")
```

---

## 注意事项

### LegacyTestScreen 的内容来源

直接从现有 `MainActivity.kt` 中复制以下 Composable 函数（**不要删除原始函数，复制后再整体替换 MainActivity**）：

| 函数 | 大约行号 |
|------|---------|
| `IntentPerceptionScreen` | ~357 |
| `ThreeDReconstructionScreen` | ~735 |
| `ReconstructionStepCard` | ~930 |
| `StatusDot` | ~965 |
| `titleOf` / `actionLabel` / `statusText` | ~985 |
| `ARRenderingScreen` | ~1000 |
| `AgentExecutionScreen` | ~1075 |
| `AgentStepItem` | ~1145 |

`LegacyTestScreen` 的顶层结构参考：

```kotlin
@Composable
fun LegacyTestScreen(onBack: () -> Unit) {
    var legacyPage by remember { mutableStateOf(LegacyPage.Home) }

    when (legacyPage) {
        LegacyPage.Home -> LegacyHomeScreen(
            onBack = onBack,
            onNavigate = { legacyPage = it }
        )
        LegacyPage.Phase1 -> IntentPerceptionScreen(onBack = { legacyPage = LegacyPage.Home })
        LegacyPage.Phase2 -> ThreeDReconstructionScreen(onBack = { legacyPage = LegacyPage.Home })
        LegacyPage.Phase3 -> ARRenderingScreen(onBack = { legacyPage = LegacyPage.Home })
        LegacyPage.Phase4 -> AgentExecutionScreen(onBack = { legacyPage = LegacyPage.Home })
    }
}

enum class LegacyPage { Home, Phase1, Phase2, Phase3, Phase4 }
```

### 其他注意点

1. **相机权限**：`HomeScreen.kt` 使用 CameraX，`MainActivity` 需在 `onCreate` 中先请求 `CAMERA` 和 `RECORD_AUDIO` 权限，未授权时 CameraX 会静默失败。

2. **`SharedFlowViewModel` 中的 `downloadImageBytes`**：使用 OkHttp 同步调用包在 `Dispatchers.IO` 中，需确保导入：
   ```kotlin
   import kotlinx.coroutines.Dispatchers
   import kotlinx.coroutines.withContext
   ```

3. **保留不动的文件**（不需要修改）：
   - `ar/ARViewActivity.kt`
   - `ar/ARGaussianView.kt`
   - `ar/rendering/`
   - `data/AppContainer.kt`
   - `data/RealityLinkRepository.kt`
   - `network/ApiClient.kt`
   - `network/RealityLinkApi.kt`
   - `ui/IntentPerceptionViewModel.kt`（LegacyTestScreen 中依赖）
   - `ui/ReconstructionViewModel.kt`（LegacyTestScreen 中依赖）
