package com.v2ray.ang.geodownloader

data class GeoDownloadResult(
    val successCount: Int,
    val failureCount: Int,
    val failedAssets: List<String>,
    val source: String
) {
    val isSuccess: Boolean
        get() = failureCount == 0 && successCount > 0
}

data class GeoDownloaderState(
    val selectedSource: String,
    val lastUpdateAt: Long = 0L,
    val lastStatus: String = STATUS_IDLE,
    val lastError: String? = null,
    val bootstrapCompleted: Boolean = false
) {
    companion object {
        const val STATUS_IDLE = "idle"
        const val STATUS_RUNNING = "running"
        const val STATUS_SUCCESS = "success"
        const val STATUS_FAILED = "failed"
    }
}
