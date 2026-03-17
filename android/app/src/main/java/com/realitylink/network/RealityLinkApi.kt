package com.realitylink.network

import com.google.gson.annotations.SerializedName
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.http.*

data class AsrResponse(
    val text: String,
    val success: Boolean = true,
)

/**
 * RealityLink API Service
 * 云端服务接口定义
 */
interface RealityLinkApi {

    // ==================== User Auth/Profile/History ====================

    @POST("api/v1/auth/register")
    suspend fun register(
        @Body request: RegisterRequest
    ): Response<AuthResponse>

    @POST("api/v1/auth/login")
    suspend fun login(
        @Body request: LoginRequest
    ): Response<AuthResponse>

    @POST("api/v1/auth/logout")
    suspend fun logout(
        @Header("Authorization") authorization: String
    ): Response<LogoutResponse>

    @GET("api/v1/auth/me")
    suspend fun getProfile(
        @Header("Authorization") authorization: String
    ): Response<UserProfile>

    @PUT("api/v1/auth/profile")
    suspend fun updateProfile(
        @Header("Authorization") authorization: String,
        @Body request: ProfileUpdateRequest
    ): Response<UserProfile>

    @GET("api/v1/history")
    suspend fun getHistory(
        @Header("Authorization") authorization: String,
        @Query("limit") limit: Int = 50,
    ): Response<HistoryListResponse>

    @POST("api/v1/history")
    suspend fun createHistory(
        @Header("Authorization") authorization: String,
        @Body request: HistoryCreateRequest,
    ): Response<HistoryItem>

    // ==================== Phase 1: Retrieval ====================

    /**
     * 分析环境照片并理解用户意图
     */
    @Multipart
    @POST("api/v1/retrieval/analyze")
    suspend fun analyzeEnvironment(
        @Header("Authorization") authorization: String? = null,
        @Part image: MultipartBody.Part?,
        @Part("voice_command") voiceCommand: RequestBody
    ): Response<EnvironmentAnalysisResponse>

    /**
     * 搜索商品
     */
    @POST("api/v1/retrieval/search")
    suspend fun searchProducts(
        @Header("Authorization") authorization: String? = null,
        @Body request: ProductSearchRequest
    ): Response<ProductSearchResponse>

    // ==================== Phase 2: 3D Reconstruction ====================

    /**
     * 完整3D重构流水线
     * 去背 -> 多视角生成 -> 3DGS生成
     */
    // ==================== ASR: 语音转文字 ====================

    /**
     * 上传音频文件，返回转录文字
     */
    @Multipart
    @POST("api/v1/asr/transcribe")
    suspend fun transcribeAudio(
        @Part audio: MultipartBody.Part
    ): Response<AsrResponse>

    // ==================== Phase 2: 3D Reconstruction ====================

    @Multipart
    @POST("api/v1/reconstruction/pipeline")
    suspend fun reconstructPipeline(
        @Part image: MultipartBody.Part? = null,
        @Part("image_url") imageUrl: RequestBody? = null,
        @Part("width") width: RequestBody? = null,
        @Part("height") height: RequestBody? = null,
        @Part("length") length: RequestBody? = null
    ): Response<ReconstructionResponse>

    @Multipart
    @POST("api/v1/reconstruction/cache-check")
    suspend fun checkReconstructionCache(
        @Part image: MultipartBody.Part? = null,
        @Part("image_url") imageUrl: RequestBody? = null,
        @Part("width") width: RequestBody? = null,
        @Part("height") height: RequestBody? = null,
        @Part("length") length: RequestBody? = null
    ): Response<ReconstructionCacheCheckResponse>

    /**
     * 智能去背
     */
    @Multipart
    @POST("api/v1/reconstruction/remove-background")
    suspend fun removeBackground(
        @Part image: MultipartBody.Part
    ): Response<okhttp3.ResponseBody>

    /**
     * 生成多视角图像
     */
    @Multipart
    @POST("api/v1/reconstruction/generate-multiview")
    suspend fun generateMultiview(
        @Part image: MultipartBody.Part,
        @Query("num_views") numViews: Int = 6
    ): Response<MultiviewResponse>

    /**
     * 生成3D高斯模型
     */
    @Multipart
    @POST("api/v1/reconstruction/generate-3dgs")
    suspend fun generate3DGS(
        @Part image: MultipartBody.Part
    ): Response<ReconstructionResponse>

    /**
     * 获取重构任务状态
     */
    @GET("api/v1/reconstruction/status/{taskId}")
    suspend fun getReconstructionStatus(
        @Path("taskId") taskId: String
    ): Response<PipelineStatusResponse>

    /**
     * 下载3DGS模型
     */
    @GET("api/v1/reconstruction/download/{taskId}")
    @Streaming
    suspend fun downloadModel(
        @Path("taskId") taskId: String,
        @Query("format") format: String = "ply"
    ): Response<okhttp3.ResponseBody>

    // ==================== Phase 4: Agent ====================

    /**
     * 执行购买代理任务
     */
    @POST("api/v1/agent/execute")
    suspend fun executeAgentTask(
        @Body task: AgentTask
    ): Response<AgentResponse>

    /**
     * 获取代理任务状态
     */
    @GET("api/v1/agent/status/{taskId}")
    suspend fun getAgentStatus(
        @Path("taskId") taskId: String
    ): Response<AgentResponse>

    /**
     * 确认购买
     */
    @POST("api/v1/agent/confirm")
    suspend fun confirmPurchase(
        @Body confirmation: PurchaseConfirmation
    ): Response<AgentResponse>

    // ==================== Health ====================

    @GET("api/v1/health")
    suspend fun healthCheck(): Response<HealthResponse>
}

// ==================== Data Classes ====================

data class EnvironmentAnalysisResponse(
    val spaceConstraints: Map<String, Any>,
    val lightingFeatures: Map<String, Any>,
    val styleDetected: String,
    val structuredQuery: Map<String, Any>
)

data class ProductSearchRequest(
    val category: String,
    val style: String? = null,
    val color: List<String>? = null,
    val material: List<String>? = null,
    @SerializedName("max_results")
    val maxResults: Int = 5
)

data class ProductSearchResponse(
    val products: List<ProductItem>,
    @SerializedName("total_found")
    val totalFound: Int
)

data class ProductItem(
    @SerializedName("sku_id")
    val skuId: String,
    val name: String,
    val price: Double,
    @SerializedName("image_url")
    val imageUrl: String,
    val source: String,
    val attributes: Map<String, Any>
)

data class ReconstructionResponse(
    val taskId: String,
    val status: String,
    val modelUrl: String?,
    val previewUrl: String?,
    val processingTimeMs: Int?,
    val cacheHit: Boolean? = null,
)

data class ReconstructionCacheCheckResponse(
    val cacheHit: Boolean,
    val cacheTaskId: String? = null,
    val modelUrl: String? = null,
)

data class MultiviewResponse(
    val status: String,
    val numViews: Int,
    val views: List<ViewInfo>
)

data class ViewInfo(
    val view: String,
    val url: String
)

data class PipelineStatusResponse(
    val taskId: String,
    val stage: String,
    val progress: Float,
    val etaSeconds: Int?
)

data class AgentTask(
    val taskType: String,
    val productName: String,
    val productSku: String? = null,
    val targetApps: List<String> = listOf("taobao", "jd"),
    val attributes: Map<String, Any>? = null
)

data class AgentResponse(
    val taskId: String,
    val status: String,
    val currentStep: Int?,
    val totalSteps: Int?,
    val screenshotUrl: String?,
    val message: String?
)

data class PurchaseConfirmation(
    val taskId: String,
    val confirmed: Boolean,
    val paymentMethod: String? = null
)

data class HealthResponse(
    val status: String,
    val service: String,
    val device: String
)

data class RegisterRequest(
    val username: String,
    val password: String,
    val nickname: String,
    @SerializedName("preferred_style")
    val preferredStyle: String = "",
    @SerializedName("preferred_category")
    val preferredCategory: String = "",
    @SerializedName("budget_min")
    val budgetMin: Double? = null,
    @SerializedName("budget_max")
    val budgetMax: Double? = null,
)

data class LoginRequest(
    val username: String,
    val password: String,
)

data class ProfileUpdateRequest(
    val nickname: String,
    @SerializedName("preferred_style")
    val preferredStyle: String = "",
    @SerializedName("preferred_category")
    val preferredCategory: String = "",
    @SerializedName("budget_min")
    val budgetMin: Double? = null,
    @SerializedName("budget_max")
    val budgetMax: Double? = null,
)

data class UserProfile(
    @SerializedName("user_id")
    val userId: Int,
    val username: String,
    val nickname: String,
    @SerializedName("preferred_style")
    val preferredStyle: String,
    @SerializedName("preferred_category")
    val preferredCategory: String,
    @SerializedName("budget_min")
    val budgetMin: Double?,
    @SerializedName("budget_max")
    val budgetMax: Double?,
)

data class AuthResponse(
    val token: String,
    @SerializedName("expires_at")
    val expiresAt: String,
    val profile: UserProfile,
)

data class LogoutResponse(
    val success: Boolean,
)

data class HistoryCreateRequest(
    @SerializedName("action_type")
    val actionType: String,
    @SerializedName("query_text")
    val queryText: String,
    val result: Map<String, Any> = emptyMap(),
)

data class HistoryItem(
    val id: Int,
    @SerializedName("action_type")
    val actionType: String,
    @SerializedName("query_text")
    val queryText: String,
    val result: Map<String, Any>,
    @SerializedName("created_at")
    val createdAt: String,
)

data class HistoryListResponse(
    val items: List<HistoryItem>,
)
