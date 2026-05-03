package com.v2ray.ang.viewmodel

import android.content.Context
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.v2ray.ang.R
import com.v2ray.ang.geodownloader.GeoDownloadTriggerResult
import com.v2ray.ang.geodownloader.GeoDownloaderCoordinator
import com.v2ray.ang.geodownloader.GeoFilesManager
import com.v2ray.ang.geodownloader.GeoDownloadResult

class UserAssetViewModel : ViewModel() {
    private val _uiState = MutableLiveData(UiState())
    val uiState: LiveData<UiState> = _uiState

    fun refreshStatus(context: Context) {
        val status = GeoFilesManager.getStatus(context)
        _uiState.postValue(
            _uiState.value.orEmpty().copy(
                isGeoFilesAvailable = status.hasAllFiles,
                actionTextRes = if (status.hasAllFiles) {
                    R.string.geo_files_action_refresh
                } else {
                    R.string.geo_files_action_download
                }
            )
        )
    }

    suspend fun downloadGeoFiles(context: Context): GeoDownloadResult? {
        _uiState.postValue(_uiState.value.orEmpty().copy(isDownloading = true))
        return try {
            when (val result = GeoDownloaderCoordinator.refreshGeoFiles(context)) {
                is GeoDownloadTriggerResult.Success -> result.result
                is GeoDownloadTriggerResult.Failure -> result.result
            }
        } finally {
            val status = GeoFilesManager.getStatus(context)
            _uiState.postValue(
                UiState(
                    isGeoFilesAvailable = status.hasAllFiles,
                    isDownloading = false,
                    actionTextRes = if (status.hasAllFiles) {
                        R.string.geo_files_action_refresh
                    } else {
                        R.string.geo_files_action_download
                    }
                )
            )
        }
    }

    data class UiState(
        val isGeoFilesAvailable: Boolean = false,
        val isDownloading: Boolean = false,
        val actionTextRes: Int = R.string.geo_files_action_download
    )

    private fun UiState?.orEmpty(): UiState {
        return this ?: UiState()
    }
}
