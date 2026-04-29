package com.realitylink.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.realitylink.data.AppContainer
import com.realitylink.data.UserSessionStore
import com.realitylink.network.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

/** Screens in the main user flow. */
enum class FlowScreen {
    Login,
    Home,
    Products,
    Reconstruction,
    ARPreview,
    Checkout,
    Profile,
    History,
    HistoryDetail,
    Help,
    Legacy,
}

/** A product candidate coming from either VLM analysis or manual search. */
data class CandidateProduct(
    val title: String,
    val platform: String,
    val productUrl: String?,
    val imageUrl: String?,
    val priceCny: Double?,
    val widthCm: Double?,
    val heightCm: Double?,
    val depthCm: Double?,
    val skuId: String? = null,
)

data class UserHistoryRecord(
    val id: Int,
    val actionType: String,
    val queryText: String,
    val createdAt: String,
    val summary: String,
    val rawResult: Map<String, Any> = emptyMap(),
)

data class FlowState(
    val currentScreen: FlowScreen = FlowScreen.Login,
    val helpEntryScreen: FlowScreen? = null,

    // User auth
    val isLoggedIn: Boolean = false,
    val authToken: String? = null,
    val userId: Int? = null,
    val username: String = "",
    val nickname: String = "",
    val preferredStyle: String = "",
    val preferredCategory: String = "",
    val budgetMin: Double? = null,
    val budgetMax: Double? = null,
    val authLoading: Boolean = false,
    val authError: String? = null,

    // User history
    val historyRecords: List<UserHistoryRecord> = emptyList(),
    val selectedHistoryRecord: UserHistoryRecord? = null,
    val historyLoading: Boolean = false,
    val historyError: String? = null,
    val historyCacheHints: Map<String, Boolean> = emptyMap(),
    val historyCacheCheckingKeys: Set<String> = emptySet(),

    // Step 1
    val sceneImageBytes: ByteArray? = null,
    val voiceCommand: String = "",
    val styleDetected: String = "",
    val analysisSearchQuery: String = "",
    val reasoningBrief: String = "",
    val sceneSummary: String = "",
    val targetZone: String = "",
    val lightingSummary: String = "",
    val followUpQuestions: List<String> = emptyList(),
    val candidates: List<CandidateProduct> = emptyList(),
    val analyzeLoading: Boolean = false,
    val analyzeError: String? = null,
    val isTranscribing: Boolean = false,

    // Step 2
    val selectedProduct: CandidateProduct? = null,
    val searchQuery: String = "",
    val searchLoading: Boolean = false,
    val searchError: String? = null,

    // Step 3
    val reconstructionStage: String = "idle", // idle / uploading / removing_bg / multiview / generating / done / error
    val reconstructionProgress: Float = 0f,
    val reconstructionTaskId: String? = null,
    val modelLocalPath: String? = null,
    val reconstructionError: String? = null,
    val reconstructionCacheHit: Boolean = false,

    // Step 5
    val selectedPlatforms: List<String> = listOf("taobao"),
    val agentTaskId: String? = null,
    val agentStatus: String = "idle", // idle / running / waiting_confirmation / completed / failed
    val agentCurrentStep: Int? = null,
    val agentTotalSteps: Int? = null,
    val agentMessage: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FlowState) return false
        return currentScreen == other.currentScreen &&
            helpEntryScreen == other.helpEntryScreen &&
            isLoggedIn == other.isLoggedIn &&
            authToken == other.authToken &&
            userId == other.userId &&
            username == other.username &&
            nickname == other.nickname &&
            preferredStyle == other.preferredStyle &&
            preferredCategory == other.preferredCategory &&
            budgetMin == other.budgetMin &&
            budgetMax == other.budgetMax &&
            authLoading == other.authLoading &&
            authError == other.authError &&
            historyRecords == other.historyRecords &&
            selectedHistoryRecord == other.selectedHistoryRecord &&
            historyLoading == other.historyLoading &&
            historyError == other.historyError &&
            historyCacheHints == other.historyCacheHints &&
            historyCacheCheckingKeys == other.historyCacheCheckingKeys &&
                sceneImageBytes.contentEquals(other.sceneImageBytes) &&
                voiceCommand == other.voiceCommand &&
                styleDetected == other.styleDetected &&
            analysisSearchQuery == other.analysisSearchQuery &&
            reasoningBrief == other.reasoningBrief &&
            sceneSummary == other.sceneSummary &&
            targetZone == other.targetZone &&
            lightingSummary == other.lightingSummary &&
            followUpQuestions == other.followUpQuestions &&
                candidates == other.candidates &&
                analyzeLoading == other.analyzeLoading &&
                analyzeError == other.analyzeError &&
                isTranscribing == other.isTranscribing &&
                selectedProduct == other.selectedProduct &&
                searchQuery == other.searchQuery &&
                searchLoading == other.searchLoading &&
                searchError == other.searchError &&
                reconstructionStage == other.reconstructionStage &&
                reconstructionProgress == other.reconstructionProgress &&
                reconstructionTaskId == other.reconstructionTaskId &&
                modelLocalPath == other.modelLocalPath &&
                reconstructionError == other.reconstructionError &&
                reconstructionCacheHit == other.reconstructionCacheHit &&
                selectedPlatforms == other.selectedPlatforms &&
                agentTaskId == other.agentTaskId &&
                agentStatus == other.agentStatus &&
                agentCurrentStep == other.agentCurrentStep &&
                agentTotalSteps == other.agentTotalSteps &&
                agentMessage == other.agentMessage
    }

    override fun hashCode(): Int = currentScreen.hashCode()
}

class SharedFlowViewModel : ViewModel() {

    private val repo = AppContainer.repository
    private var reconstructionProgressJob: Job? = null

    private val _state = MutableStateFlow(FlowState())
    val state: StateFlow<FlowState> = _state.asStateFlow()

    fun initializeSession(context: Context) {
        val token = UserSessionStore.loadToken(context)
        if (token.isNullOrBlank()) {
            _state.value = _state.value.copy(currentScreen = FlowScreen.Login)
            return
        }

        _state.value = _state.value.copy(authLoading = true, authToken = token)
        viewModelScope.launch {
            repo.getProfile(token)
                .onSuccess { profile ->
                    _state.value = _state.value.copy(
                        isLoggedIn = true,
                        authToken = token,
                        userId = profile.userId,
                        username = profile.username,
                        nickname = profile.nickname,
                        preferredStyle = profile.preferredStyle,
                        preferredCategory = profile.preferredCategory,
                        budgetMin = profile.budgetMin,
                        budgetMax = profile.budgetMax,
                        authLoading = false,
                        authError = null,
                        currentScreen = FlowScreen.Home,
                    )
                    loadHistory()
                }
                .onFailure {
                    UserSessionStore.clearToken(context)
                    _state.value = _state.value.copy(
                        isLoggedIn = false,
                        authToken = null,
                        authLoading = false,
                        authError = "登录已失效，请重新登录",
                        currentScreen = FlowScreen.Login,
                    )
                }
        }
    }

    // ── Navigation ──────────────────────────────────────────────

    fun navigateTo(screen: FlowScreen) {
        _state.value = _state.value.copy(
            currentScreen = screen,
            helpEntryScreen = if (screen == FlowScreen.Help) _state.value.currentScreen else null,
        )
    }

    fun goBack() {
        val current = _state.value
        val prev = when (current.currentScreen) {
            FlowScreen.Login -> FlowScreen.Login
            FlowScreen.Products -> FlowScreen.Home
            FlowScreen.Reconstruction -> FlowScreen.Products
            FlowScreen.ARPreview -> FlowScreen.Reconstruction
            FlowScreen.Checkout -> FlowScreen.ARPreview
            FlowScreen.Profile -> FlowScreen.Home
            FlowScreen.History -> FlowScreen.Home
            FlowScreen.HistoryDetail -> FlowScreen.History
            FlowScreen.Help -> current.helpEntryScreen ?: FlowScreen.Home
            FlowScreen.Legacy -> FlowScreen.Home
            FlowScreen.Home -> FlowScreen.Home
        }
        _state.value = current.copy(
            currentScreen = prev,
            helpEntryScreen = if (current.currentScreen == FlowScreen.Help) null else current.helpEntryScreen,
        )
    }

    fun goToLogin() {
        _state.value = _state.value.copy(currentScreen = FlowScreen.Login, authError = null)
    }

    fun goToProfile() {
        _state.value = _state.value.copy(currentScreen = FlowScreen.Profile)
    }

    fun goToHelp() {
        navigateTo(FlowScreen.Help)
    }

    fun goToHistory() {
        _state.value = _state.value.copy(
            currentScreen = FlowScreen.History,
            selectedHistoryRecord = null,
            historyCacheHints = emptyMap(),
            historyCacheCheckingKeys = emptySet(),
        )
        loadHistory()
    }

    fun openHistoryDetail(item: UserHistoryRecord) {
        _state.value = _state.value.copy(
            currentScreen = FlowScreen.HistoryDetail,
            selectedHistoryRecord = item,
            historyCacheHints = emptyMap(),
            historyCacheCheckingKeys = emptySet(),
        )
    }

    fun precheckHistoryCandidates(candidates: List<CandidateProduct>) {
        viewModelScope.launch {
            for (candidate in candidates) {
                val imageUrl = candidate.imageUrl?.trim().orEmpty()
                if (imageUrl.isBlank()) continue

                val key = historyCandidateKey(candidate)
                val s = _state.value
                if (s.historyCacheHints.containsKey(key) || s.historyCacheCheckingKeys.contains(key)) {
                    continue
                }

                _state.value = _state.value.copy(
                    historyCacheCheckingKeys = _state.value.historyCacheCheckingKeys + key,
                )

                try {
                    val imageUrlBody = imageUrl.toRequestBody("text/plain".toMediaTypeOrNull())
                    val wBody = candidate.widthCm?.toString()?.toRequestBody("text/plain".toMediaTypeOrNull())
                    val hBody = candidate.heightCm?.toString()?.toRequestBody("text/plain".toMediaTypeOrNull())
                    val lBody = candidate.depthCm?.toString()?.toRequestBody("text/plain".toMediaTypeOrNull())
                    val result = repo.checkReconstructionCache(imageUrlBody, wBody, hBody, lBody)
                    val hit = result.getOrNull()?.cacheHit == true
                    _state.value = _state.value.copy(
                        historyCacheHints = _state.value.historyCacheHints + (key to hit),
                        historyCacheCheckingKeys = _state.value.historyCacheCheckingKeys - key,
                    )
                } catch (_: Exception) {
                    _state.value = _state.value.copy(
                        historyCacheCheckingKeys = _state.value.historyCacheCheckingKeys - key,
                    )
                }
            }
        }
    }

    // ── Auth/Profile/History ───────────────────────────────────

    fun register(
        context: Context,
        username: String,
        password: String,
        nickname: String,
        preferredStyle: String,
        preferredCategory: String,
        budgetMin: Double?,
        budgetMax: Double?,
    ) {
        _state.value = _state.value.copy(authLoading = true, authError = null)
        viewModelScope.launch {
            repo.register(
                RegisterRequest(
                    username = username.trim(),
                    password = password,
                    nickname = nickname.trim(),
                    preferredStyle = preferredStyle.trim(),
                    preferredCategory = preferredCategory.trim(),
                    budgetMin = budgetMin,
                    budgetMax = budgetMax,
                )
            ).onSuccess { auth ->
                UserSessionStore.saveToken(context, auth.token)
                applyAuthProfile(auth.token, auth.profile)
                _state.value = _state.value.copy(authLoading = false, currentScreen = FlowScreen.Home)
                loadHistory()
            }.onFailure { e ->
                _state.value = _state.value.copy(
                    authLoading = false,
                    authError = mapUserFacingError(e, ErrorAction.Register, "注册失败"),
                )
            }
        }
    }

    fun login(context: Context, username: String, password: String) {
        _state.value = _state.value.copy(authLoading = true, authError = null)
        viewModelScope.launch {
            repo.login(LoginRequest(username.trim(), password))
                .onSuccess { auth ->
                    UserSessionStore.saveToken(context, auth.token)
                    applyAuthProfile(auth.token, auth.profile)
                    _state.value = _state.value.copy(authLoading = false, currentScreen = FlowScreen.Home)
                    loadHistory()
                }
                .onFailure { e ->
                    _state.value = _state.value.copy(
                        authLoading = false,
                        authError = mapUserFacingError(e, ErrorAction.Login, "登录失败"),
                    )
                }
        }
    }

    fun logout(context: Context) {
        val token = _state.value.authToken
        viewModelScope.launch {
            if (!token.isNullOrBlank()) {
                repo.logout(token)
            }
            UserSessionStore.clearToken(context)
            _state.value = FlowState(currentScreen = FlowScreen.Login)
        }
    }

    fun updateProfile(
        nickname: String,
        preferredStyle: String,
        preferredCategory: String,
        budgetMin: Double?,
        budgetMax: Double?,
    ) {
        val token = _state.value.authToken ?: return
        _state.value = _state.value.copy(authLoading = true, authError = null)
        viewModelScope.launch {
            repo.updateProfile(
                token,
                ProfileUpdateRequest(
                    nickname = nickname.trim(),
                    preferredStyle = preferredStyle.trim(),
                    preferredCategory = preferredCategory.trim(),
                    budgetMin = budgetMin,
                    budgetMax = budgetMax,
                )
            ).onSuccess { profile ->
                applyAuthProfile(token, profile)
                _state.value = _state.value.copy(authLoading = false)
            }.onFailure { e ->
                _state.value = _state.value.copy(
                    authLoading = false,
                    authError = mapUserFacingError(e, ErrorAction.UpdateProfile, "资料更新失败"),
                )
            }
        }
    }

    fun loadHistory(limit: Int = 50) {
        val token = _state.value.authToken ?: return
        _state.value = _state.value.copy(historyLoading = true, historyError = null)
        viewModelScope.launch {
            repo.getHistory(token, limit)
                .onSuccess { list ->
                    _state.value = _state.value.copy(
                        historyLoading = false,
                        historyRecords = list.map {
                            UserHistoryRecord(
                                id = it.id,
                                actionType = it.actionType,
                                queryText = it.queryText,
                                createdAt = it.createdAt,
                                summary = it.result["search_query"]?.toString()
                                    ?: it.result["total_found"]?.toString()?.let { count -> "检索到 $count 条结果" }
                                    ?: "",
                                rawResult = it.result,
                            )
                        },
                    )
                }
                .onFailure { e ->
                    _state.value = _state.value.copy(
                        historyLoading = false,
                        historyError = mapUserFacingError(e, ErrorAction.LoadHistory, "历史记录加载失败"),
                    )
                }
        }
    }

    private fun applyAuthProfile(token: String, profile: UserProfile) {
        _state.value = _state.value.copy(
            isLoggedIn = true,
            authToken = token,
            userId = profile.userId,
            username = profile.username,
            nickname = profile.nickname,
            preferredStyle = profile.preferredStyle,
            preferredCategory = profile.preferredCategory,
            budgetMin = profile.budgetMin,
            budgetMax = profile.budgetMax,
            authError = null,
        )
    }

    // ── Step 1: Analyze ─────────────────────────────────────────

    fun updateVoiceCommand(text: String) {
        _state.value = _state.value.copy(voiceCommand = text)
    }

    fun transcribeAudio(audioFile: File) {
        _state.value = _state.value.copy(isTranscribing = true)
        viewModelScope.launch {
            try {
                val bytes = audioFile.readBytes()
                val reqBody = bytes.toRequestBody("audio/mp4".toMediaTypeOrNull())
                val part = MultipartBody.Part.createFormData("audio", audioFile.name, reqBody)
                val result = repo.transcribeAudio(part)
                result.onSuccess { text ->
                    _state.value = _state.value.copy(isTranscribing = false, voiceCommand = text)
                }.onFailure {
                    _state.value = _state.value.copy(isTranscribing = false)
                }
            } catch (_: Exception) {
                _state.value = _state.value.copy(isTranscribing = false)
            } finally {
                audioFile.delete()
            }
        }
    }

    fun analyzeScene(imageBytes: ByteArray?, voiceCommand: String) {
        _state.value = _state.value.copy(
            analyzeLoading = true, analyzeError = null,
            sceneImageBytes = imageBytes, voiceCommand = voiceCommand
        )
        viewModelScope.launch {
            val voiceBody = voiceCommand.ifBlank { "请推荐适合的商品" }
                .toRequestBody("text/plain".toMediaTypeOrNull())
            val imagePart: MultipartBody.Part? = imageBytes?.takeIf { it.isNotEmpty() }?.let {
                val reqBody = it.toRequestBody("image/*".toMediaTypeOrNull())
                MultipartBody.Part.createFormData("image", "scene.jpg", reqBody)
            }
            val result = repo.analyzeEnvironment(_state.value.authToken, imagePart, voiceBody)
            result.onSuccess { resp ->
                val structured = resp.structuredQuery
                val style = resp.styleDetected
                val sceneUnderstanding = structured["scene_understanding"] as? Map<*, *> ?: emptyMap<Any?, Any?>()
                val lighting = sceneUnderstanding["lighting"] as? Map<*, *> ?: emptyMap<Any?, Any?>()
                val followUps = (structured["follow_up_questions"] as? List<*>)
                    ?.mapNotNull { it?.toString()?.takeIf(String::isNotBlank) }
                    ?.map { localizeFollowUpQuestion(it) }
                    ?: emptyList()
                val rawCandidates = (structured["candidates"] as? List<*>)
                    ?.filterIsInstance<Map<*, *>>() ?: emptyList()
                val products = rawCandidates.map { c ->
                    val dims = c["dimensions"] as? Map<*, *>
                    CandidateProduct(
                        title = c["title"]?.toString() ?: "",
                        platform = c["platform"]?.toString() ?: "",
                        productUrl = c["product_url"]?.toString(),
                        imageUrl = c["image_url"]?.toString(),
                        priceCny = (c["price_cny"] as? Number)?.toDouble(),
                        widthCm = (dims?.get("width_cm") as? Number)?.toDouble(),
                        heightCm = (dims?.get("height_cm") as? Number)?.toDouble(),
                        depthCm = (dims?.get("depth_cm") as? Number)?.toDouble(),
                    )
                }
                        _state.value = _state.value.copy(
                            analyzeLoading = false,
                            styleDetected = localizeStyleText(style),
                            analysisSearchQuery = structured["search_query_zh"]?.toString()
                                ?: structured["search_query"]?.toString()
                                ?: "",
                    reasoningBrief = structured["reasoning_brief"]?.toString() ?: "",
                    sceneSummary = sceneUnderstanding["scene_summary"]?.toString()
                        ?: buildSceneSummary(sceneUnderstanding),
                    targetZone = sceneUnderstanding["target_zone"]?.toString() ?: "",
                    lightingSummary = buildLightingSummary(lighting, resp.lightingFeatures),
                    followUpQuestions = followUps,
                    searchQuery = structured["search_query"]?.toString() ?: _state.value.searchQuery,
                    candidates = products,
                    currentScreen = FlowScreen.Products,
                )
            }.onFailure { e ->
                _state.value = _state.value.copy(
                    analyzeLoading = false,
                    analyzeError = mapUserFacingError(e, ErrorAction.Analyze, "分析失败"),
                )
            }
        }
    }

    private fun localizeStyleText(style: String): String {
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

    private fun localizeFollowUpQuestion(question: String): String {
        val q = question.trim()
        if (q.isBlank()) return q
        if (!Regex("[A-Za-z]").containsMatchIn(q)) return q
        val lower = q.lowercase()

        return when {
            lower.contains("replace") || lower.contains("existing sofa") -> "你是想替换现有沙发，还是新增一套沙发？"
            lower.contains("dominant color") || lower.contains("style") || lower.contains("aiming for") -> "你偏好的主色调和风格是什么？"
            lower.contains("size") || lower.contains("dimension") || lower.contains("constraint") -> "你的空间尺寸或摆放限制大概是多少？"
            lower.contains("material") -> "你更倾向哪种材质（如布艺、皮质、科技布）？"
            lower.contains("storage") || lower.contains("reclining") || lower.contains("feature") -> "你需要收纳、可躺靠、可拆洗等功能吗？"
            else -> "你是否可以补充预算、尺寸和风格偏好，以便我给出更精准推荐？"
        }
    }

    // ── Step 2: Search & Select ─────────────────────────────────

    fun updateSearchQuery(q: String) {
        _state.value = _state.value.copy(searchQuery = q)
    }

    fun searchProducts(query: String) {
        _state.value = _state.value.copy(searchLoading = true, searchError = null)
        viewModelScope.launch {
            val req = ProductSearchRequest(category = query, maxResults = 10)
            val result = repo.searchProducts(_state.value.authToken, req)
            result.onSuccess { resp ->
                val products = resp.products.map { p ->
                    val attrs = p.attributes
                    CandidateProduct(
                        title = p.name,
                        platform = p.source,
                        productUrl = attrs["product_url"]?.toString(),
                        imageUrl = p.imageUrl,
                        priceCny = p.price,
                        widthCm = (attrs["width_cm"] as? Number)?.toDouble(),
                        heightCm = (attrs["height_cm"] as? Number)?.toDouble(),
                        depthCm = (attrs["depth_cm"] as? Number)?.toDouble(),
                        skuId = p.skuId,
                    )
                }
                _state.value = _state.value.copy(
                    searchLoading = false,
                    candidates = products,
                )
            }.onFailure { e ->
                _state.value = _state.value.copy(
                    searchLoading = false,
                    searchError = mapUserFacingError(e, ErrorAction.Search, "检索失败"),
                )
            }
        }
    }

    fun selectProduct(product: CandidateProduct) {
        _state.value = _state.value.copy(
            selectedProduct = product,
            currentScreen = FlowScreen.Reconstruction,
            reconstructionStage = "idle",
            reconstructionProgress = 0f,
            reconstructionTaskId = null,
            modelLocalPath = null,
            reconstructionError = null,
            reconstructionCacheHit = false,
        )
    }

    // ── Step 3: 3D Reconstruction ───────────────────────────────

    fun startReconstruction(context: Context) {
        val product = _state.value.selectedProduct ?: return
        val imageUrl = product.imageUrl
        if (imageUrl.isNullOrBlank()) {
            _state.value = _state.value.copy(reconstructionError = "商品无图片，无法重构")
            return
        }
        _state.value = _state.value.copy(
            reconstructionStage = "uploading",
            reconstructionProgress = 0.1f,
            reconstructionError = null,
            reconstructionCacheHit = false,
        )
        viewModelScope.launch {
            reconstructionProgressJob?.cancel()
            reconstructionProgressJob = launchReconstructionProgressTicker()
            try {
                // Pass the image URL to the server; server downloads it directly.
                // This avoids client-side download failures due to CDN blocks.
                val imageUrlBody = imageUrl.toRequestBody("text/plain".toMediaTypeOrNull())
                val wBody = product.widthCm?.toString()?.toRequestBody("text/plain".toMediaTypeOrNull())
                val hBody = product.heightCm?.toString()?.toRequestBody("text/plain".toMediaTypeOrNull())
                val lBody = product.depthCm?.toString()?.toRequestBody("text/plain".toMediaTypeOrNull())

                val result = repo.reconstructPipeline(null, imageUrlBody, wBody, hBody, lBody)
                reconstructionProgressJob?.cancel()
                result.onSuccess { resp ->
                    _state.value = _state.value.copy(
                        reconstructionStage = "done",
                        reconstructionProgress = 1f,
                        reconstructionTaskId = resp.taskId,
                        reconstructionCacheHit = (resp.cacheHit == true || resp.status == "completed_cached"),
                    )
                }.onFailure { e ->
                    _state.value = _state.value.copy(
                        reconstructionStage = "error",
                        reconstructionError = mapUserFacingError(e, ErrorAction.Reconstruction, "重构失败"),
                    )
                }
            } catch (e: Exception) {
                reconstructionProgressJob?.cancel()
                _state.value = _state.value.copy(
                    reconstructionStage = "error",
                    reconstructionError = mapUserFacingError(e, ErrorAction.Reconstruction, "重构失败"),
                )
            }
        }
    }

    private fun launchReconstructionProgressTicker(): Job {
        return viewModelScope.launch {
            _state.value = _state.value.copy(
                reconstructionStage = "removing_bg",
                reconstructionProgress = 0.25f,
            )
            delay(3500)

            if (!isActive || _state.value.reconstructionStage !in setOf("removing_bg", "multiview", "generating")) return@launch
            _state.value = _state.value.copy(
                reconstructionStage = "multiview",
                reconstructionProgress = maxOf(_state.value.reconstructionProgress, 0.58f),
            )
            delay(5000)

            if (!isActive || _state.value.reconstructionStage !in setOf("removing_bg", "multiview", "generating")) return@launch
            _state.value = _state.value.copy(
                reconstructionStage = "generating",
                reconstructionProgress = maxOf(_state.value.reconstructionProgress, 0.82f),
            )

            // Keep subtle progress moving while waiting for the pipeline response.
            while (isActive && _state.value.reconstructionStage == "generating") {
                delay(1200)
                val next = (_state.value.reconstructionProgress + 0.02f).coerceAtMost(0.95f)
                _state.value = _state.value.copy(reconstructionProgress = next)
            }
        }
    }

    fun downloadModel() {
        val taskId = _state.value.reconstructionTaskId ?: return
        _state.value = _state.value.copy(
            reconstructionStage = "downloading",
            reconstructionProgress = 0.9f,
        )
        viewModelScope.launch {
            // In production, download the .ply file to local storage.
            // For now, store the URL reference.
            val downloadUrl = "api/v1/reconstruction/download/$taskId?format=ply"
            _state.value = _state.value.copy(
                reconstructionStage = "done",
                reconstructionProgress = 1f,
                modelLocalPath = downloadUrl,
            )
        }
    }

    fun goToARPreview() {
        _state.value = _state.value.copy(currentScreen = FlowScreen.ARPreview)
    }

    // ── Step 5: Checkout ────────────────────────────────────────

    fun goToCheckout() {
        _state.value = _state.value.copy(
            currentScreen = FlowScreen.Checkout,
            agentStatus = "idle",
            agentTaskId = null,
            agentMessage = null,
        )
    }

    fun togglePlatform(platform: String) {
        val current = _state.value.selectedPlatforms.toMutableList()
        if (current.contains(platform)) {
            if (current.size > 1) current.remove(platform)
        } else {
            current.add(platform)
        }
        _state.value = _state.value.copy(selectedPlatforms = current)
    }

    fun executeAgent() {
        val product = _state.value.selectedProduct ?: return
        _state.value = _state.value.copy(agentStatus = "running", agentMessage = "正在启动以图搜同款代理...")
        viewModelScope.launch {
            val task = AgentTask(
                taskType = "image_search_similar",
                productName = product.title,
                productSku = product.skuId,
                targetApps = _state.value.selectedPlatforms,
                attributes = mapOf(
                    "price" to (product.priceCny ?: 0.0),
                    "platform" to product.platform,
                    "image_url" to (product.imageUrl ?: ""),
                    "width_cm" to (product.widthCm ?: 0.0),
                    "height_cm" to (product.heightCm ?: 0.0),
                    "depth_cm" to (product.depthCm ?: 0.0),
                ),
            )
            try {
                val api = com.realitylink.network.ApiClient.api
                val r = api.executeAgentTask(task)
                val resp = if (r.isSuccessful && r.body() != null) {
                    Result.success(r.body()!!)
                } else {
                    Result.failure(IllegalStateException("HTTP ${r.code()}"))
                }
                resp.onSuccess { ar ->
                    _state.value = _state.value.copy(
                        agentTaskId = ar.taskId,
                        agentStatus = ar.status,
                        agentCurrentStep = ar.currentStep,
                        agentTotalSteps = ar.totalSteps,
                        agentMessage = ar.message ?: "正在执行以图搜同款...",
                    )
                }.onFailure { e ->
                    _state.value = _state.value.copy(
                        agentStatus = "failed",
                        agentMessage = mapUserFacingError(e, ErrorAction.ExecuteAgent, "以图搜同款启动失败"),
                    )
                }
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    agentStatus = "failed",
                    agentMessage = mapUserFacingError(e, ErrorAction.ExecuteAgent, "以图搜同款启动失败"),
                )
            }
        }
    }

    fun confirmPurchase() {
        val taskId = _state.value.agentTaskId ?: return
        _state.value = _state.value.copy(agentStatus = "running", agentMessage = "正在继续自动化检索...")
        viewModelScope.launch {
            try {
                val confirmation = PurchaseConfirmation(taskId = taskId, confirmed = true)
                val r = com.realitylink.network.ApiClient.api.confirmPurchase(confirmation)
                if (r.isSuccessful && r.body() != null) {
                    _state.value = _state.value.copy(
                        agentStatus = "completed",
                        agentMessage = "已完成同款检索并返回候选结果！",
                    )
                } else {
                    _state.value = _state.value.copy(
                        agentStatus = "failed",
                        agentMessage = mapUserFacingError(
                            IllegalStateException("HTTP ${r.code()}"),
                            ErrorAction.ContinueAgent,
                            "继续自动化失败",
                        ),
                    )
                }
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    agentStatus = "failed",
                    agentMessage = mapUserFacingError(e, ErrorAction.ContinueAgent, "继续自动化失败"),
                )
            }
        }
    }

    fun resetFlow() {
        val s = _state.value
        _state.value = FlowState(
            currentScreen = FlowScreen.Home,
            isLoggedIn = s.isLoggedIn,
            authToken = s.authToken,
            userId = s.userId,
            username = s.username,
            nickname = s.nickname,
            preferredStyle = s.preferredStyle,
            preferredCategory = s.preferredCategory,
            budgetMin = s.budgetMin,
            budgetMax = s.budgetMax,
            historyRecords = s.historyRecords,
        )
    }

    // ── Utility ────────────────────────────────────────────────

    private suspend fun downloadImageBytes(url: String): ByteArray? {
        // Route through the server image proxy to avoid direct access to foreign CDNs
        // which may be blocked. The server's /api/v1/retrieval/image?url=... endpoint
        // fetches on behalf of the client.
        val proxyUrl = com.realitylink.network.ApiClient.buildImageProxyUrl(url)
        return try {
            val client = okhttp3.OkHttpClient.Builder()
                .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            val request = okhttp3.Request.Builder().url(proxyUrl).build()
            val response = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                client.newCall(request).execute()
            }
            if (response.isSuccessful) response.body?.bytes() else null
        } catch (_: Exception) {
            null
        }
    }
}

private fun buildSceneSummary(sceneUnderstanding: Map<*, *>): String {
    val roomType = sceneUnderstanding["room_type"]?.toString()?.takeIf { it.isNotBlank() }
    val placementType = sceneUnderstanding["placement_type"]?.toString()?.takeIf { it.isNotBlank() }
    val goal = sceneUnderstanding["user_goal"]?.toString()?.takeIf { it.isNotBlank() }
    val existingObjects = (sceneUnderstanding["existing_objects"] as? List<*>)
        ?.mapNotNull { it?.toString()?.takeIf(String::isNotBlank) }
        ?.take(4)
        ?: emptyList()

    return listOfNotNull(
        roomType?.let { "空间：$it" },
        placementType?.let { "操作类型：$it" },
        goal?.let { "目标：$it" },
        existingObjects.takeIf { it.isNotEmpty() }?.joinToString(prefix = "现有物件：", separator = " / "),
    ).joinToString("  ")
}

private fun buildLightingSummary(
    lighting: Map<*, *>,
    fallback: Map<String, Any>,
): String {
    val brightness = lighting["brightness"]?.toString()?.takeIf { it.isNotBlank() }
        ?: fallback["brightness"]?.toString()?.takeIf { it.isNotBlank() }
    val temperature = lighting["temperature"]?.toString()?.takeIf { it.isNotBlank() }
        ?: fallback["ambient_type"]?.toString()?.takeIf { it.isNotBlank() }
    val issues = (lighting["issues"] as? List<*>)
        ?.mapNotNull { it?.toString()?.takeIf(String::isNotBlank) }
        ?.take(3)
        ?: emptyList()

    return listOfNotNull(
        brightness?.let { "亮度：$it" },
        temperature?.let { "色温：$it" },
        issues.takeIf { it.isNotEmpty() }?.joinToString(prefix = "问题：", separator = " / "),
    ).joinToString("  ")
}

private fun historyCandidateKey(candidate: CandidateProduct): String {
    return listOf(
        candidate.imageUrl?.trim().orEmpty(),
        candidate.widthCm?.toString().orEmpty(),
        candidate.heightCm?.toString().orEmpty(),
        candidate.depthCm?.toString().orEmpty(),
    ).joinToString("|")
}

private enum class ErrorAction(
    val label: String,
    val timeoutMessage: String,
    val serverMessage: String,
) {
    Register("注册", "注册请求超时，请检查网络后重试。", "注册服务暂时不可用，请稍后再试。"),
    Login("登录", "登录请求超时，请检查网络后重试。", "登录服务暂时不可用，请稍后再试。"),
    UpdateProfile("资料更新", "资料更新请求超时，请检查网络后重试。", "资料更新服务暂时不可用，请稍后再试。"),
    LoadHistory("历史记录加载", "历史记录加载超时，请检查网络后重试。", "历史记录服务暂时不可用，请稍后再试。"),
    Analyze("场景分析", "场景分析超时，请检查网络后重试。", "场景分析服务暂时不可用，请稍后再试。"),
    Search("商品检索", "商品检索超时，请检查网络后重试。", "商品检索服务暂时不可用，请稍后再试。"),
    Reconstruction("3D 重构", "3D 重构超时，请稍后再试。", "3D 重构服务暂时不可用，请稍后再试。"),
    ExecuteAgent("自动同款检索", "自动同款检索超时，请稍后再试或改用手动入口。", "自动同款检索服务暂时不可用，请稍后再试或改用手动入口。"),
    ContinueAgent("继续自动化", "继续自动化超时，请稍后再试或改用手动入口。", "继续自动化服务暂时不可用，请稍后再试或改用手动入口。"),
}

private fun mapUserFacingError(
    error: Throwable?,
    action: ErrorAction,
    fallback: String,
): String {
    val raw = error?.message?.trim().orEmpty()
    val lower = raw.lowercase()

    return when {
        error is java.net.SocketTimeoutException || lower.contains("timeout") || lower.contains("timed out") || lower.contains("超时") -> {
            action.timeoutMessage
        }

        error is java.io.IOException ||
            lower.contains("unable to resolve host") ||
            lower.contains("failed to connect") ||
            lower.contains("connection") ||
            lower.contains("network") -> {
            "网络连接异常，暂时无法完成${action.label}，请检查网络后重试。"
        }

        lower.contains("401") -> "登录状态已失效，请重新登录后再试。"
        lower.contains("403") -> "${action.label}权限受限，请稍后再试。"
        lower.contains("404") -> "${action.label}所需服务暂不可用，请稍后再试。"
        lower.contains("429") -> "${action.label}请求过于频繁，请稍后再试。"
        lower.contains("500") || lower.contains("502") || lower.contains("503") || lower.contains("504") || lower.contains("server") -> {
            action.serverMessage
        }

        lower.startsWith("http ") || lower.contains("http ") -> "${action.label}响应异常，请稍后再试。"
        raw.isNotBlank() -> raw
        else -> fallback
    }
}
