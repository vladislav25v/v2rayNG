package com.v2ray.ang.geodownloader

import android.content.Context
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.AssetUrlItem
import com.v2ray.ang.extension.concatUrl
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import java.io.File

class GeoDownloaderRepository(
    private val stateStore: GeoDownloaderStateStore = GeoDownloaderStateStore()
) {
    fun getDefaultSource(): String = DEFAULT_SOURCE

    fun getSelectedSource(): String {
        return MmkvManager.decodeSettingsString(AppConfig.PREF_GEO_FILES_SOURCES)
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_SOURCE
    }

    fun ensureDefaultSourceSelected(): String {
        val current = MmkvManager.decodeSettingsString(AppConfig.PREF_GEO_FILES_SOURCES)
        if (current.isNullOrBlank()) {
            MmkvManager.encodeSettings(AppConfig.PREF_GEO_FILES_SOURCES, DEFAULT_SOURCE)
            stateStore.saveState(GeoDownloaderState(selectedSource = DEFAULT_SOURCE))
            return DEFAULT_SOURCE
        }
        stateStore.update(current) { it.copy(selectedSource = current) }
        return current
    }

    fun markBootstrapPending() {
        val source = getSelectedSource()
        stateStore.update(source) {
            it.copy(
                selectedSource = source,
                bootstrapCompleted = false
            )
        }
    }

    fun getState(): GeoDownloaderState {
        return stateStore.getState(getSelectedSource()).copy(selectedSource = getSelectedSource())
    }

    fun downloadNow(context: Context, source: String = getSelectedSource()): GeoDownloadResult {
        val selectedSource = source.ifBlank { DEFAULT_SOURCE }
        val extDir = File(Utils.userAssetPath(context))
        if (!extDir.exists()) {
            extDir.mkdirs()
        }
        val assets = buildRequiredGeoAssets(selectedSource)
        stateStore.update(selectedSource) {
            it.copy(
                selectedSource = selectedSource,
                lastStatus = GeoDownloaderState.STATUS_RUNNING,
                lastError = null
            )
        }

        val proxyUsername = SettingsManager.getSocksUsername()
        val proxyPassword = SettingsManager.getSocksPassword()
        val httpPort = SettingsManager.getHttpPort()
        val useProxyFirst = CoreServiceManager.isRunning() && httpPort > 0
        var successCount = 0
        val failures = mutableListOf<String>()

        assets.forEach { item ->
            val portsToTry = if (useProxyFirst) listOf(httpPort, 0) else listOf(0)
            if (portsToTry.any { tryDownload(item, extDir, it, proxyUsername, proxyPassword) }) {
                successCount++
            } else {
                failures.add(item.remarks)
            }
        }

        val result = GeoDownloadResult(successCount, failures.size, failures, selectedSource)
        stateStore.update(selectedSource) {
            it.copy(
                selectedSource = selectedSource,
                lastUpdateAt = System.currentTimeMillis(),
                lastStatus = if (result.failureCount == 0) GeoDownloaderState.STATUS_SUCCESS else GeoDownloaderState.STATUS_FAILED,
                lastError = if (failures.isEmpty()) null else failures.joinToString(","),
                bootstrapCompleted = result.successCount > 0
            )
        }
        return result
    }

    fun ensureBootstrap(context: Context): GeoDownloadResult? {
        val source = ensureDefaultSourceSelected()
        val state = getState()
        if (state.bootstrapCompleted) {
            return null
        }
        return downloadNow(context, source)
    }

    private fun tryDownload(
        item: AssetUrlItem,
        extDir: File,
        httpPort: Int,
        proxyUsername: String? = null,
        proxyPassword: String? = null
    ): Boolean {
        val targetTemp = File(extDir, item.remarks + "_temp")
        val target = File(extDir, item.remarks)
        return try {
            if (HttpUtil.downloadToFile(item.url, targetTemp, DOWNLOAD_TIMEOUT_MS, httpPort, proxyUsername, proxyPassword)) {
                if (target.exists()) {
                    target.delete()
                }
                targetTemp.renameTo(target)
                true
            } else {
                false
            }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to download geo file: ${item.remarks}", e)
            false
        }
    }

    private fun buildRequiredGeoAssets(source: String): List<AssetUrlItem> {
        return GeoFilesManager.getRequiredFiles().map { fileName ->
            AssetUrlItem(
                remarks = fileName,
                url = when (fileName) {
                    AppConfig.GEOIP_ONLY_CN_PRIVATE_DAT -> AppConfig.GEOIP_ONLY_CN_PRIVATE_URL
                    else -> String.format(AppConfig.GITHUB_DOWNLOAD_URL, source).concatUrl(fileName)
                },
                locked = true
            )
        }
    }

    companion object {
        const val DEFAULT_SOURCE = "runetfreedom/russia-v2ray-rules-dat"
        private const val DOWNLOAD_TIMEOUT_MS = 180_000
    }
}
