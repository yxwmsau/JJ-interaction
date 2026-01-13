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
        image: MultipartBody.Part,
        voiceCommand: RequestBody,
    ): Result<EnvironmentAnalysisResponse>

    suspend fun searchProducts(request: ProductSearchRequest): Result<ProductSearchResponse>

    suspend fun removeBackground(image: MultipartBody.Part): Result<ByteArray>

    suspend fun reconstructPipeline(image: MultipartBody.Part): Result<ReconstructionResponse>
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
        image: MultipartBody.Part,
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

    override suspend fun reconstructPipeline(image: MultipartBody.Part): Result<ReconstructionResponse> {
        return runCatching {
            val resp = api.reconstructPipeline(image)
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
        image: MultipartBody.Part,
        voiceCommand: RequestBody,
    ): Result<EnvironmentAnalysisResponse> {
        return Result.success(
            EnvironmentAnalysisResponse(
                spaceConstraints = mapOf("room" to "living"),
                lightingFeatures = mapOf("light" to "soft"),
                styleDetected = "modern",
                structuredQuery = mapOf("category" to "sofa"),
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

    override suspend fun reconstructPipeline(image: MultipartBody.Part): Result<ReconstructionResponse> {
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
}
