package com.v2ray.ang.diagnostics

import android.content.Context
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.backendconfig.apply.BackendConfigIds
import com.v2ray.ang.backendconfig.storage.BackendConfigStateStore
import com.v2ray.ang.dto.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.util.JsonUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

data class NodeHealthRecoveryOutcome(
    val artifacts: DiagnosticsRunArtifacts,
    val keepVpnActive: Boolean
)

data class NodeHealthUploadResult(
    val attempted: Boolean,
    val success: Boolean
)

internal class NodeHealthDiagnosticsRunner(
    private val context: Context,
    private val resourceChecker: DiagnosticsResourceChecker = DiagnosticsResourceChecker(),
    private val reportStore: DiagnosticsReportStore = DiagnosticsReportStore(context),
    private val uploader: NodeHealthReportUploader = NodeHealthReportUploader(context)
) {
    suspend fun maybeRecover(
        artifacts: DiagnosticsRunArtifacts,
        initialRealDelay: DiagnosticsRealDelay?,
        autoUpload: Boolean,
        onStageChanged: (DiagnosticsStage) -> Unit,
        awaitVpnStart: suspend () -> DiagnosticsVpnStartResult,
        stopActiveVpn: suspend () -> Unit,
        measureRealDelay: suspend () -> DiagnosticsRealDelay
    ): NodeHealthRecoveryOutcome? {
        if (!shouldRunNodeIteration(artifacts.report, initialRealDelay)) {
            return null
        }

        val selectedProfile = artifacts.report.selectedProfile ?: return null
        val originalSelectedGuid = selectedProfile.guid
        val candidates = resolveCandidates(selectedProfile.guid)
        if (candidates.isEmpty()) {
            return null
        }

        val attempts = mutableListOf<DiagnosticsNodeAttempt>()
        var finalAfterTests = artifacts.report.tests.afterVpn
        var finalRealDelay = initialRealDelay
        var workingNode: NodeCandidate? = null

        for (candidate in candidates) {
            stopActiveVpn()
            MmkvManager.setSelectServer(candidate.localGuid)
            onStageChanged(DiagnosticsStage.STARTING_VPN)
            com.v2ray.ang.core.CoreServiceManager.startVService(context, candidate.localGuid, suppressUserToast = true)

            when (awaitVpnStart()) {
                DiagnosticsVpnStartResult.CONNECTED -> {
                    onStageChanged(DiagnosticsStage.CHECKING_AFTER_VPN)
                    val afterTests = resourceChecker.checkTargets(
                        targets = DiagnosticsTargets.afterVpn,
                        stage = "after_vpn",
                        useProxy = true
                    )
                    val realDelay = measureRealDelay()
                    val successCount = afterTests.count { it.success }
                    val success = successCount > 0 || realDelay.success
                    val firstFailure = afterTests.firstOrNull { !it.success }

                    attempts += DiagnosticsNodeAttempt(
                        backendServerId = candidate.backendServerId,
                        localGuid = candidate.localGuid,
                        remarks = candidate.remarks,
                        host = candidate.host,
                        port = candidate.port,
                        success = success,
                        postVpnSuccessCount = successCount,
                        realDelaySuccess = realDelay.success,
                        errorCode = if (success) null else firstFailure?.errorCode ?: DiagnosticsErrorCode.UNREACHABLE.name,
                        errorStage = if (success) null else firstFailure?.errorStage ?: "after_vpn"
                    )

                    finalAfterTests = afterTests
                    finalRealDelay = realDelay
                    if (success) {
                        workingNode = candidate
                        break
                    }
                }

                DiagnosticsVpnStartResult.START_FAILED -> {
                    attempts += DiagnosticsNodeAttempt(
                        backendServerId = candidate.backendServerId,
                        localGuid = candidate.localGuid,
                        remarks = candidate.remarks,
                        host = candidate.host,
                        port = candidate.port,
                        success = false,
                        postVpnSuccessCount = 0,
                        realDelaySuccess = false,
                        errorCode = DiagnosticsErrorCode.START_FAILED.name,
                        errorStage = "vpn_start"
                    )
                }

                DiagnosticsVpnStartResult.TIMEOUT -> {
                    attempts += DiagnosticsNodeAttempt(
                        backendServerId = candidate.backendServerId,
                        localGuid = candidate.localGuid,
                        remarks = candidate.remarks,
                        host = candidate.host,
                        port = candidate.port,
                        success = false,
                        postVpnSuccessCount = 0,
                        realDelaySuccess = false,
                        errorCode = DiagnosticsErrorCode.VPN_CONNECT_TIMEOUT.name,
                        errorStage = "vpn_start"
                    )
                }
            }
        }

        val failedNodeIds = attempts.filterNot { it.success }.map { it.backendServerId }
        val recoveredBySwitch = workingNode != null
        if (!recoveredBySwitch) {
            stopActiveVpn()
            MmkvManager.setSelectServer(originalSelectedGuid)
        }

        val updatedReport = artifacts.report.copy(
            vpn = artifacts.report.vpn.copy(
                finalState = if (recoveredBySwitch) {
                    DiagnosticsVpnState.CONNECTED.reportValue
                } else {
                    DiagnosticsVpnState.FAILED.reportValue
                }
            ),
            tests = artifacts.report.tests.copy(afterVpn = finalAfterTests),
            realDelay = finalRealDelay,
            nodeIteration = DiagnosticsNodeIteration(
                triggered = true,
                recoveredBySwitch = recoveredBySwitch,
                workingNodeId = workingNode?.backendServerId,
                workingNodeGuid = workingNode?.localGuid,
                failedNodeIds = failedNodeIds,
                attempts = attempts
            ),
            summary = artifacts.report.summary.copy(
                success = recoveredBySwitch,
                failedStage = if (recoveredBySwitch) null else attempts.firstOrNull { !it.success }?.errorStage,
                probableReasonCode = if (recoveredBySwitch) null else attempts.firstOrNull { !it.success }?.errorCode,
                humanMessage = if (recoveredBySwitch) {
                    context.getString(R.string.diagnostics_result_node_switch_success)
                } else {
                    context.getString(R.string.diagnostics_result_all_nodes_failed)
                }
            )
        )

        val reportJson = JsonUtil.toJsonPretty(updatedReport) ?: JsonUtil.toJson(updatedReport)
        val reportPath = reportStore.save(updatedReport.reportId, updatedReport.createdAt, reportJson) ?: artifacts.reportPath
        val updatedArtifacts = artifacts.copy(
            report = updatedReport,
            reportJson = reportJson,
            reportPath = reportPath,
            humanMessage = updatedReport.summary.humanMessage,
            success = recoveredBySwitch,
            errorCode = if (recoveredBySwitch) null else DiagnosticsErrorCode.UNREACHABLE
        )

        if (autoUpload) {
            uploader.enqueueAndUpload(updatedReport, includeDiagnosticsReport = false)
        }
        return NodeHealthRecoveryOutcome(
            artifacts = updatedArtifacts,
            keepVpnActive = recoveredBySwitch
        )
    }

    suspend fun uploadReportManually(report: DiagnosticsReport): NodeHealthUploadResult {
        return uploader.enqueueAndUpload(
            report = report,
            includeDiagnosticsReport = true
        )
    }

    private fun shouldRunNodeIteration(
        report: DiagnosticsReport,
        initialRealDelay: DiagnosticsRealDelay?
    ): Boolean {
        val selectedProfile = report.selectedProfile ?: return false
        if (selectedProfile.configType != EConfigType.POLICYGROUP.name) {
            return false
        }
        if (!isBaseInternetConfirmed(report)) {
            return false
        }
        val afterSuccessCount = report.tests.afterVpn.count { it.success }
        return afterSuccessCount == 0 && initialRealDelay?.success != true
    }

    private fun isBaseInternetConfirmed(report: DiagnosticsReport): Boolean {
        return when (report.mode) {
            DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS.reportValue -> report.tests.beforeVpn.any { it.success }
            else -> report.network.isConnected || report.network.hasValidatedInternet
        }
    }

    private fun resolveCandidates(selectedPolicyGuid: String): List<NodeCandidate> {
        val policyProfile = MmkvManager.decodeServerConfig(selectedPolicyGuid) ?: return emptyList()
        if (policyProfile.configType != EConfigType.POLICYGROUP) {
            return emptyList()
        }

        return MmkvManager.decodeAllServerList()
            .asSequence()
            .filter { it != selectedPolicyGuid }
            .mapNotNull { guid -> MmkvManager.decodeServerConfig(guid)?.let { profile -> guid to profile } }
            .filter { (_, profile) ->
                val subscriptionId = policyProfile.policyGroupSubscriptionId
                subscriptionId.isNullOrBlank() || profile.subscriptionId == subscriptionId
            }
            .filter { (_, profile) ->
                val filter = policyProfile.policyGroupFilter
                if (filter.isNullOrBlank()) {
                    true
                } else {
                    runCatching { Regex(filter).containsMatchIn(profile.remarks) }
                        .getOrElse { profile.remarks.contains(filter) }
                }
            }
            .filter { (_, profile) ->
                profile.configType != EConfigType.POLICYGROUP && profile.configType != EConfigType.CUSTOM
            }
            .mapNotNull { (guid, profile) -> toNodeCandidate(guid, profile) }
            .toList()
    }

    private fun toNodeCandidate(guid: String, profile: ProfileItem): NodeCandidate? {
        val backendServerId = BackendConfigIds.parseServerId(guid) ?: return null
        return NodeCandidate(
            backendServerId = backendServerId,
            localGuid = guid,
            remarks = profile.remarks,
            host = profile.server,
            port = profile.serverPort?.toIntOrNull()
        )
    }

    private data class NodeCandidate(
        val backendServerId: String,
        val localGuid: String,
        val remarks: String,
        val host: String?,
        val port: Int?
    )
}

internal class NodeHealthReportUploader(
    private val context: Context,
    private val pendingStore: NodeHealthPendingStore = NodeHealthPendingStore(context),
    private val backendConfigStateStore: BackendConfigStateStore = BackendConfigStateStore(),
    private val httpApi: NodeHealthReportHttpApi = NodeHealthReportHttpApi()
) {
    suspend fun enqueueAndUpload(
        report: DiagnosticsReport,
        includeDiagnosticsReport: Boolean
    ): NodeHealthUploadResult {
        val featureState = backendConfigStateStore.getFeatureState()
        if (featureState?.reportUploadEnabled != true) {
            return NodeHealthUploadResult(attempted = false, success = false)
        }

        val nodeIteration = report.nodeIteration
            ?: return NodeHealthUploadResult(attempted = false, success = false)
        if (nodeIteration.failedNodeIds.isEmpty()) {
            return NodeHealthUploadResult(attempted = false, success = false)
        }

        val payload = NodeHealthReportPayload(
            reportId = report.reportId,
            createdAt = report.createdAt,
            appVersion = report.app.version,
            appVersionCode = report.app.versionCode,
            distribution = report.app.distribution,
            device = report.device,
            network = report.network,
            backendConfigVersion = report.backendConfigVersion,
            selectedProfile = report.selectedProfile,
            nodeIteration = nodeIteration,
            diagnosticsReport = if (includeDiagnosticsReport) report else null
        )
        val payloadJson = JsonUtil.toJsonPretty(payload) ?: JsonUtil.toJson(payload)
        pendingStore.save(report.reportId, payloadJson)
        val success = flushPending()
        return NodeHealthUploadResult(attempted = true, success = success)
    }

    private suspend fun flushPending(): Boolean {
        val endpoint = BuildConfig.NODE_HEALTH_REPORT_URL.takeIf { it.isNotBlank() } ?: return false
        var allSucceeded = true
        pendingStore.listPending().forEach { file ->
            val json = runCatching { file.readText() }.getOrNull() ?: return@forEach
            val success = httpApi.post(endpoint, json)
            if (success) {
                pendingStore.delete(file)
            } else {
                allSucceeded = false
            }
        }
        return allSucceeded
    }
}

private data class NodeHealthReportPayload(
    val schemaVersion: Int = 1,
    val reportId: String,
    val createdAt: String,
    val appVersion: String,
    val appVersionCode: Int,
    val distribution: String,
    val device: DiagnosticsDeviceInfo,
    val network: DiagnosticsNetworkInfo,
    val backendConfigVersion: Int?,
    val selectedProfile: DiagnosticsSelectedProfile?,
    val nodeIteration: DiagnosticsNodeIteration,
    val diagnosticsReport: DiagnosticsReport? = null
)

internal class NodeHealthPendingStore(
    private val context: Context
) {
    fun save(reportId: String, payloadJson: String) {
        runCatching {
            val dir = File(context.filesDir, "node-health-pending")
            if (!dir.exists()) {
                dir.mkdirs()
            }
            File(dir, "$reportId.json").writeText(payloadJson)
        }
    }

    fun listPending(): List<File> {
        val dir = File(context.filesDir, "node-health-pending")
        return dir.listFiles { file -> file.isFile && file.name.endsWith(".json") }
            ?.sortedBy { it.lastModified() }
            .orEmpty()
    }

    fun delete(file: File) {
        runCatching { file.delete() }
    }
}

internal class NodeHealthReportHttpApi(
    private val client: OkHttpClient = OkHttpClient()
) {
    suspend fun post(url: String, payloadJson: String): Boolean {
        return withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url(url)
                    .post(payloadJson.toRequestBody("application/json".toMediaType()))
                    .build()
                client.newCall(request).execute().use { response ->
                    response.isSuccessful
                }
            }.getOrDefault(false)
        }
    }
}
