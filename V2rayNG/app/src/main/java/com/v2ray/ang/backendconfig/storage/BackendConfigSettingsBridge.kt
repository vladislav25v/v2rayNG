package com.v2ray.ang.backendconfig.storage

import com.tencent.mmkv.MMKV
import com.v2ray.ang.backendconfig.model.BackendResolvedSetting
import com.v2ray.ang.backendconfig.model.BackendSettingStorageType

class BackendConfigSettingsBridge {
    private val storage by lazy { MMKV.mmkvWithID(ID_SETTING, MMKV.MULTI_PROCESS_MODE) }

    fun read(setting: BackendResolvedSetting): String? {
        return when (setting.storageType) {
            BackendSettingStorageType.BOOLEAN ->
                if (storage.containsKey(setting.preferenceKey)) {
                    storage.decodeBool(setting.preferenceKey, false).toString()
                } else {
                    null
                }

            BackendSettingStorageType.STRING ->
                storage.decodeString(setting.preferenceKey)
        }
    }

    fun write(setting: BackendResolvedSetting, value: String) {
        when (setting.storageType) {
            BackendSettingStorageType.BOOLEAN -> storage.encode(setting.preferenceKey, value.toBoolean())
            BackendSettingStorageType.STRING -> storage.encode(setting.preferenceKey, value)
        }
    }

    fun remove(setting: BackendResolvedSetting) {
        storage.removeValueForKey(setting.preferenceKey)
    }

    companion object {
        private const val ID_SETTING = "SETTING"
    }
}
