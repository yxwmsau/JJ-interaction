package com.realitylink.data

import com.realitylink.network.ApiClient

/**
 * Very small DI container.
 *
 * Switch between [FakeRealityLinkRepository] and [RealRealityLinkRepository]
 * without touching UI code.
 */
object AppContainer {

    /**
     * Flip this to true when the server is available.
     *
     * For now we keep it false so UI can be developed offline.
     */
    private const val USE_REAL_SERVER = false

    val repository: RealityLinkRepository by lazy {
        if (USE_REAL_SERVER) {
            RealRealityLinkRepository(ApiClient.api)
        } else {
            FakeRealityLinkRepository()
        }
    }
}
