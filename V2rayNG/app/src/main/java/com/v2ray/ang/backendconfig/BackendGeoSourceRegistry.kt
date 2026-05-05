package com.v2ray.ang.backendconfig

import com.v2ray.ang.AppConfig

object BackendGeoSourceRegistry {
    private val sourceMap = linkedMapOf(
        "loyalsoldier" to AppConfig.GEO_FILES_SOURCES[0],
        "runetfreedom" to AppConfig.GEO_FILES_SOURCES[1],
        "iran" to AppConfig.GEO_FILES_SOURCES[2]
    )

    fun isSupportedPreset(preset: String): Boolean = sourceMap.containsKey(preset)

    fun resolveSelectionValue(preset: String): String? = sourceMap[preset]
}
