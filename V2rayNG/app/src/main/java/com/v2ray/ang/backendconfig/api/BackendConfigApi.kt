package com.v2ray.ang.backendconfig.api

interface BackendConfigApi {
    suspend fun fetch(url: String, headers: Map<String, String> = emptyMap()): FetchResult

    data class FetchResult(
        val success: Boolean,
        val body: String? = null,
        val errorMessage: String? = null
    )
}
