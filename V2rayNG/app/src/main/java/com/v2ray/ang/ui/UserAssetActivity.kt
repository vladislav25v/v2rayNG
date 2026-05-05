package com.v2ray.ang.ui

import android.os.Bundle
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import com.v2ray.ang.R
import com.v2ray.ang.databinding.ActivityUserAssetBinding
import com.v2ray.ang.extension.toast
import com.v2ray.ang.viewmodel.UserAssetViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class UserAssetActivity : HelperBaseActivity() {
    private val binding by lazy { ActivityUserAssetBinding.inflate(layoutInflater) }
    private val viewModel: UserAssetViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentViewWithToolbar(binding.root, showHomeAsUp = true, title = getString(R.string.geo_files_screen_title))
        binding.btnDownloadGeoFiles.setOnClickListener {
            downloadGeoFiles()
        }
        viewModel.uiState.observe(this, ::renderState)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshStatus(this)
    }

    private fun downloadGeoFiles() {
        toast(R.string.msg_downloading_content)
        lifecycleScope.launch(Dispatchers.IO) {
            val result = viewModel.downloadGeoFiles(this@UserAssetActivity)
            withContext(Dispatchers.Main) {
                if (result?.isSuccess == true) {
                    toast(getString(R.string.geo_files_download_success, result.successCount))
                } else {
                    toast(getString(R.string.geo_files_download_failure, result?.failureCount ?: 0))
                }
            }
        }
    }

    private fun renderState(state: UserAssetViewModel.UiState) {
        binding.tvGeoFilesStatus.setText(
            if (state.isGeoFilesAvailable) {
                R.string.geo_files_status_available
            } else {
                R.string.geo_files_status_missing
            }
        )
        binding.btnDownloadGeoFiles.isEnabled = !state.isDownloading
        binding.btnDownloadGeoFiles.setText(state.actionTextRes)
        if (state.isDownloading) {
            showLoading()
        } else {
            hideLoading()
        }
    }
}
