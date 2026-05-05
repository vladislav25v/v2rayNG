package com.v2ray.ang.diagnostics

import android.content.Context
import android.os.Build
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.routing.RoutingModeManager
import com.v2ray.ang.util.JsonUtil
import java.time.Instant
import java.util.UUID

class DiagnosticsOrchestrator(
    private val context: Context,
    private val environmentChecker: DiagnosticsEnvironmentChecker = DiagnosticsEnvironmentChecker(context),
    private val resourceChecker: DiagnosticsResourceChecker = DiagnosticsResourceChecker(),
    private val reportStore: DiagnosticsReportStore = DiagnosticsReportStore(context),
    private val errorNormalizer: DiagnosticsErrorNormalizer = DiagnosticsErrorNormalizer()
) {
    suspend fun runPostVpnDiagnostics(
        isVpnRunningHint: Boolean,
        onStageChanged: (DiagnosticsStage) -> Unit
    ): DiagnosticsRunArtifacts {
        val reportId = UUID.randomUUID().toString()
        val createdAt = Instant.now().toString()
        val networkInfo = environmentChecker.collectNetworkInfo()
        val vpnActive = isVpnConsideredActive(isVpnRunningHint)
        val vpnState = if (vpnActive) DiagnosticsVpnState.CONNECTED else DiagnosticsVpnState.DISCONNECTED
        val vpnInfo = environmentChecker.buildVpnInfo(
            initialState = vpnState,
            finalState = vpnState
        )
        val configInfo = environmentChecker.buildConfigInfo()

        onStageChanged(DiagnosticsStage.CHECKING_ENVIRONMENT)
        if (!vpnActive) {
            return finalizeRun(
                mode = DiagnosticsMode.POST_VPN,
                reportId = reportId,
                createdAt = createdAt,
                networkInfo = networkInfo,
                vpnInfo = vpnInfo.copy(finalState = DiagnosticsVpnState.DISCONNECTED.reportValue),
                configInfo = configInfo,
                issue = DiagnosticsIssue(DiagnosticsErrorCode.VPN_NOT_RUNNING, "environment")
            )
        }

        RoutingModeManager.validateCurrentMode(context)?.let { routingIssue ->
            return finalizeRun(
                mode = DiagnosticsMode.POST_VPN,
                reportId = reportId,
                createdAt = createdAt,
                networkInfo = networkInfo,
                vpnInfo = vpnInfo,
                configInfo = configInfo,
                issue = DiagnosticsIssue(routingIssue.errorCode, "routing", routingIssue.message)
            )
        }

        if (!isLocalProxyEnabled()) {
            return finalizeRun(
                mode = DiagnosticsMode.POST_VPN,
                reportId = reportId,
                createdAt = createdAt,
                networkInfo = networkInfo,
                vpnInfo = vpnInfo,
                configInfo = configInfo,
                issue = DiagnosticsIssue(DiagnosticsErrorCode.LOCAL_PROXY_DISABLED, "environment")
            )
        }

        onStageChanged(DiagnosticsStage.CHECKING_AFTER_VPN)
        val afterTests = resourceChecker.checkTargets(
            targets = DiagnosticsTargets.afterVpn,
            stage = "after_vpn",
            useProxy = true
        )
        return finalizeRun(
            mode = DiagnosticsMode.POST_VPN,
            reportId = reportId,
            createdAt = createdAt,
            networkInfo = networkInfo,
            vpnInfo = vpnInfo,
            configInfo = configInfo,
            afterTests = afterTests
        )
    }

    suspend fun prepareFullDiagnostics(
        onStageChanged: (DiagnosticsStage) -> Unit
    ): DiagnosticsPreparationResult {
        val reportId = UUID.randomUUID().toString()
        val createdAt = Instant.now().toString()
        val networkInfo = environmentChecker.collectNetworkInfo()
        val vpnInfo = environmentChecker.buildVpnInfo(
            initialState = DiagnosticsVpnState.DISCONNECTED,
            finalState = DiagnosticsVpnState.DISCONNECTED
        )
        val configInfo = environmentChecker.buildConfigInfo()

        onStageChanged(DiagnosticsStage.CHECKING_ENVIRONMENT)
        if (CoreServiceManager.isRunning()) {
            return DiagnosticsPreparationResult.Completed(
                finalizeRun(
                    mode = DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS,
                    reportId = reportId,
                    createdAt = createdAt,
                    networkInfo = networkInfo,
                    vpnInfo = vpnInfo.copy(
                        initialState = DiagnosticsVpnState.CONNECTED.reportValue,
                        finalState = DiagnosticsVpnState.CONNECTED.reportValue
                    ),
                    configInfo = configInfo,
                    issue = DiagnosticsIssue(DiagnosticsErrorCode.FULL_MODE_NOT_ALLOWED_WHILE_VPN_ON, "environment")
                )
            )
        }

        if (environmentChecker.isVpnTransportActive()) {
            return DiagnosticsPreparationResult.Completed(
                finalizeRun(
                    mode = DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS,
                    reportId = reportId,
                    createdAt = createdAt,
                    networkInfo = networkInfo,
                    vpnInfo = vpnInfo,
                    configInfo = configInfo,
                    issue = DiagnosticsIssue(DiagnosticsErrorCode.OTHER_VPN_ACTIVE, "environment")
                )
            )
        }

        if (MmkvManager.getSelectServer().isNullOrBlank()) {
            return DiagnosticsPreparationResult.Completed(
                finalizeRun(
                    mode = DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS,
                    reportId = reportId,
                    createdAt = createdAt,
                    networkInfo = networkInfo,
                    vpnInfo = vpnInfo,
                    configInfo = configInfo,
                    issue = DiagnosticsIssue(DiagnosticsErrorCode.NO_SELECTED_SERVER, "environment")
                )
            )
        }

        if (!isLocalProxyEnabled()) {
            return DiagnosticsPreparationResult.Completed(
                finalizeRun(
                    mode = DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS,
                    reportId = reportId,
                    createdAt = createdAt,
                    networkInfo = networkInfo,
                    vpnInfo = vpnInfo,
                    configInfo = configInfo,
                    issue = DiagnosticsIssue(DiagnosticsErrorCode.LOCAL_PROXY_DISABLED, "environment")
                )
            )
        }

        RoutingModeManager.validateCurrentMode(context)?.let { routingIssue ->
            return DiagnosticsPreparationResult.Completed(
                finalizeRun(
                    mode = DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS,
                    reportId = reportId,
                    createdAt = createdAt,
                    networkInfo = networkInfo,
                    vpnInfo = vpnInfo,
                    configInfo = configInfo,
                    issue = DiagnosticsIssue(routingIssue.errorCode, "routing", routingIssue.message)
                )
            )
        }

        if (!networkInfo.isConnected) {
            return DiagnosticsPreparationResult.Completed(
                finalizeRun(
                    mode = DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS,
                    reportId = reportId,
                    createdAt = createdAt,
                    networkInfo = networkInfo,
                    vpnInfo = vpnInfo,
                    configInfo = configInfo,
                    issue = DiagnosticsIssue(DiagnosticsErrorCode.NO_BASE_NETWORK, "environment")
                )
            )
        }

        onStageChanged(DiagnosticsStage.CHECKING_BEFORE_VPN)
        val beforeTests = resourceChecker.checkTargets(
            targets = DiagnosticsTargets.beforeVpn,
            stage = "before_vpn",
            useProxy = false
        )
        if (beforeTests.none { it.success }) {
            return DiagnosticsPreparationResult.Completed(
                finalizeRun(
                    mode = DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS,
                    reportId = reportId,
                    createdAt = createdAt,
                    networkInfo = networkInfo,
                    vpnInfo = vpnInfo,
                    configInfo = configInfo,
                    beforeTests = beforeTests,
                    issue = DiagnosticsIssue(DiagnosticsErrorCode.NO_BASE_NETWORK, "before_vpn")
                )
            )
        }

        return DiagnosticsPreparationResult.Ready(
            DiagnosticsPendingFullMode(
                reportId = reportId,
                createdAt = createdAt,
                networkInfo = networkInfo,
                vpnInfo = vpnInfo,
                configInfo = configInfo,
                beforeTests = beforeTests,
                beforeVpnPartialFailure = beforeTests.any { !it.success }
            )
        )
    }

    suspend fun continueFullDiagnostics(
        pending: DiagnosticsPendingFullMode,
        onStageChanged: (DiagnosticsStage) -> Unit,
        awaitVpnStart: suspend () -> DiagnosticsVpnStartResult
    ): DiagnosticsRunArtifacts {
        onStageChanged(DiagnosticsStage.STARTING_VPN)
        CoreServiceManager.startVService(context)

        return when (awaitVpnStart()) {
            DiagnosticsVpnStartResult.CONNECTED -> {
                onStageChanged(DiagnosticsStage.CHECKING_AFTER_VPN)
                val afterTests = resourceChecker.checkTargets(
                    targets = DiagnosticsTargets.afterVpn,
                    stage = "after_vpn",
                    useProxy = true
                )
                finalizeRun(
                    mode = DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS,
                    reportId = pending.reportId,
                    createdAt = pending.createdAt,
                    networkInfo = pending.networkInfo,
                    vpnInfo = pending.vpnInfo.copy(finalState = DiagnosticsVpnState.CONNECTED.reportValue),
                    configInfo = pending.configInfo,
                    beforeTests = pending.beforeTests,
                    afterTests = afterTests,
                    beforeVpnPartialFailure = pending.beforeVpnPartialFailure
                )
            }

            DiagnosticsVpnStartResult.START_FAILED -> finalizeRun(
                mode = DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS,
                reportId = pending.reportId,
                createdAt = pending.createdAt,
                networkInfo = pending.networkInfo,
                vpnInfo = pending.vpnInfo.copy(finalState = DiagnosticsVpnState.FAILED.reportValue),
                configInfo = pending.configInfo,
                beforeTests = pending.beforeTests,
                beforeVpnPartialFailure = pending.beforeVpnPartialFailure,
                issue = DiagnosticsIssue(DiagnosticsErrorCode.START_FAILED, "vpn_start")
            )

            DiagnosticsVpnStartResult.TIMEOUT -> finalizeRun(
                mode = DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS,
                reportId = pending.reportId,
                createdAt = pending.createdAt,
                networkInfo = pending.networkInfo,
                vpnInfo = pending.vpnInfo.copy(finalState = DiagnosticsVpnState.TIMEOUT.reportValue),
                configInfo = pending.configInfo,
                beforeTests = pending.beforeTests,
                beforeVpnPartialFailure = pending.beforeVpnPartialFailure,
                issue = DiagnosticsIssue(DiagnosticsErrorCode.VPN_CONNECT_TIMEOUT, "vpn_start")
            )
        }
    }

    fun failFullDiagnosticsBecausePermissionDenied(
        pending: DiagnosticsPendingFullMode
    ): DiagnosticsRunArtifacts {
        return finalizeRun(
            mode = DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS,
            reportId = pending.reportId,
            createdAt = pending.createdAt,
            networkInfo = pending.networkInfo,
            vpnInfo = pending.vpnInfo.copy(finalState = DiagnosticsVpnState.FAILED.reportValue),
            configInfo = pending.configInfo,
            beforeTests = pending.beforeTests,
            beforeVpnPartialFailure = pending.beforeVpnPartialFailure,
            issue = DiagnosticsIssue(DiagnosticsErrorCode.VPN_PERMISSION_DENIED, "vpn_start")
        )
    }

    fun createIssueReport(issue: DiagnosticsIssue): DiagnosticsRunArtifacts {
        val reportId = UUID.randomUUID().toString()
        val createdAt = Instant.now().toString()
        val networkInfo = environmentChecker.collectNetworkInfo()
        val vpnState = if (CoreServiceManager.isRunning() || environmentChecker.isVpnTransportActive()) {
            DiagnosticsVpnState.CONNECTED
        } else {
            DiagnosticsVpnState.DISCONNECTED
        }
        return finalizeRun(
            mode = DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS,
            reportId = reportId,
            createdAt = createdAt,
            networkInfo = networkInfo,
            vpnInfo = environmentChecker.buildVpnInfo(
                initialState = vpnState,
                finalState = vpnState
            ),
            configInfo = environmentChecker.buildConfigInfo(),
            issue = issue
        )
    }

    private fun finalizeRun(
        mode: DiagnosticsMode,
        reportId: String,
        createdAt: String,
        networkInfo: DiagnosticsNetworkInfo,
        vpnInfo: DiagnosticsVpnInfo,
        configInfo: DiagnosticsConfigInfo,
        beforeTests: List<DiagnosticsTestResult> = emptyList(),
        afterTests: List<DiagnosticsTestResult> = emptyList(),
        beforeVpnPartialFailure: Boolean = beforeTests.any { !it.success },
        issue: DiagnosticsIssue? = null
    ): DiagnosticsRunArtifacts {
        val firstAfterFailure = afterTests.firstOrNull { !it.success }
        val firstBeforeFailure = beforeTests.firstOrNull { !it.success }
        val probableError = issue?.errorCode
            ?: firstAfterFailure?.errorCode?.let { DiagnosticsErrorCode.valueOf(it) }
            ?: firstBeforeFailure?.errorCode?.let { DiagnosticsErrorCode.valueOf(it) }
        val failedStage = issue?.errorStage ?: firstAfterFailure?.stage ?: firstBeforeFailure?.stage
        val success = issue == null && firstAfterFailure == null && firstBeforeFailure == null
        val humanMessage = buildHumanMessage(mode, success, issue, firstBeforeFailure, firstAfterFailure)

        val report = DiagnosticsReport(
            schemaVersion = 2,
            reportId = reportId,
            createdAt = createdAt,
            mode = mode.reportValue,
            manualTrigger = true,
            reportStatus = DiagnosticsReportStatus.COMPLETED.reportValue,
            redacted = true,
            app = DiagnosticsAppInfo(
                version = BuildConfig.VERSION_NAME,
                versionCode = BuildConfig.VERSION_CODE,
                distribution = BuildConfig.DISTRIBUTION
            ),
            device = DiagnosticsDeviceInfo(
                manufacturer = Build.MANUFACTURER,
                model = Build.MODEL,
                androidVersion = Build.VERSION.RELEASE,
                sdkInt = Build.VERSION.SDK_INT
            ),
            network = networkInfo,
            backendConfigVersion = environmentChecker.getBackendConfigVersion(),
            selectedProfile = environmentChecker.buildSelectedProfileInfo(),
            vpn = vpnInfo,
            config = configInfo,
            tests = DiagnosticsTests(
                beforeVpn = beforeTests,
                afterVpn = afterTests
            ),
            summary = DiagnosticsSummary(
                success = success,
                failedStage = failedStage,
                probableReasonCode = probableError?.name,
                humanMessage = humanMessage,
                beforeVpnPartialFailure = beforeVpnPartialFailure
            )
        )

        val reportJson = JsonUtil.toJsonPretty(report) ?: JsonUtil.toJson(report)
        val reportPath = reportStore.save(reportId, createdAt, reportJson)
        return DiagnosticsRunArtifacts(
            report = report,
            reportJson = reportJson,
            reportPath = reportPath,
            humanMessage = humanMessage,
            success = success,
            errorCode = probableError
        )
    }

    private fun buildHumanMessage(
        mode: DiagnosticsMode,
        success: Boolean,
        issue: DiagnosticsIssue?,
        firstBeforeFailure: DiagnosticsTestResult?,
        firstAfterFailure: DiagnosticsTestResult?
    ): String {
        if (issue != null) {
            return errorNormalizer.toHumanMessage(
                context,
                issue.errorCode,
                firstAfterFailure?.resource ?: firstBeforeFailure?.resource
            )
        }
        if (success) {
            return when (mode) {
                DiagnosticsMode.POST_VPN -> context.getString(R.string.diagnostics_result_post_vpn_success)
                DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS -> context.getString(R.string.diagnostics_result_full_success)
            }
        }
        if (firstAfterFailure != null) {
            return errorNormalizer.toHumanMessage(
                context,
                DiagnosticsErrorCode.valueOf(firstAfterFailure.errorCode ?: DiagnosticsErrorCode.UNKNOWN.name),
                firstAfterFailure.resource
            )
        }
        if (firstBeforeFailure != null) {
            val resourceName = firstBeforeFailure.resource.replaceFirstChar {
                if (it.isLowerCase()) it.titlecase() else it.toString()
            }
            return context.getString(R.string.diagnostics_result_before_partial_failure, resourceName)
        }
        return context.getString(R.string.diagnostics_error_unknown)
    }

    private fun isLocalProxyEnabled(): Boolean {
        return if (SettingsManager.isVpnMode() && SettingsManager.isUsingHevTun()) {
            true
        } else {
            MmkvManager.decodeSettingsBool(AppConfig.PREF_ENABLE_LOCAL_PROXY, true)
        }
    }

    private fun isVpnConsideredActive(isVpnRunningHint: Boolean): Boolean {
        return isVpnRunningHint || CoreServiceManager.isRunning() || environmentChecker.isVpnTransportActive()
    }
}
