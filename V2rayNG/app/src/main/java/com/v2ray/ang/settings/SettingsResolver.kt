package com.v2ray.ang.settings

enum class SettingValueSource {
    APP_DEFAULT,
    BACKEND_DEFAULT,
    USER_OVERRIDE,
    BACKEND_FORCED,
    UNMANAGED
}

data class ResolvedSetting<T>(
    val value: T,
    val source: SettingValueSource
)

object SettingsResolver {
    private val layerStore = SettingsLayerStore()

    fun resolveString(key: String, fallback: String? = null): ResolvedSetting<String?> {
        SettingRegistry.getString(key)?.let { spec ->
            layerStore.readBackendForced(key)?.let {
                return ResolvedSetting(it, SettingValueSource.BACKEND_FORCED)
            }
            if (layerStore.hasUserValue(key)) {
                return ResolvedSetting(layerStore.readUserString(key) ?: "", SettingValueSource.USER_OVERRIDE)
            }
            layerStore.readBackendDefault(key)?.let {
                return ResolvedSetting(it, SettingValueSource.BACKEND_DEFAULT)
            }
            return ResolvedSetting(spec.appDefault, SettingValueSource.APP_DEFAULT)
        }

        return ResolvedSetting(layerStore.readUserString(key) ?: fallback, SettingValueSource.UNMANAGED)
    }

    fun resolveBoolean(key: String, fallback: Boolean = false): ResolvedSetting<Boolean> {
        SettingRegistry.getBoolean(key)?.let { spec ->
            layerStore.readBackendForced(key)?.toBooleanStrictOrNull()?.let {
                return ResolvedSetting(it, SettingValueSource.BACKEND_FORCED)
            }
            layerStore.readUserBoolean(key)?.let {
                return ResolvedSetting(it, SettingValueSource.USER_OVERRIDE)
            }
            layerStore.readBackendDefault(key)?.toBooleanStrictOrNull()?.let {
                return ResolvedSetting(it, SettingValueSource.BACKEND_DEFAULT)
            }
            return ResolvedSetting(spec.appDefault, SettingValueSource.APP_DEFAULT)
        }

        return ResolvedSetting(layerStore.readUserBoolean(key) ?: fallback, SettingValueSource.UNMANAGED)
    }

    fun isBackendForced(key: String): Boolean = layerStore.readBackendForced(key) != null
}
