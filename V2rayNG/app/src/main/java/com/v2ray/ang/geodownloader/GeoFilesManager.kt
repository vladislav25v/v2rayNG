package com.v2ray.ang.geodownloader

import android.content.Context
import com.v2ray.ang.AppConfig
import com.v2ray.ang.backendconfig.storage.BackendConfigStateStore
import com.v2ray.ang.util.Utils
import java.io.File

data class GeoFilesStatus(
    val requiredFiles: List<String>,
    val missingFiles: List<String>,
    val lastDownloadFailed: Boolean
) {
    val hasAllFiles: Boolean
        get() = missingFiles.isEmpty()
}

object GeoFilesManager {
    private val defaultRequiredFiles = listOf(
        AppConfig.GEOIP_DAT,
        AppConfig.GEOSITE_DAT,
        AppConfig.GEOIP_ONLY_CN_PRIVATE_DAT
    )

    fun getRequiredFiles(
        backendStateStore: BackendConfigStateStore = BackendConfigStateStore()
    ): List<String> {
        return backendStateStore.getGeoSelectionState()
            ?.requiredFiles
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?.takeIf { it.isNotEmpty() }
            ?: defaultRequiredFiles
    }

    fun getStatus(
        context: Context,
        backendStateStore: BackendConfigStateStore = BackendConfigStateStore(),
        geoStateStore: GeoDownloaderStateStore = GeoDownloaderStateStore()
    ): GeoFilesStatus {
        val requiredFiles = getRequiredFiles(backendStateStore)
        val userAssetPath = Utils.userAssetPath(context)
        val missingFiles = requiredFiles.filter { fileName ->
            !File(userAssetPath, fileName).exists()
        }
        val source = MmkvGeoSourceAccessor.getSelectedSource()
        val lastDownloadFailed = geoStateStore.getState(source).lastStatus == GeoDownloaderState.STATUS_FAILED
        return GeoFilesStatus(
            requiredFiles = requiredFiles,
            missingFiles = missingFiles,
            lastDownloadFailed = lastDownloadFailed
        )
    }

    private object MmkvGeoSourceAccessor {
        fun getSelectedSource(): String = GeoDownloaderRepository().getSelectedSource()
    }
}
