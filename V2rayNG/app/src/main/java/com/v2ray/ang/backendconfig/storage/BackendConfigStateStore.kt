package com.v2ray.ang.backendconfig.storage

import com.tencent.mmkv.MMKV
import com.v2ray.ang.backendconfig.model.BackendConfigSettingState
import com.v2ray.ang.backendconfig.model.BackendFeatureState
import com.v2ray.ang.backendconfig.model.BackendGeoSelectionState
import com.v2ray.ang.backendconfig.model.BackendUiState
import com.v2ray.ang.util.JsonUtil

class BackendConfigStateStore {
    private val storage by lazy { MMKV.mmkvWithID(ID_BACKEND_CONFIG, MMKV.MULTI_PROCESS_MODE) }

    fun getAppliedVersion(): Int = storage.decodeInt(KEY_APPLIED_VERSION, 0)

    fun setAppliedVersion(version: Int) {
        storage.encode(KEY_APPLIED_VERSION, version)
    }

    fun getLastRawConfig(): String? = storage.decodeString(KEY_LAST_RAW_CONFIG)

    fun setLastRawConfig(rawJson: String) {
        storage.encode(KEY_LAST_RAW_CONFIG, rawJson)
    }

    fun getLastSyncAt(): Long = storage.decodeLong(KEY_LAST_SYNC_AT, 0L)

    fun setLastSyncAt(value: Long) {
        storage.encode(KEY_LAST_SYNC_AT, value)
    }

    fun getLastSyncStatus(): String? = storage.decodeString(KEY_LAST_SYNC_STATUS)

    fun setLastSyncStatus(value: String) {
        storage.encode(KEY_LAST_SYNC_STATUS, value)
    }

    fun getLastSyncError(): String? = storage.decodeString(KEY_LAST_SYNC_ERROR)

    fun setLastSyncError(value: String?) {
        storage.encode(KEY_LAST_SYNC_ERROR, value.orEmpty())
    }

    fun getSettingState(fieldName: String): BackendConfigSettingState? {
        val json = storage.decodeString("$KEY_SETTING_STATE_PREFIX$fieldName") ?: return null
        return JsonUtil.fromJson(json, BackendConfigSettingState::class.java)
    }

    fun setSettingState(fieldName: String, state: BackendConfigSettingState) {
        storage.encode("$KEY_SETTING_STATE_PREFIX$fieldName", JsonUtil.toJson(state))
    }

    fun clearSettingState(fieldName: String) {
        storage.removeValueForKey("$KEY_SETTING_STATE_PREFIX$fieldName")
    }

    fun getUiState(): BackendUiState? {
        val json = storage.decodeString(KEY_UI_STATE) ?: return null
        return JsonUtil.fromJson(json, BackendUiState::class.java)
    }

    fun setUiState(state: BackendUiState) {
        storage.encode(KEY_UI_STATE, JsonUtil.toJson(state))
    }

    fun getFeatureState(): BackendFeatureState? {
        val json = storage.decodeString(KEY_FEATURE_STATE) ?: return null
        return JsonUtil.fromJson(json, BackendFeatureState::class.java)
    }

    fun setFeatureState(state: BackendFeatureState) {
        storage.encode(KEY_FEATURE_STATE, JsonUtil.toJson(state))
    }

    fun getGeoSelectionState(): BackendGeoSelectionState? {
        val json = storage.decodeString(KEY_GEO_STATE) ?: return null
        return JsonUtil.fromJson(json, BackendGeoSelectionState::class.java)
    }

    fun setGeoSelectionState(state: BackendGeoSelectionState) {
        storage.encode(KEY_GEO_STATE, JsonUtil.toJson(state))
    }

    companion object {
        private const val ID_BACKEND_CONFIG = "BACKEND_CONFIG"
        private const val KEY_APPLIED_VERSION = "applied_version"
        private const val KEY_LAST_RAW_CONFIG = "last_raw_config"
        private const val KEY_LAST_SYNC_AT = "last_sync_at"
        private const val KEY_LAST_SYNC_STATUS = "last_sync_status"
        private const val KEY_LAST_SYNC_ERROR = "last_sync_error"
        private const val KEY_SETTING_STATE_PREFIX = "setting_state_"
        private const val KEY_UI_STATE = "ui_state"
        private const val KEY_FEATURE_STATE = "feature_state"
        private const val KEY_GEO_STATE = "geo_state"
    }
}
