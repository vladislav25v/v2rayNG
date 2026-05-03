package com.v2ray.ang.backendconfig

import com.v2ray.ang.backendconfig.api.BackendConfigApi
import com.v2ray.ang.backendconfig.api.BackendConfigHttpApi
import com.v2ray.ang.backendconfig.apply.BackendConfigApplier
import com.v2ray.ang.backendconfig.mapping.BackendConfigMapper
import com.v2ray.ang.backendconfig.model.BackendConfigError
import com.v2ray.ang.backendconfig.model.BackendConfigErrorCode
import com.v2ray.ang.backendconfig.model.BackendConfigSyncResult
import com.v2ray.ang.backendconfig.model.BackendConfigSyncStatus
import com.v2ray.ang.backendconfig.storage.BackendConfigStateStore
import com.v2ray.ang.backendconfig.validation.BackendConfigValidator

class BackendConfigRepository(
    private val api: BackendConfigApi = BackendConfigHttpApi(),
    private val validator: BackendConfigValidator = BackendConfigValidator(),
    private val mapper: BackendConfigMapper = BackendConfigMapper(),
    private val applier: BackendConfigApplier = BackendConfigApplier(),
    private val stateStore: BackendConfigStateStore = BackendConfigStateStore()
) {
    suspend fun syncFromUrl(url: String, headers: Map<String, String> = emptyMap()): BackendConfigSyncResult {
        val fetch = api.fetch(url, headers)
        if (!fetch.success || fetch.body.isNullOrBlank()) {
            val message = fetch.errorMessage ?: "Failed to fetch backend config"
            stateStore.setLastSyncStatus("failed")
            stateStore.setLastSyncError(message)
            return BackendConfigSyncResult(
                status = BackendConfigSyncStatus.FAILED,
                error = BackendConfigError(BackendConfigErrorCode.NETWORK_ERROR, message)
            )
        }
        return syncFromRawJson(fetch.body)
    }

    fun syncFromRawJson(rawJson: String): BackendConfigSyncResult {
        val validation = validator.parse(rawJson)
        if (!validation.isSuccess) {
            stateStore.setLastSyncStatus("failed")
            stateStore.setLastSyncError(validation.error?.message)
            return BackendConfigSyncResult(
                status = BackendConfigSyncStatus.FAILED,
                error = validation.error
            )
        }

        val dto = requireNotNull(validation.dto)
        val version = requireNotNull(dto.version)
        if (version == stateStore.getAppliedVersion()) {
            stateStore.setLastSyncStatus("skipped")
            stateStore.setLastSyncError(null)
            stateStore.setLastSyncAt(System.currentTimeMillis())
            return BackendConfigSyncResult(
                status = BackendConfigSyncStatus.SKIPPED,
                version = version
            )
        }

        return try {
            val resolved = mapper.map(dto)
            val applyResult = applier.apply(resolved, rawJson)
            if (!applyResult.success) {
                stateStore.setLastSyncStatus("failed")
                stateStore.setLastSyncError(applyResult.error?.message)
                BackendConfigSyncResult(
                    status = BackendConfigSyncStatus.FAILED,
                    version = version,
                    error = applyResult.error
                )
            } else {
                BackendConfigSyncResult(
                    status = BackendConfigSyncStatus.APPLIED,
                    version = version
                )
            }
        } catch (t: Throwable) {
            val error = BackendConfigError(
                BackendConfigErrorCode.APPLY_FAILED,
                t.message ?: "Failed to resolve backend config"
            )
            stateStore.setLastSyncStatus("failed")
            stateStore.setLastSyncError(error.message)
            BackendConfigSyncResult(
                status = BackendConfigSyncStatus.FAILED,
                version = version,
                error = error
            )
        }
    }
}
