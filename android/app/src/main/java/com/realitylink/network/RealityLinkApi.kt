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

    // ==================== Phase 1: Retrieval ====================

    /**
     * 分析环境照片并理解用户意图
     */
    @Multipart
    @POST("api/v1/retrieval/analyze")
    suspend fun analyzeEnvironment(
        @Part image: MultipartBody.Part?,
        @Part("voice_command") voiceCommand: RequestBody
    ): Response<EnvironmentAnalysisResponse>

    /**
     * 搜索商品
     */
    @POST("api/v1/retrieval/search")
    suspend fun searchProducts(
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
    val processingTimeMs: Int?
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
