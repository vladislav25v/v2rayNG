package com.v2ray.ang.backendconfig

import android.content.Context

class BackendConfigMockLoader(
    private val context: Context
) {
    fun listMockConfigs(): List<String> {
        return context.assets.list(MOCK_CONFIGS_DIR)
            ?.filter { it.endsWith(".json", ignoreCase = true) }
            ?.sorted()
            .orEmpty()
    }

    fun loadMockConfig(fileName: String): String {
        return context.assets.open("$MOCK_CONFIGS_DIR/$fileName")
            .bufferedReader()
            .use { it.readText() }
    }

    companion object {
        const val MOCK_CONFIGS_DIR = "mock-backend-configs"
    }
}
