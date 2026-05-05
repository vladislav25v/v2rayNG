package com.v2ray.ang.diagnostics

data class DiagnosticsUiState(
    val isRunning: Boolean = false,
    val mode: DiagnosticsMode? = null,
    val stage: DiagnosticsStage? = null,
    val stageMessage: String? = null,
    val humanMessage: String? = null,
    val reportJson: String? = null,
    val reportPath: String? = null,
    val canCopyReport: Boolean = false,
    val canSendReport: Boolean = false,
    val success: Boolean? = null,
    val errorCode: DiagnosticsErrorCode? = null
)

sealed interface DiagnosticsUiEffect {
    data object RequestFullModeVpnPermission : DiagnosticsUiEffect
}

enum class DiagnosticsMode(val reportValue: String) {
    POST_VPN("post_vpn"),
    ENABLE_WITH_FULL_DIAGNOSTICS("enable_with_full_diagnostics")
}

enum class DiagnosticsStage {
    CHECKING_ENVIRONMENT,
    CHECKING_BEFORE_VPN,
    STARTING_VPN,
    CHECKING_AFTER_VPN,
    BUILDING_REPORT
}

enum class DiagnosticsErrorCode {
    NO_BASE_NETWORK,
    OTHER_VPN_ACTIVE,
    FULL_MODE_NOT_ALLOWED_WHILE_VPN_ON,
    VPN_NOT_RUNNING,
    START_FAILED,
    VPN_CONNECT_TIMEOUT,
    VPN_PERMISSION_DENIED,
    NO_SELECTED_SERVER,
    LOCAL_PROXY_DISABLED,
    GEO_FILES_MISSING,
    GEO_DOWNLOAD_FAILED,
    ROUTING_ASSETS_MISSING,
    ROUTING_RULES_MISSING,
    DNS_FAILURE,
    TCP_CONNECT_FAILURE,
    TLS_FAILURE,
    HTTP_FAILURE,
    HTTP_RATE_LIMIT,
    RESOURCE_BLOCKED,
    TIMEOUT,
    UNREACHABLE,
    UNKNOWN
}

enum class DiagnosticsVpnState(val reportValue: String) {
    DISCONNECTED("disconnected"),
    CONNECTING("connecting"),
    CONNECTED("connected"),
    FAILED("failed"),
    TIMEOUT("timeout"),
    UNKNOWN("unknown")
}

enum class DiagnosticsReportStatus(val reportValue: String) {
    COMPLETED("completed"),
    FAILED("failed")
}

data class DiagnosticsIssue(
    val errorCode: DiagnosticsErrorCode,
    val errorStage: String,
    val detail: String? = null
)

data class DiagnosticsTarget(
    val id: String,
    val resource: String,
    val url: String,
    val acceptedHttpStatusCodes: Set<Int> = setOf(200, 204),
    val treatRedirectAsSuccess: Boolean = true
)

data class DiagnosticsAppInfo(
    val version: String,
    val versionCode: Int,
    val distribution: String
)

data class DiagnosticsDeviceInfo(
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val sdkInt: Int
)

data class DiagnosticsNetworkInfo(
    val type: String,
    val isConnected: Boolean,
    val isMetered: Boolean,
    val hasValidatedInternet: Boolean
)

data class DiagnosticsVpnInfo(
    val initialState: String,
    val finalState: String,
    val alwaysOn: Boolean?,
    val lockdown: Boolean?,
    val alwaysOnDetectionSupported: Boolean,
    val vpnMode: Boolean,
    val serverRef: String?,
    val configVersion: Int?
)

data class DiagnosticsSelectedProfile(
    val guid: String,
    val remarks: String?,
    val configType: String
)

data class DiagnosticsConfigInfo(
    val updateMode: String
)

data class DiagnosticsTestResult(
    val id: String,
    val resource: String,
    val stage: String,
    val type: String = "http",
    val target: String,
    val success: Boolean,
    val dnsResolved: Boolean,
    val tcpConnected: Boolean,
    val tlsSucceeded: Boolean,
    val latencyMs: Long? = null,
    val durationMs: Long? = null,
    val httpStatus: Int? = null,
    val errorCode: String? = null,
    val errorStage: String? = null
)

data class DiagnosticsTests(
    val beforeVpn: List<DiagnosticsTestResult> = emptyList(),
    val afterVpn: List<DiagnosticsTestResult> = emptyList()
)

data class DiagnosticsRealDelay(
    val success: Boolean,
    val latencyMs: Long? = null,
    val message: String? = null,
    val rawOutput: String? = null
)

data class DiagnosticsNodeAttempt(
    val backendServerId: String,
    val localGuid: String,
    val remarks: String,
    val host: String?,
    val port: Int?,
    val success: Boolean,
    val postVpnSuccessCount: Int,
    val realDelaySuccess: Boolean,
    val errorCode: String? = null,
    val errorStage: String? = null
)

data class DiagnosticsNodeIteration(
    val triggered: Boolean,
    val recoveredBySwitch: Boolean,
    val workingNodeId: String? = null,
    val workingNodeGuid: String? = null,
    val failedNodeIds: List<String> = emptyList(),
    val attempts: List<DiagnosticsNodeAttempt> = emptyList()
)

data class DiagnosticsSummary(
    val success: Boolean,
    val failedStage: String?,
    val probableReasonCode: String?,
    val humanMessage: String,
    val beforeVpnPartialFailure: Boolean
)

data class DiagnosticsReport(
    val schemaVersion: Int,
    val reportId: String,
    val createdAt: String,
    val mode: String,
    val manualTrigger: Boolean,
    val reportStatus: String,
    val redacted: Boolean,
    val app: DiagnosticsAppInfo,
    val device: DiagnosticsDeviceInfo,
    val network: DiagnosticsNetworkInfo,
    val backendConfigVersion: Int? = null,
    val selectedProfile: DiagnosticsSelectedProfile? = null,
    val vpn: DiagnosticsVpnInfo,
    val config: DiagnosticsConfigInfo,
    val tests: DiagnosticsTests,
    val realDelay: DiagnosticsRealDelay? = null,
    val nodeIteration: DiagnosticsNodeIteration? = null,
    val summary: DiagnosticsSummary
)

data class DiagnosticsRunArtifacts(
    val report: DiagnosticsReport,
    val reportJson: String,
    val reportPath: String?,
    val humanMessage: String,
    val success: Boolean,
    val errorCode: DiagnosticsErrorCode?
)

data class DiagnosticsPendingFullMode(
    val reportId: String,
    val createdAt: String,
    val networkInfo: DiagnosticsNetworkInfo,
    val vpnInfo: DiagnosticsVpnInfo,
    val configInfo: DiagnosticsConfigInfo,
    val beforeTests: List<DiagnosticsTestResult>,
    val beforeVpnPartialFailure: Boolean
)

sealed interface DiagnosticsPreparationResult {
    data class Ready(val pending: DiagnosticsPendingFullMode) : DiagnosticsPreparationResult
    data class Completed(val artifacts: DiagnosticsRunArtifacts) : DiagnosticsPreparationResult
}

enum class DiagnosticsVpnStartResult {
    CONNECTED,
    START_FAILED,
    TIMEOUT
}
