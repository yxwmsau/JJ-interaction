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
        image: MultipartBody.Part?,
        voiceCommand: RequestBody,
    ): Result<EnvironmentAnalysisResponse>

    suspend fun searchProducts(request: ProductSearchRequest): Result<ProductSearchResponse>

    suspend fun removeBackground(image: MultipartBody.Part): Result<ByteArray>

    suspend fun reconstructPipeline(
        image: MultipartBody.Part? = null,
        imageUrl: RequestBody? = null,
        width: RequestBody? = null,
        height: RequestBody? = null,
        length: RequestBody? = null
    ): Result<ReconstructionResponse>

    suspend fun transcribeAudio(audioPart: MultipartBody.Part): Result<String>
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
        image: MultipartBody.Part?,
        voiceCommand: RequestBody,
    ): Result<EnvironmentAnalysisResponse> {
        return runCatching {
            val resp = api.analyzeEnvironment(image, voiceCommand)
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("HTTP ${resp.code()}")
            }
            resp.body()!!
        }
    }

    override suspend fun searchProducts(request: ProductSearchRequest): Result<ProductSearchResponse> {
        return runCatching {
            val resp = api.searchProducts(request)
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

    override suspend fun transcribeAudio(audioPart: MultipartBody.Part): Result<String> {
        return runCatching {
            val resp = api.transcribeAudio(audioPart)
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("HTTP ${resp.code()}")
            }
            resp.body()!!.text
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

    override suspend fun searchProducts(request: ProductSearchRequest): Result<ProductSearchResponse> {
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
            ),
        )
    }

    override suspend fun transcribeAudio(audioPart: MultipartBody.Part): Result<String> {
        return Result.success("这是模拟的语音转写结果")
    }
}
