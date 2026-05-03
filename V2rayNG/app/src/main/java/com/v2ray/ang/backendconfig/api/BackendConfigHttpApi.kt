package com.v2ray.ang.backendconfig.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

class BackendConfigHttpApi(
    private val client: OkHttpClient = OkHttpClient()
) : BackendConfigApi {
    override suspend fun fetch(url: String, headers: Map<String, String>): BackendConfigApi.FetchResult {
        return withContext(Dispatchers.IO) {
            try {
                val requestBuilder = Request.Builder().url(url)
                headers.forEach { (key, value) -> requestBuilder.addHeader(key, value) }
                client.newCall(requestBuilder.build()).execute().use { response ->
                    val body = response.body?.string()
                    if (!response.isSuccessful || body.isNullOrBlank()) {
                        BackendConfigApi.FetchResult(
                            success = false,
                            errorMessage = "HTTP ${response.code}"
                        )
                    } else {
                        BackendConfigApi.FetchResult(success = true, body = body)
                    }
                }
            } catch (t: Throwable) {
                BackendConfigApi.FetchResult(success = false, errorMessage = t.message)
            }
        }
    }
}
