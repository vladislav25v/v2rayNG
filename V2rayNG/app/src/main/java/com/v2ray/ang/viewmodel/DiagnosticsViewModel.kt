package com.v2ray.ang.viewmodel

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.VpnService
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.diagnostics.DiagnosticsErrorCode
import com.v2ray.ang.diagnostics.DiagnosticsOrchestrator
import com.v2ray.ang.diagnostics.DiagnosticsPendingFullMode
import com.v2ray.ang.diagnostics.DiagnosticsPreparationResult
import com.v2ray.ang.diagnostics.DiagnosticsRealDelay
import com.v2ray.ang.diagnostics.DiagnosticsReport
import com.v2ray.ang.diagnostics.DiagnosticsReportStore
import com.v2ray.ang.diagnostics.DiagnosticsRunArtifacts
import com.v2ray.ang.diagnostics.DiagnosticsStage
import com.v2ray.ang.diagnostics.DiagnosticsTestResult
import com.v2ray.ang.diagnostics.DiagnosticsVpnStartResult
import com.v2ray.ang.diagnostics.DiagnosticsVpnState
import com.v2ray.ang.diagnostics.NodeHealthUploadResult
import com.v2ray.ang.diagnostics.NodeHealthDiagnosticsRunner
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.MessageUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class DiagnosticsViewModel(application: Application) : AndroidViewModel(application) {
    private val orchestrator = DiagnosticsOrchestrator(getApplication())
    private val nodeHealthRunner = NodeHealthDiagnosticsRunner(getApplication())
    private val reportStore = DiagnosticsReportStore(getApplication())
    private val vpnStartEvents = MutableSharedFlow<DiagnosticsVpnStartResult>(extraBufferCapacity = 4)
    private val vpnStopEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    private val serviceStateEvents = MutableSharedFlow<Boolean?>(extraBufferCapacity = 4)
    private val realDelayEvents = Channel<String>(Channel.BUFFERED)
    private val _uiState = MutableLiveData(DiagnosticsScreenState())
    private val _effect = MutableLiveData<DiagnosticsScreenEffect?>()
    private var serviceRunningState: Boolean? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.getIntExtra("key", 0)) {
                AppConfig.MSG_STATE_RUNNING -> updateServiceRunningState(true)
                AppConfig.MSG_STATE_START_SUCCESS -> {
                    updateServiceRunningState(true)
                    vpnStartEvents.tryEmit(DiagnosticsVpnStartResult.CONNECTED)
                }

                AppConfig.MSG_STATE_START_FAILURE -> {
                    updateServiceRunningState(false)
                    vpnStartEvents.tryEmit(DiagnosticsVpnStartResult.START_FAILED)
                }

                AppConfig.MSG_STATE_STOP_SUCCESS -> {
                    updateServiceRunningState(false)
                    vpnStopEvents.tryEmit(Unit)
                }

                AppConfig.MSG_STATE_NOT_RUNNING -> {
                    updateServiceRunningState(false)
                    vpnStopEvents.tryEmit(Unit)
                }

                AppConfig.MSG_MEASURE_DELAY_SUCCESS -> {
                    intent.getStringExtra("content")?.let { realDelayEvents.trySend(it) }
                }
            }
        }
    }

    val uiState: LiveData<DiagnosticsScreenState> = _uiState
    val effect: LiveData<DiagnosticsScreenEffect?> = _effect

    private var pendingFullDiagnostics: DiagnosticsPendingFullMode? = null
    private var stopVpnAfterDiagnostics = false

    init {
        val filter = IntentFilter(AppConfig.BROADCAST_ACTION_ACTIVITY)
        ContextCompat.registerReceiver(getApplication(), receiver, filter, Utils.receiverFlags())
        requestServiceState()
        loadLatestReport()
    }

    override fun onCleared() {
        MessageUtil.sendMsg2Service(getApplication(), AppConfig.MSG_UNREGISTER_CLIENT, "")
        getApplication<AngApplication>().unregisterReceiver(receiver)
        super.onCleared()
    }

    fun consumeEffect() {
        _effect.value = null
    }

    fun refresh() {
        if (_uiState.value?.isRunning == true) {
            return
        }
        loadLatestReport()
    }

    fun onCheckRequested() {
        if (_uiState.value?.isRunning == true) {
            return
        }

        viewModelScope.launch {
            val vpnRunningAtStart = resolveVpnActiveForDiagnostics()
            if (vpnRunningAtStart) {
                runPostVpnDiagnostics(vpnRunningAtStart)
            } else {
                runFullDiagnostics()
            }
        }
    }

    fun onVpnPermissionGranted() {
        if (pendingFullDiagnostics == null) {
            return
        }
        viewModelScope.launch {
            continueFullDiagnostics()
        }
    }

    fun onVpnPermissionDenied() {
        val pending = pendingFullDiagnostics ?: return
        pendingFullDiagnostics = null
        stopVpnAfterDiagnostics = false
        val artifacts = orchestrator.failFullDiagnosticsBecausePermissionDenied(pending)
        publishResult(artifacts, null)
    }

    fun copyLatestReportToClipboard(): Boolean {
        val reportJson = _uiState.value?.reportJson ?: reportStore.loadLatestReportJson()
        if (reportJson.isNullOrBlank()) {
            return false
        }
        Utils.setClipboard(getApplication(), reportJson)
        return true
    }

    suspend fun sendLatestReportToBackend(): NodeHealthUploadResult {
        val reportJson = _uiState.value?.reportJson ?: reportStore.loadLatestReportJson()
        if (reportJson.isNullOrBlank()) {
            return NodeHealthUploadResult(attempted = false, success = false)
        }
        val report = JsonUtil.fromJson(reportJson, DiagnosticsReport::class.java)
            ?: return NodeHealthUploadResult(attempted = false, success = false)
        return nodeHealthRunner.uploadReportManually(report)
    }

    private suspend fun runPostVpnDiagnostics(vpnRunningAtStart: Boolean) {
        val artifacts = orchestrator.runPostVpnDiagnostics(
            isVpnRunningHint = vpnRunningAtStart,
            onStageChanged = ::updateStage
        )
        updateStage(DiagnosticsStage.BUILDING_REPORT)
        val realDelay = measureRealDelay()
        var finalArtifacts = enrichArtifactsWithRealDelay(artifacts, realDelay)
        val recovery = nodeHealthRunner.maybeRecover(
            artifacts = finalArtifacts,
            initialRealDelay = finalArtifacts.report.realDelay,
            autoUpload = false,
            onStageChanged = ::updateStage,
            awaitVpnStart = ::awaitVpnStartResult,
            stopActiveVpn = ::stopActiveVpnAndAwait,
            measureRealDelay = ::measureRealDelayForReport
        )
        if (recovery != null) {
            finalArtifacts = recovery.artifacts
        }
        publishResult(finalArtifacts, if (recovery == null) realDelay else null)
    }

    private suspend fun runFullDiagnostics() {
        stopVpnAfterDiagnostics = false
        when (val result = orchestrator.prepareFullDiagnostics(::updateStage)) {
            is DiagnosticsPreparationResult.Completed -> {
                updateStage(DiagnosticsStage.BUILDING_REPORT)
                publishResult(result.artifacts, null)
            }

            is DiagnosticsPreparationResult.Ready -> {
                pendingFullDiagnostics = result.pending
                if (SettingsManager.isVpnMode() && VpnService.prepare(getApplication()) != null) {
                    updateStage(DiagnosticsStage.STARTING_VPN)
                    _effect.postValue(DiagnosticsScreenEffect.RequestVpnPermission)
                } else {
                    continueFullDiagnostics()
                }
            }
        }
    }

    private suspend fun continueFullDiagnostics() {
        val pending = pendingFullDiagnostics ?: return
        val artifacts = orchestrator.continueFullDiagnostics(
            pending = pending,
            onStageChanged = ::updateStage,
            awaitVpnStart = ::awaitVpnStartResult
        )
        pendingFullDiagnostics = null
        val connected = artifacts.report.vpn.finalState == DiagnosticsVpnState.CONNECTED.reportValue
        val realDelay = if (connected) {
            measureRealDelay()
        } else {
            null
        }
        var finalArtifacts = enrichArtifactsWithRealDelay(artifacts, realDelay)
        var keepVpnActive = false
        val recovery = if (connected) {
            nodeHealthRunner.maybeRecover(
                artifacts = finalArtifacts,
                initialRealDelay = finalArtifacts.report.realDelay,
                autoUpload = false,
                onStageChanged = ::updateStage,
                awaitVpnStart = ::awaitVpnStartResult,
                stopActiveVpn = ::stopActiveVpnAndAwait,
                measureRealDelay = ::measureRealDelayForReport
            )
        } else {
            null
        }
        if (recovery != null) {
            finalArtifacts = recovery.artifacts
            keepVpnActive = recovery.keepVpnActive
        }
        stopVpnAfterDiagnostics = connected && !keepVpnActive
        stopTemporaryVpnIfNeeded()
        updateStage(DiagnosticsStage.BUILDING_REPORT)
        publishResult(finalArtifacts, if (recovery == null) realDelay else null)
    }

    private suspend fun stopTemporaryVpnIfNeeded() {
        if (!stopVpnAfterDiagnostics) {
            return
        }
        stopVpnAfterDiagnostics = false
        stopActiveVpnAndAwait()
    }

    private suspend fun awaitVpnStartResult(): DiagnosticsVpnStartResult {
        return withTimeoutOrNull(20_000L) {
            vpnStartEvents.first()
        } ?: DiagnosticsVpnStartResult.TIMEOUT
    }

    private suspend fun measureRealDelay(): RealDelayResult {
        while (realDelayEvents.tryReceive().isSuccess) {
            // Drain stale delay events from previous runs.
        }
        MessageUtil.sendMsg2Service(getApplication(), AppConfig.MSG_MEASURE_DELAY, "")
        val content = withTimeoutOrNull(15_000L) {
            realDelayEvents.receive()
        }
        return parseRealDelay(content)
    }

    private suspend fun measureRealDelayForReport(): DiagnosticsRealDelay {
        return measureRealDelay().toReportModel()
    }

    private suspend fun stopActiveVpnAndAwait() {
        if (!CoreServiceManager.isRunning() && serviceRunningState != true) {
            return
        }
        CoreServiceManager.stopVService(getApplication())
        withTimeoutOrNull(8_000L) {
            vpnStopEvents.first()
        }
    }

    private fun parseRealDelay(content: String?): RealDelayResult {
        if (content.isNullOrBlank()) {
            return RealDelayResult(
                success = false,
                primaryText = appText(R.string.diagnostics_reason_server_unavailable),
                detailText = null,
                latencyMs = null,
                reportMessage = null,
                rawOutput = null
            )
        }

        val firstLine = content.lineSequence().firstOrNull().orEmpty()
        val match = Regex("(\\d+)\\s*(ms|\\u043C\\u0441)", RegexOption.IGNORE_CASE).find(firstLine)
        return if (match != null) {
            RealDelayResult(
                success = true,
                primaryText = appText(R.string.diagnostics_real_delay_format, match.groupValues[1]),
                detailText = null,
                latencyMs = match.groupValues[1].toLongOrNull(),
                reportMessage = firstLine,
                rawOutput = content
            )
        } else {
            RealDelayResult(
                success = false,
                primaryText = appText(R.string.diagnostics_reason_server_unavailable),
                detailText = null,
                latencyMs = null,
                reportMessage = firstLine.ifBlank { null },
                rawOutput = content
            )
        }
    }

    private fun publishResult(
        artifacts: DiagnosticsRunArtifacts,
        realDelay: RealDelayResult?
    ) {
        val reportArtifacts = enrichArtifactsWithRealDelay(artifacts, realDelay)
        _uiState.postValue(
            DiagnosticsScreenState(
                isRunning = false,
                summaryText = reportArtifacts.humanMessage,
                stageText = null,
                checks = buildCheckItems(reportArtifacts.report, reportArtifacts.errorCode, realDelay),
                canCopyReport = reportArtifacts.reportJson.isNotBlank(),
                canSendReport = reportArtifacts.reportJson.isNotBlank(),
                reportJson = reportArtifacts.reportJson
            )
        )
    }

    private fun enrichArtifactsWithRealDelay(
        artifacts: DiagnosticsRunArtifacts,
        realDelay: RealDelayResult?
    ): DiagnosticsRunArtifacts {
        val reportRealDelay = realDelay?.toReportModel()
        if (artifacts.report.realDelay == reportRealDelay) {
            return artifacts
        }

        val report = artifacts.report.copy(realDelay = reportRealDelay)
        val reportJson = JsonUtil.toJsonPretty(report) ?: JsonUtil.toJson(report)
        val reportPath = reportStore.save(report.reportId, report.createdAt, reportJson) ?: artifacts.reportPath
        return artifacts.copy(
            report = report,
            reportJson = reportJson,
            reportPath = reportPath
        )
    }

    private fun loadLatestReport() {
        val reportJson = reportStore.loadLatestReportJson()
        if (reportJson.isNullOrBlank()) {
            _uiState.postValue(
                DiagnosticsScreenState(
                    summaryText = appText(R.string.diagnostics_summary_idle),
                    checks = defaultChecks()
                )
            )
            return
        }

        val report = JsonUtil.fromJson(reportJson, DiagnosticsReport::class.java)
        if (report == null) {
            _uiState.postValue(
                DiagnosticsScreenState(
                    summaryText = appText(R.string.diagnostics_summary_idle),
                    checks = defaultChecks()
                )
            )
            return
        }

        val errorCode = report.summary.probableReasonCode
            ?.let { runCatching { DiagnosticsErrorCode.valueOf(it) }.getOrNull() }

        _uiState.postValue(
            DiagnosticsScreenState(
                summaryText = report.summary.humanMessage,
                checks = buildCheckItems(report, errorCode, null),
                canCopyReport = true,
                canSendReport = true,
                reportJson = reportJson
            )
        )
    }

    private fun updateStage(stage: DiagnosticsStage) {
        _uiState.postValue(
            _uiState.value.orDefault().copy(
                isRunning = true,
                stageText = when (stage) {
                    DiagnosticsStage.CHECKING_ENVIRONMENT -> appText(R.string.diagnostics_stage_checking_network)
                    DiagnosticsStage.CHECKING_BEFORE_VPN -> appText(R.string.diagnostics_stage_checking_before_vpn)
                    DiagnosticsStage.STARTING_VPN -> appText(R.string.diagnostics_stage_starting_vpn)
                    DiagnosticsStage.CHECKING_AFTER_VPN -> appText(R.string.diagnostics_stage_checking_after_vpn)
                    DiagnosticsStage.BUILDING_REPORT -> appText(R.string.diagnostics_stage_building_report)
                },
                summaryText = appText(R.string.diagnostics_summary_running)
            )
        )
    }

    private fun buildCheckItems(
        report: DiagnosticsReport,
        globalErrorCode: DiagnosticsErrorCode?,
        realDelay: RealDelayResult?
    ): List<DiagnosticsCheckItem> {
        val testsById = report.tests.afterVpn.associateBy { it.id }
        val fallbackStage = report.summary.failedStage

        return listOf(
            buildResourceCheckItem(appText(R.string.diagnostics_target_youtube), testsById["youtube_check"], globalErrorCode, fallbackStage),
            buildResourceCheckItem(appText(R.string.diagnostics_target_instagram), testsById["instagram_check"], globalErrorCode, fallbackStage),
            buildResourceCheckItem(appText(R.string.diagnostics_target_telegram), testsById["telegram_check"], globalErrorCode, fallbackStage),
            buildResourceCheckItem(appText(R.string.diagnostics_target_whatsapp), testsById["whatsapp_check"], globalErrorCode, fallbackStage),
            buildRealDelayCheckItem(realDelay, report.realDelay, globalErrorCode, fallbackStage)
        )
    }

    private fun buildResourceCheckItem(
        title: String,
        test: DiagnosticsTestResult?,
        fallbackErrorCode: DiagnosticsErrorCode?,
        fallbackStage: String?
    ): DiagnosticsCheckItem {
        if (test == null) {
            return if (fallbackErrorCode != null) {
                DiagnosticsCheckItem(
                    title = title,
                    state = DiagnosticsCheckState.FAILED,
                    primaryText = shortReason(fallbackErrorCode),
                    detailText = stageLabel(fallbackStage)
                )
            } else {
                DiagnosticsCheckItem(title, DiagnosticsCheckState.IDLE, appText(R.string.diagnostics_item_no_data))
            }
        }

        return if (test.success) {
            DiagnosticsCheckItem(title, DiagnosticsCheckState.SUCCESS, appText(R.string.diagnostics_item_available))
        } else {
            val errorCode = test.errorCode?.let { runCatching { DiagnosticsErrorCode.valueOf(it) }.getOrNull() }
                ?: DiagnosticsErrorCode.UNKNOWN
            DiagnosticsCheckItem(
                title = title,
                state = DiagnosticsCheckState.FAILED,
                primaryText = shortReason(errorCode),
                detailText = stageLabel(test.errorStage)
            )
        }
    }

    private fun buildRealDelayCheckItem(
        realDelay: RealDelayResult?,
        storedRealDelay: DiagnosticsRealDelay?,
        fallbackErrorCode: DiagnosticsErrorCode?,
        fallbackStage: String?
    ): DiagnosticsCheckItem {
        val effectiveRealDelay = realDelay ?: storedRealDelay?.toUiRealDelay()
        return when {
            effectiveRealDelay != null && effectiveRealDelay.success -> DiagnosticsCheckItem(
                title = appText(R.string.diagnostics_target_real_delay),
                state = DiagnosticsCheckState.SUCCESS,
                primaryText = effectiveRealDelay.primaryText
            )

            effectiveRealDelay != null -> DiagnosticsCheckItem(
                title = appText(R.string.diagnostics_target_real_delay),
                state = DiagnosticsCheckState.FAILED,
                primaryText = effectiveRealDelay.primaryText,
                detailText = effectiveRealDelay.detailText
            )

            fallbackErrorCode != null -> DiagnosticsCheckItem(
                title = appText(R.string.diagnostics_target_real_delay),
                state = DiagnosticsCheckState.FAILED,
                primaryText = shortReason(fallbackErrorCode),
                detailText = stageLabel(fallbackStage)
            )

            else -> DiagnosticsCheckItem(
                title = appText(R.string.diagnostics_target_real_delay),
                state = DiagnosticsCheckState.IDLE,
                primaryText = appText(R.string.diagnostics_item_no_data)
            )
        }
    }

    private fun shortReason(errorCode: DiagnosticsErrorCode): String {
        return when (errorCode) {
            DiagnosticsErrorCode.NO_BASE_NETWORK -> appText(R.string.diagnostics_reason_no_internet)
            DiagnosticsErrorCode.DNS_FAILURE -> appText(R.string.diagnostics_reason_dns_unavailable)
            DiagnosticsErrorCode.TCP_CONNECT_FAILURE -> appText(R.string.diagnostics_reason_server_unavailable)
            DiagnosticsErrorCode.TLS_FAILURE -> appText(R.string.diagnostics_reason_tls_error)
            DiagnosticsErrorCode.HTTP_FAILURE,
            DiagnosticsErrorCode.HTTP_RATE_LIMIT -> appText(R.string.diagnostics_reason_http_error)

            DiagnosticsErrorCode.TIMEOUT -> appText(R.string.diagnostics_reason_timeout)
            DiagnosticsErrorCode.RESOURCE_BLOCKED,
            DiagnosticsErrorCode.UNREACHABLE -> appText(R.string.diagnostics_reason_resource_unavailable)

            DiagnosticsErrorCode.LOCAL_PROXY_DISABLED -> appText(R.string.diagnostics_error_local_proxy_disabled)
            DiagnosticsErrorCode.OTHER_VPN_ACTIVE -> appText(R.string.diagnostics_error_other_vpn_active)
            DiagnosticsErrorCode.VPN_NOT_RUNNING -> appText(R.string.diagnostics_error_vpn_not_running)
            DiagnosticsErrorCode.START_FAILED -> appText(R.string.diagnostics_error_start_failed)
            DiagnosticsErrorCode.VPN_CONNECT_TIMEOUT -> appText(R.string.diagnostics_error_vpn_connect_timeout)
            DiagnosticsErrorCode.VPN_PERMISSION_DENIED -> appText(R.string.diagnostics_error_vpn_permission_denied)
            DiagnosticsErrorCode.NO_SELECTED_SERVER -> appText(R.string.diagnostics_error_no_selected_server)
            DiagnosticsErrorCode.GEO_FILES_MISSING -> appText(R.string.geo_files_error_missing)
            DiagnosticsErrorCode.GEO_DOWNLOAD_FAILED -> appText(R.string.geo_files_error_download_failed)
            DiagnosticsErrorCode.ROUTING_ASSETS_MISSING -> appText(R.string.routing_error_assets_missing)
            DiagnosticsErrorCode.ROUTING_RULES_MISSING -> appText(R.string.routing_error_rules_missing)
            DiagnosticsErrorCode.FULL_MODE_NOT_ALLOWED_WHILE_VPN_ON,
            DiagnosticsErrorCode.UNKNOWN -> appText(R.string.diagnostics_reason_unknown)
        }
    }

    private fun stageLabel(stage: String?): String? {
        return when (stage) {
            "dns" -> appText(R.string.diagnostics_stage_label_dns)
            "tcp" -> appText(R.string.diagnostics_stage_label_tcp)
            "tls" -> appText(R.string.diagnostics_stage_label_tls)
            "http" -> appText(R.string.diagnostics_stage_label_http)
            "proxy" -> appText(R.string.diagnostics_stage_label_proxy)
            "vpn_start" -> appText(R.string.diagnostics_stage_label_vpn_start)
            else -> null
        }
    }

    private fun defaultChecks(): List<DiagnosticsCheckItem> {
        return listOf(
            DiagnosticsCheckItem(appText(R.string.diagnostics_target_youtube), DiagnosticsCheckState.IDLE, appText(R.string.diagnostics_item_no_data)),
            DiagnosticsCheckItem(appText(R.string.diagnostics_target_instagram), DiagnosticsCheckState.IDLE, appText(R.string.diagnostics_item_no_data)),
            DiagnosticsCheckItem(appText(R.string.diagnostics_target_telegram), DiagnosticsCheckState.IDLE, appText(R.string.diagnostics_item_no_data)),
            DiagnosticsCheckItem(appText(R.string.diagnostics_target_whatsapp), DiagnosticsCheckState.IDLE, appText(R.string.diagnostics_item_no_data)),
            DiagnosticsCheckItem(appText(R.string.diagnostics_target_real_delay), DiagnosticsCheckState.IDLE, appText(R.string.diagnostics_item_no_data))
        )
    }

    private fun appText(resId: Int, vararg args: Any): String {
        return getApplication<AngApplication>().getString(resId, *args)
    }

    private fun updateServiceRunningState(isRunning: Boolean) {
        serviceRunningState = isRunning
        serviceStateEvents.tryEmit(isRunning)
    }

    private fun requestServiceState() {
        MessageUtil.sendMsg2Service(getApplication(), AppConfig.MSG_REGISTER_CLIENT, "")
    }

    private suspend fun resolveVpnActiveForDiagnostics(): Boolean {
        if (CoreServiceManager.isRunning()) {
            updateServiceRunningState(true)
            return true
        }

        val knownState = serviceRunningState
        if (knownState != null) {
            return knownState
        }

        requestServiceState()
        val resolvedState = withTimeoutOrNull(1_000L) {
            serviceStateEvents.filterNotNull().first()
        }
        return resolvedState == true || CoreServiceManager.isRunning()
    }

    private fun DiagnosticsScreenState?.orDefault(): DiagnosticsScreenState {
        return this ?: DiagnosticsScreenState(checks = defaultChecks())
    }

}

data class DiagnosticsScreenState(
    val isRunning: Boolean = false,
    val summaryText: String = "",
    val stageText: String? = null,
    val checks: List<DiagnosticsCheckItem> = emptyList(),
    val canCopyReport: Boolean = false,
    val canSendReport: Boolean = false,
    val reportJson: String? = null
)

data class DiagnosticsCheckItem(
    val title: String,
    val state: DiagnosticsCheckState,
    val primaryText: String,
    val detailText: String? = null
)

enum class DiagnosticsCheckState {
    IDLE,
    SUCCESS,
    FAILED
}

sealed interface DiagnosticsScreenEffect {
    data object RequestVpnPermission : DiagnosticsScreenEffect
}

private data class RealDelayResult(
    val success: Boolean,
    val primaryText: String,
    val detailText: String?,
    val latencyMs: Long?,
    val reportMessage: String?,
    val rawOutput: String?
)

private fun RealDelayResult.toReportModel(): DiagnosticsRealDelay {
    return DiagnosticsRealDelay(
        success = success,
        latencyMs = latencyMs,
        message = reportMessage,
        rawOutput = rawOutput
    )
}

private fun DiagnosticsRealDelay.toUiRealDelay(): RealDelayResult {
    return if (success) {
        RealDelayResult(
            success = true,
            primaryText = latencyMs?.let { "$it ms" } ?: (message ?: rawOutput ?: ""),
            detailText = null,
            latencyMs = latencyMs,
            reportMessage = message,
            rawOutput = rawOutput
        )
    } else {
        RealDelayResult(
            success = false,
            primaryText = message ?: "Server unavailable",
            detailText = null,
            latencyMs = latencyMs,
            reportMessage = message,
            rawOutput = rawOutput
        )
    }
}
