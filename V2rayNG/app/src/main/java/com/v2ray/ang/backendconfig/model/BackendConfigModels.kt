package com.v2ray.ang.backendconfig.model

enum class BackendConfigSyncStatus {
    APPLIED,
    SKIPPED,
    FAILED
}

enum class BackendConfigErrorCode {
    NETWORK_ERROR,
    PARSE_ERROR,
    CONFIG_TOO_LARGE,
    INVALID_VERSION,
    INVALID_SCHEMA_VERSION,
    MISSING_REQUIRED_SECTION,
    INVALID_SERVERS,
    TOO_MANY_SERVERS,
    TOO_MANY_ENABLED_SERVERS,
    SERVER_PAYLOAD_TOO_LARGE,
    INVALID_SERVER_GROUP,
    INVALID_GEO_SOURCE,
    INVALID_REQUIRED_GEO_FILES,
    TOO_MANY_GEO_FILES,
    INVALID_GEO_FILE_NAME,
    INVALID_SETTING_DEPENDENCY,
    INVALID_SETTINGS,
    FIELD_TOO_LONG,
    APPLY_FAILED
}

data class BackendConfigError(
    val code: BackendConfigErrorCode,
    val message: String,
    val field: String? = null
)

data class BackendConfigSyncResult(
    val status: BackendConfigSyncStatus,
    val version: Int? = null,
    val error: BackendConfigError? = null
)

enum class BackendSettingMode {
    BACKEND_DEFAULT,
    BACKEND_OVERRIDE_ALLOWED,
    BACKEND_FORCED
}

enum class BackendSettingStorageType {
    BOOLEAN,
    STRING
}

data class BackendConfigSettingState(
    val userModified: Boolean = false,
    val lastBackendDefault: String? = null,
    val lastBackendApplied: String? = null,
    val effectiveSource: String = "fallback",
    val locked: Boolean = false
)

data class BackendUiState(
    val subscriptionExpiresAt: String? = null,
    val appVersionLabel: String? = null
)

data class BackendFeatureState(
    val simplifiedMainScreenEnabled: Boolean = false,
    val routingMenuEnabled: Boolean = false,
    val autostartMenuEnabled: Boolean = false,
    val manualConnectionCheckEnabled: Boolean = false,
    val reportUploadEnabled: Boolean = false,
    val updateCheckEnabled: Boolean = false,
    val subscriptionExpiryEnabled: Boolean = false
)

data class BackendGeoSelectionState(
    val sourcePreset: String,
    val sourceAddress: String,
    val requiredFiles: List<String>
)

data class BackendResolvedServer(
    val id: String,
    val remarks: String,
    val importFormat: String,
    val payload: String,
    val enabled: Boolean
)

data class BackendResolvedServerGroup(
    val id: String,
    val remarks: String,
    val strategy: String,
    val syncPolicy: String,
    val createWhenCountAtLeast: Int,
    val enabled: Boolean
)

data class BackendResolvedSetting(
    val fieldName: String,
    val preferenceKey: String,
    val storageType: BackendSettingStorageType,
    val mode: BackendSettingMode,
    val defaultValue: String,
    val overrideValue: String?,
    val locked: Boolean
) {
    val backendValue: String
        get() = overrideValue ?: defaultValue
}

data class ResolvedBackendConfig(
    val version: Int,
    val schemaVersion: Int,
    val ui: BackendUiState,
    val servers: List<BackendResolvedServer>,
    val serverGroup: BackendResolvedServerGroup,
    val geo: BackendGeoSelectionState,
    val settings: List<BackendResolvedSetting>,
    val feature: BackendFeatureState
)
