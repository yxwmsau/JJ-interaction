package com.realitylink.network

import android.os.Build
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import com.google.gson.FieldNamingPolicy
import com.google.gson.GsonBuilder
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

/**
 * API客户端单例
 * 管理与云端服务的通信
 */
object ApiClient {

    // 开发环境下自动区分模拟器与真机，避免频繁手动切换地址。
    private const val EMULATOR_BASE_URL = "http://10.0.2.2:38001/"
    private const val USB_REVERSE_BASE_URL = "http://127.0.0.1:38001/"
    private val BASE_URL = if (isProbablyRunningOnEmulator()) EMULATOR_BASE_URL else USB_REVERSE_BASE_URL

    private val loggingInterceptor = HttpLoggingInterceptor().apply {
        level = HttpLoggingInterceptor.Level.BODY
    }

    // 建模三步（去底/多视角/3D生成）可能耗时较长，前端等待上限统一放宽到 30 分钟。
    private const val RECONSTRUCTION_TIMEOUT_MINUTES = 30L

    private val okHttpClient = OkHttpClient.Builder()
        .addInterceptor(loggingInterceptor)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(RECONSTRUCTION_TIMEOUT_MINUTES, TimeUnit.MINUTES)
        .writeTimeout(RECONSTRUCTION_TIMEOUT_MINUTES, TimeUnit.MINUTES)
        .callTimeout(RECONSTRUCTION_TIMEOUT_MINUTES, TimeUnit.MINUTES)
        .build()

    private val gson = GsonBuilder()
        .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
        .create()

    private val retrofit = Retrofit.Builder()
        .baseUrl(BASE_URL)
        .client(okHttpClient)
        .addConverterFactory(GsonConverterFactory.create(gson))
        .build()

    val api: RealityLinkApi = retrofit.create(RealityLinkApi::class.java)

    /**
     * 更新服务器地址
     * 用于切换开发/生产环境
     */
    fun updateBaseUrl(newBaseUrl: String): RealityLinkApi {
        val newRetrofit = Retrofit.Builder()
            .baseUrl(newBaseUrl)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
        return newRetrofit.create(RealityLinkApi::class.java)
    }

    /**
     * 通过服务器图片代理下载图片，绕过国内对 Amazon CDN 等外网的封锁。
     * 对应后端接口: GET /api/v1/retrieval/image?url=<encoded>
     * 若 URL 已经是本服务器的代理链接，则直接返回，避免双重代理。
     */
    fun buildImageProxyUrl(originalUrl: String): String {
        if (originalUrl.startsWith(BASE_URL) || originalUrl.contains("/api/v1/retrieval/image")) {
            return originalUrl  // already a proxy URL, use as-is
        }
        val encoded = java.net.URLEncoder.encode(originalUrl, "UTF-8")
        return "${BASE_URL}api/v1/retrieval/image?url=$encoded"
    }

    private fun isProbablyRunningOnEmulator(): Boolean {
        val fingerprint = Build.FINGERPRINT.lowercase()
        val model = Build.MODEL.lowercase()
        val brand = Build.BRAND.lowercase()
        val device = Build.DEVICE.lowercase()
        val product = Build.PRODUCT.lowercase()

        return fingerprint.startsWith("generic") ||
            fingerprint.contains("emulator") ||
            model.contains("emulator") ||
            model.contains("android sdk built for") ||
            (brand.startsWith("generic") && device.startsWith("generic")) ||
            product.contains("sdk") ||
            product.contains("emulator") ||
            product.contains("simulator")
    }
}
