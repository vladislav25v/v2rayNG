package com.v2ray.ang.geodownloader

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.multiprocess.RemoteWorkManager
import androidx.work.workDataOf
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

object GeoDownloaderScheduler {
    private const val PERIODIC_TASK_NAME = "geo_downloader_periodic"
    private const val BOOTSTRAP_TASK_NAME = "geo_downloader_bootstrap"
    private const val KEY_SOURCE = "source"

    fun sync(context: Context = AngApplication.application, forceReschedule: Boolean = false) {
        val repo = GeoDownloaderRepository()
        val source = repo.ensureDefaultSourceSelected()
        val policy = if (forceReschedule) ExistingPeriodicWorkPolicy.REPLACE else ExistingPeriodicWorkPolicy.KEEP
        val request = PeriodicWorkRequestBuilder<GeoPeriodicWorker>(24, TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setInputData(workDataOf(KEY_SOURCE to source))
            .build()

        RemoteWorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC_TASK_NAME, policy, request)

        LogUtil.i(AppConfig.TAG, "GeoDownloader: periodic schedule synced for source=$source policy=$policy")
    }

    fun requestBootstrap(context: Context = AngApplication.application, replace: Boolean = false) {
        val repo = GeoDownloaderRepository()
        val source = repo.ensureDefaultSourceSelected()
        val policy = if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
        val request = OneTimeWorkRequestBuilder<GeoBootstrapWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setInputData(workDataOf(KEY_SOURCE to source))
            .build()

        RemoteWorkManager.getInstance(context)
            .enqueueUniqueWork(BOOTSTRAP_TASK_NAME, policy, request)

        LogUtil.i(AppConfig.TAG, "GeoDownloader: bootstrap requested for source=$source policy=$policy")
    }

    class GeoBootstrapWorker(
        context: Context,
        params: WorkerParameters
    ) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
            val source = inputData.getString(KEY_SOURCE).orEmpty()
            val result = GeoDownloaderRepository().downloadNow(applicationContext, source)
            if (result.successCount > 0) Result.success() else Result.retry()
        }
    }

    class GeoPeriodicWorker(
        context: Context,
        params: WorkerParameters
    ) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
            val source = inputData.getString(KEY_SOURCE).orEmpty()
            GeoDownloaderRepository().downloadNow(applicationContext, source)
            Result.success()
        }
    }
}
