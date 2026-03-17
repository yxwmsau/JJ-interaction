package com.realitylink.data

import com.realitylink.network.*
import okhttp3.MultipartBody
import okhttp3.RequestBody

/**
 * Abstraction for talking to the cloud server.
 *
 * NOTE: The server may not be deployed during UI development, so keep a fake implementation.
 */
interface RealityLinkRepository {
    suspend fun health(): Result<HealthResponse>

    suspend fun analyzeEnvironment(
        token: String?,
        image: MultipartBody.Part?,
        voiceCommand: RequestBody,
    ): Result<EnvironmentAnalysisResponse>

    suspend fun searchProducts(token: String?, request: ProductSearchRequest): Result<ProductSearchResponse>

    suspend fun removeBackground(image: MultipartBody.Part): Result<ByteArray>

    suspend fun reconstructPipeline(
        image: MultipartBody.Part? = null,
        imageUrl: RequestBody? = null,
        width: RequestBody? = null,
        height: RequestBody? = null,
        length: RequestBody? = null
    ): Result<ReconstructionResponse>

    suspend fun checkReconstructionCache(
        imageUrl: RequestBody? = null,
        width: RequestBody? = null,
        height: RequestBody? = null,
        length: RequestBody? = null,
    ): Result<ReconstructionCacheCheckResponse>

    suspend fun transcribeAudio(audioPart: MultipartBody.Part): Result<String>

    suspend fun register(request: RegisterRequest): Result<AuthResponse>

    suspend fun login(request: LoginRequest): Result<AuthResponse>

    suspend fun logout(token: String): Result<Boolean>

    suspend fun getProfile(token: String): Result<UserProfile>

    suspend fun updateProfile(token: String, request: ProfileUpdateRequest): Result<UserProfile>

    suspend fun getHistory(token: String, limit: Int = 50): Result<List<HistoryItem>>

    suspend fun createHistory(token: String, request: HistoryCreateRequest): Result<HistoryItem>
}

class RealRealityLinkRepository(
    private val api: RealityLinkApi,
) : RealityLinkRepository {

    override suspend fun health(): Result<HealthResponse> {
        return runCatching {
            val resp = api.healthCheck()
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("HTTP ${resp.code()}")
            }
            resp.body()!!
        }
    }

    override suspend fun analyzeEnvironment(
        token: String?,
        image: MultipartBody.Part?,
        voiceCommand: RequestBody,
    ): Result<EnvironmentAnalysisResponse> {
        return runCatching {
            val auth = token?.let { "Bearer $it" }
            val resp = api.analyzeEnvironment(auth, image, voiceCommand)
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("HTTP ${resp.code()}")
            }
            resp.body()!!
        }
    }

    override suspend fun searchProducts(token: String?, request: ProductSearchRequest): Result<ProductSearchResponse> {
        return runCatching {
            val auth = token?.let { "Bearer $it" }
            val resp = api.searchProducts(auth, request)
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("HTTP ${resp.code()}")
            }
            resp.body()!!
        }
    }

    override suspend fun removeBackground(image: MultipartBody.Part): Result<ByteArray> {
        return runCatching {
            val resp = api.removeBackground(image)
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("HTTP ${resp.code()}")
            }
            resp.body()!!.bytes()
        }
    }

    override suspend fun reconstructPipeline(
        image: MultipartBody.Part?,
        imageUrl: RequestBody?,
        width: RequestBody?,
        height: RequestBody?,
        length: RequestBody?
    ): Result<ReconstructionResponse> {
        return runCatching {
            val resp = api.reconstructPipeline(image, imageUrl, width, height, length)
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("HTTP ${resp.code()}")
            }
            resp.body()!!
        }
    }

    override suspend fun checkReconstructionCache(
        imageUrl: RequestBody?,
        width: RequestBody?,
        height: RequestBody?,
        length: RequestBody?,
    ): Result<ReconstructionCacheCheckResponse> {
        return runCatching {
            val resp = api.checkReconstructionCache(null, imageUrl, width, height, length)
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("HTTP ${resp.code()}")
            }
            resp.body()!!
        }
    }

    override suspend fun transcribeAudio(audioPart: MultipartBody.Part): Result<String> {
        return runCatching {
            val resp = api.transcribeAudio(audioPart)
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("HTTP ${resp.code()}")
            }
            resp.body()!!.text
        }
    }

    override suspend fun register(request: RegisterRequest): Result<AuthResponse> {
        return runCatching {
            val resp = api.register(request)
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("HTTP ${resp.code()}")
            }
            resp.body()!!
        }
    }

    override suspend fun login(request: LoginRequest): Result<AuthResponse> {
        return runCatching {
            val resp = api.login(request)
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("HTTP ${resp.code()}")
            }
            resp.body()!!
        }
    }

    override suspend fun logout(token: String): Result<Boolean> {
        return runCatching {
            val resp = api.logout("Bearer $token")
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("HTTP ${resp.code()}")
            }
            resp.body()!!.success
        }
    }

    override suspend fun getProfile(token: String): Result<UserProfile> {
        return runCatching {
            val resp = api.getProfile("Bearer $token")
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("HTTP ${resp.code()}")
            }
            resp.body()!!
        }
    }

    override suspend fun updateProfile(token: String, request: ProfileUpdateRequest): Result<UserProfile> {
        return runCatching {
            val resp = api.updateProfile("Bearer $token", request)
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("HTTP ${resp.code()}")
            }
            resp.body()!!
        }
    }

    override suspend fun getHistory(token: String, limit: Int): Result<List<HistoryItem>> {
        return runCatching {
            val resp = api.getHistory("Bearer $token", limit)
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("HTTP ${resp.code()}")
            }
            resp.body()!!.items
        }
    }

    override suspend fun createHistory(token: String, request: HistoryCreateRequest): Result<HistoryItem> {
        return runCatching {
            val resp = api.createHistory("Bearer $token", request)
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("HTTP ${resp.code()}")
            }
            resp.body()!!
        }
    }
}

/**
 * Fake repository for UI development when server isn't available.
 */
class FakeRealityLinkRepository : RealityLinkRepository {
    override suspend fun health(): Result<HealthResponse> {
        return Result.success(HealthResponse(status = "ok", service = "fake", device = "android"))
    }

    override suspend fun analyzeEnvironment(
        token: String?,
        image: MultipartBody.Part?,
        voiceCommand: RequestBody,
    ): Result<EnvironmentAnalysisResponse> {
        return Result.success(
            EnvironmentAnalysisResponse(
                spaceConstraints = mapOf("room" to "living"),
                lightingFeatures = mapOf("light" to "soft"),
                styleDetected = "modern",
                structuredQuery = mapOf(
                    "category" to "sofa",
                    "search_query" to "北欧风 沙发 小户型",
                    "candidates" to listOf(
                        mapOf(
                            "title" to "北欧布艺小沙发 两人位（占位）",
                            "platform" to "taobao",
                            "product_url" to "https://www.taobao.com",
                            "image_url" to null,
                            "price_cny" to null,
                            "dimensions" to mapOf(
                                "width_cm" to 140,
                                "depth_cm" to 80,
                                "height_cm" to 85,
                                "source" to "demo",
                                "confidence" to 0.0,
                            ),
                        ),
                        mapOf(
                            "title" to "现代简约小沙发（占位）",
                            "platform" to "jd",
                            "product_url" to "https://www.jd.com",
                            "image_url" to null,
                            "price_cny" to null,
                            "dimensions" to mapOf(
                                "width_cm" to 160,
                                "depth_cm" to 85,
                                "height_cm" to 90,
                                "source" to "demo",
                                "confidence" to 0.0,
                            ),
                        ),
                    ),
                    "artifact" to mapOf(
                        "artifact_dir" to "outputs/phase1/demo_request",
                        "artifact_files" to mapOf(
                            "scene" to "outputs/phase1/demo_request/scene.jpg",
                            "request" to "outputs/phase1/demo_request/request.json",
                            "recommendations" to "outputs/phase1/demo_request/recommendations.json",
                        ),
                    ),
                ),
            ),
        )
    }

    override suspend fun searchProducts(token: String?, request: ProductSearchRequest): Result<ProductSearchResponse> {
        return Result.success(
            ProductSearchResponse(
                products = emptyList(),
                totalFound = 0,
            ),
        )
    }

    override suspend fun removeBackground(image: MultipartBody.Part): Result<ByteArray> {
        // Return empty bytes; UI can still render placeholder.
        return Result.success(ByteArray(0))
    }

    override suspend fun reconstructPipeline(
        image: MultipartBody.Part?,
        imageUrl: RequestBody?,
        width: RequestBody?,
        height: RequestBody?,
        length: RequestBody?
    ): Result<ReconstructionResponse> {
        return Result.success(
            ReconstructionResponse(
                taskId = "fake_task",
                status = "queued",
                modelUrl = null,
                previewUrl = null,
                processingTimeMs = null,
                cacheHit = false,
            ),
        )
    }

    override suspend fun checkReconstructionCache(
        imageUrl: RequestBody?,
        width: RequestBody?,
        height: RequestBody?,
        length: RequestBody?,
    ): Result<ReconstructionCacheCheckResponse> {
        return Result.success(
            ReconstructionCacheCheckResponse(
                cacheHit = false,
                cacheTaskId = null,
                modelUrl = null,
            ),
        )
    }

    override suspend fun transcribeAudio(audioPart: MultipartBody.Part): Result<String> {
        return Result.success("这是模拟的语音转写结果")
    }

    override suspend fun register(request: RegisterRequest): Result<AuthResponse> {
        return Result.success(
            AuthResponse(
                token = "fake_token",
                expiresAt = "2099-01-01T00:00:00+00:00",
                profile = UserProfile(
                    userId = 1,
                    username = request.username,
                    nickname = request.nickname,
                    preferredStyle = request.preferredStyle,
                    preferredCategory = request.preferredCategory,
                    budgetMin = request.budgetMin,
                    budgetMax = request.budgetMax,
                ),
            ),
        )
    }

    override suspend fun login(request: LoginRequest): Result<AuthResponse> {
        return register(RegisterRequest(request.username, request.password, "体验用户"))
    }

    override suspend fun logout(token: String): Result<Boolean> {
        return Result.success(true)
    }

    override suspend fun getProfile(token: String): Result<UserProfile> {
        return Result.success(
            UserProfile(
                userId = 1,
                username = "demo",
                nickname = "体验用户",
                preferredStyle = "现代简约",
                preferredCategory = "沙发",
                budgetMin = 1500.0,
                budgetMax = 4500.0,
            ),
        )
    }

    override suspend fun updateProfile(token: String, request: ProfileUpdateRequest): Result<UserProfile> {
        return Result.success(
            UserProfile(
                userId = 1,
                username = "demo",
                nickname = request.nickname,
                preferredStyle = request.preferredStyle,
                preferredCategory = request.preferredCategory,
                budgetMin = request.budgetMin,
                budgetMax = request.budgetMax,
            ),
        )
    }

    override suspend fun getHistory(token: String, limit: Int): Result<List<HistoryItem>> {
        return Result.success(
            listOf(
                HistoryItem(
                    id = 1,
                    actionType = "analyze",
                    queryText = "我想要一款适合小客厅的沙发",
                    result = mapOf("search_query" to "小户型 现代 沙发"),
                    createdAt = "2026-03-17T10:00:00+00:00",
                )
            )
        )
    }

    override suspend fun createHistory(token: String, request: HistoryCreateRequest): Result<HistoryItem> {
        return Result.success(
            HistoryItem(
                id = 2,
                actionType = request.actionType,
                queryText = request.queryText,
                result = request.result,
                createdAt = "2026-03-17T10:01:00+00:00",
            )
        )
    }
}
