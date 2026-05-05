package com.v2ray.ang.settings

import com.tencent.mmkv.MMKV

class SettingsLayerStore {
    private val userStorage by lazy { MMKV.mmkvWithID(ID_SETTING, MMKV.MULTI_PROCESS_MODE) }
    private val layerStorage by lazy { MMKV.mmkvWithID(ID_SETTINGS_LAYER, MMKV.MULTI_PROCESS_MODE) }

    fun hasUserValue(key: String): Boolean = userStorage.containsKey(key)

    fun readUserString(key: String): String? = if (hasUserValue(key)) userStorage.decodeString(key) else null

    fun readUserBoolean(key: String): Boolean? = if (hasUserValue(key)) userStorage.decodeBool(key, false) else null

    fun readUserStringSet(key: String): MutableSet<String>? = userStorage.decodeStringSet(key)

    fun readUserInt(key: String, defaultValue: Int): Int = userStorage.decodeInt(key, defaultValue)

    fun readUserLong(key: String, defaultValue: Long): Long = userStorage.decodeLong(key, defaultValue)

    fun readUserFloat(key: String, defaultValue: Float): Float = userStorage.decodeFloat(key, defaultValue)

    fun writeUserString(key: String, value: String?) {
        if (value == null) {
            userStorage.removeValueForKey(key)
        } else {
            userStorage.encode(key, value)
        }
    }

    fun writeUserBoolean(key: String, value: Boolean) {
        userStorage.encode(key, value)
    }

    fun writeUserInt(key: String, value: Int) {
        userStorage.encode(key, value)
    }

    fun writeUserLong(key: String, value: Long) {
        userStorage.encode(key, value)
    }

    fun writeUserFloat(key: String, value: Float) {
        userStorage.encode(key, value)
    }

    fun writeUserStringSet(key: String, value: MutableSet<String>) {
        userStorage.encode(key, value)
    }

    fun removeUserValue(key: String) {
        userStorage.removeValueForKey(key)
    }

    fun readBackendDefault(key: String): String? = layerStorage.decodeString("$KEY_BACKEND_DEFAULT_PREFIX$key")

    fun writeBackendDefault(key: String, value: String?) {
        if (value == null) {
            layerStorage.removeValueForKey("$KEY_BACKEND_DEFAULT_PREFIX$key")
        } else {
            layerStorage.encode("$KEY_BACKEND_DEFAULT_PREFIX$key", value)
        }
    }

    fun readBackendForced(key: String): String? = layerStorage.decodeString("$KEY_BACKEND_FORCED_PREFIX$key")

    fun writeBackendForced(key: String, value: String?) {
        if (value == null) {
            layerStorage.removeValueForKey("$KEY_BACKEND_FORCED_PREFIX$key")
        } else {
            layerStorage.encode("$KEY_BACKEND_FORCED_PREFIX$key", value)
        }
    }

    fun clearBackendLayers(key: String) {
        layerStorage.removeValueForKey("$KEY_BACKEND_DEFAULT_PREFIX$key")
        layerStorage.removeValueForKey("$KEY_BACKEND_FORCED_PREFIX$key")
    }

    fun readMigrationVersion(): Int = layerStorage.decodeInt(KEY_MIGRATION_VERSION, 0)

    fun writeMigrationVersion(version: Int) {
        layerStorage.encode(KEY_MIGRATION_VERSION, version)
    }

    companion object {
        private const val ID_SETTING = "SETTING"
        private const val ID_SETTINGS_LAYER = "SETTINGS_LAYER"
        private const val KEY_BACKEND_DEFAULT_PREFIX = "backend_default_"
        private const val KEY_BACKEND_FORCED_PREFIX = "backend_forced_"
        private const val KEY_MIGRATION_VERSION = "migration_version"
    }
}
