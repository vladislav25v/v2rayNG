package com.v2ray.ang.geodownloader

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface GeoDownloadTriggerResult {
    data class Success(
        val downloaded: Boolean,
        val result: GeoDownloadResult?
    ) : GeoDownloadTriggerResult

    data class Failure(
        val result: GeoDownloadResult?
    ) : GeoDownloadTriggerResult
}

object GeoDownloaderCoordinator {
    private val repository = GeoDownloaderRepository()
    private val downloadMutex = Mutex()
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var startupJob: Job? = null

    fun sync(context: Context, forceReschedule: Boolean = false) {
        repository.ensureDefaultSourceSelected()
        GeoDownloaderScheduler.sync(context, forceReschedule)
    }

    fun ensureGeoFilesInBackground(context: Context, replace: Boolean = false) {
        val appContext = context.applicationContext
        if (replace) {
            startupJob?.cancel()
        } else if (startupJob?.isActive == true) {
            return
        }
        startupJob = backgroundScope.launch {
            ensureGeoFiles(appContext)
        }
    }

    suspend fun ensureGeoFiles(context: Context): GeoDownloadTriggerResult {
        val appContext = context.applicationContext
        sync(appContext)
        val status = GeoFilesManager.getStatus(appContext)
        if (status.hasAllFiles) {
            return GeoDownloadTriggerResult.Success(downloaded = false, result = null)
        }
        return downloadInternal(appContext, force = false)
    }

    suspend fun refreshGeoFiles(context: Context): GeoDownloadTriggerResult {
        val appContext = context.applicationContext
        sync(appContext)
        return downloadInternal(appContext, force = true)
    }

    fun onSourceChanged(context: Context, triggerImmediateBootstrap: Boolean) {
        repository.markBootstrapPending()
        GeoDownloaderScheduler.sync(context, forceReschedule = true)
        if (triggerImmediateBootstrap) {
            GeoDownloaderScheduler.requestBootstrap(context, replace = true)
        }
    }

    private suspend fun downloadInternal(context: Context, force: Boolean): GeoDownloadTriggerResult {
        return downloadMutex.withLock {
            val statusBefore = GeoFilesManager.getStatus(context)
            if (!force && statusBefore.hasAllFiles) {
                return@withLock GeoDownloadTriggerResult.Success(downloaded = false, result = null)
            }

            val result = repository.downloadNow(context, repository.getSelectedSource())
            val statusAfter = GeoFilesManager.getStatus(context)
            if (statusAfter.hasAllFiles) {
                GeoDownloadTriggerResult.Success(downloaded = true, result = result)
            } else {
                GeoDownloadTriggerResult.Failure(result)
            }
        }
    }
}
