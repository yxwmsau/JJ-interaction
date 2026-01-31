package com.realitylink.network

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

    // 云端服务地址 - 开发环境
    // private const val BASE_URL = "http://10.0.2.2:8000/"  // Android模拟器访问localhost
    private const val BASE_URL = "http://192.168.1.15:8000/"  // 真机调试时使用实际IP (Current Host IP)

    private val loggingInterceptor = HttpLoggingInterceptor().apply {
        level = HttpLoggingInterceptor.Level.BODY
    }

    private val okHttpClient = OkHttpClient.Builder()
        .addInterceptor(loggingInterceptor)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)  // 3D重构可能需要较长时间
        .writeTimeout(30, TimeUnit.SECONDS)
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
}
