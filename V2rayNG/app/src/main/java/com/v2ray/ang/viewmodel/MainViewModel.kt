package com.v2ray.ang.viewmodel

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.backendconfig.BackendConfigMockLoader
import com.v2ray.ang.backendconfig.BackendConfigRepository
import com.v2ray.ang.backendconfig.model.BackendConfigSyncStatus
import com.v2ray.ang.backendconfig.storage.BackendConfigStateStore
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.diagnostics.DiagnosticsMode
import com.v2ray.ang.diagnostics.DiagnosticsOrchestrator
import com.v2ray.ang.diagnostics.DiagnosticsPendingFullMode
import com.v2ray.ang.diagnostics.DiagnosticsPreparationResult
import com.v2ray.ang.diagnostics.DiagnosticsRealDelay
import com.v2ray.ang.diagnostics.DiagnosticsReportStore
import com.v2ray.ang.diagnostics.DiagnosticsStage
import com.v2ray.ang.diagnostics.DiagnosticsUiEffect
import com.v2ray.ang.diagnostics.DiagnosticsUiState
import com.v2ray.ang.diagnostics.DiagnosticsVpnStartResult
import com.v2ray.ang.diagnostics.NodeHealthDiagnosticsRunner
import com.v2ray.ang.dto.GroupMapItem
import com.v2ray.ang.dto.ServersCache
import com.v2ray.ang.dto.SubscriptionCache
import com.v2ray.ang.dto.SubscriptionUpdateResult
import com.v2ray.ang.dto.TestServiceMessage
import com.v2ray.ang.extension.matchesPattern
import com.v2ray.ang.extension.serializable
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.SpeedtestManager
import com.v2ray.ang.routing.RoutingMode
import com.v2ray.ang.routing.RoutingModeApplyResult
import com.v2ray.ang.routing.RoutingModeManager
import com.v2ray.ang.ui.main.MainScreenEffect
import com.v2ray.ang.ui.main.MainScreenTone
import com.v2ray.ang.ui.main.MainScreenUiState
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.MessageUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.regex.PatternSyntaxException

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private var serverList = mutableListOf<String>() // MmkvManager.decodeServerList()
    var subscriptionId: String = MmkvManager.decodeSettingsString(AppConfig.CACHE_SUBSCRIPTION_ID, "").orEmpty()
    var keywordFilter = ""
    val serversCache = mutableListOf<ServersCache>()
    val isRunning by lazy { MutableLiveData<Boolean>() }
    val updateListAction by lazy { MutableLiveData<Int>() }
    val updateTestResultAction by lazy { MutableLiveData<String>() }
    val diagnosticsState by lazy { MutableLiveData(DiagnosticsUiState()) }
    val diagnosticsEffect by lazy { MutableLiveData<DiagnosticsUiEffect?>() }
    val mainScreenState by lazy { MutableLiveData<MainScreenUiState>() }
    val mainScreenEffect by lazy { MutableLiveData<MainScreenEffect?>() }
    private val tcpingTestScope by lazy { CoroutineScope(Dispatchers.IO) }
    private val diagnosticsOrchestrator by lazy { DiagnosticsOrchestrator(getApplication()) }
    private val nodeHealthRunner by lazy { NodeHealthDiagnosticsRunner(getApplication()) }
    private val diagnosticsReportStore by lazy { DiagnosticsReportStore(getApplication()) }
    private val backendConfigRepository by lazy { BackendConfigRepository() }
    private val backendConfigStateStore by lazy { BackendConfigStateStore() }
    private val backendConfigMockLoader by lazy { BackendConfigMockLoader(getApplication()) }
    private val vpnStartEvents = MutableSharedFlow<DiagnosticsVpnStartResult>(extraBufferCapacity = 4)
    private val vpnStopEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    private val realDelayEvents = Channel<String>(Channel.BUFFERED)
    private var pendingFullDiagnostics: DiagnosticsPendingFullMode? = null
    private var pendingConnectPrecheck: DiagnosticsPendingFullMode? = null
    private var latestDiagnosticsUiState = DiagnosticsUiState()
    private var launchErrorMessage: String? = null
    private var statusOverrideMessage: String? = null
    private var statusOverrideTone: MainScreenTone? = null
    private var lastConnectionCheckSucceeded: Boolean? = null
    private var lastPingText: String? = null
    private var awaitingPingAfterConnectionCheck = false

    /**
     * Refer to the official documentation for [registerReceiver](https://developer.android.com/reference/androidx/core/content/ContextCompat#registerReceiver(android.content.Context,android.content.BroadcastReceiver,android.content.IntentFilter,int):
     * `registerReceiver(Context, BroadcastReceiver, IntentFilter, int)`.
     */
    fun startListenBroadcast() {
        isRunning.value = false
        launchErrorMessage = MmkvManager.decodeLastMainScreenError()
        refreshMainScreenWarnings()
        publishMainScreenState()
        val mFilter = IntentFilter(AppConfig.BROADCAST_ACTION_ACTIVITY)
        ContextCompat.registerReceiver(getApplication(), mMsgReceiver, mFilter, Utils.receiverFlags())
        MessageUtil.sendMsg2Service(getApplication(), AppConfig.MSG_REGISTER_CLIENT, "")
    }

    /**
     * Called when the ViewModel is cleared.
     */
    override fun onCleared() {
        getApplication<AngApplication>().unregisterReceiver(mMsgReceiver)
        tcpingTestScope.coroutineContext[Job]?.cancelChildren()
        SpeedtestManager.closeAllTcpSockets()
        LogUtil.i(AppConfig.TAG, "Main ViewModel is cleared")
        super.onCleared()
    }

    /**
     * Reloads the server list based on current subscription filter.
     */
    fun reloadServerList() {
        serverList = if (subscriptionId.isEmpty()) {
            MmkvManager.decodeAllServerList()
        } else {
            MmkvManager.decodeServerList(subscriptionId)
        }

        updateCache()
        updateListAction.value = -1
    }

    /**
     * Removes a server by its GUID.
     * @param guid The GUID of the server to remove.
     */
    fun removeServer(guid: String) {
        serverList.remove(guid)
        MmkvManager.removeServer(guid)
        val index = getPosition(guid)
        if (index >= 0) {
            serversCache.removeAt(index)
        }
    }

    /**
     * Swaps the positions of two servers.
     * @param fromPosition The initial position of the server.
     * @param toPosition The target position of the server.
     */
    fun swapServer(fromPosition: Int, toPosition: Int) {
        if (subscriptionId.isEmpty()) {
            return
        }

        Collections.swap(serverList, fromPosition, toPosition)
        Collections.swap(serversCache, fromPosition, toPosition)

        MmkvManager.encodeServerList(serverList, subscriptionId)
    }

    /**
     * Updates the cache of servers.
     */
    @Synchronized
    fun updateCache() {
        serversCache.clear()
        val kw = keywordFilter.trim()
        val searchRegex = try {
            if (kw.isNotEmpty()) Regex(kw, setOf(RegexOption.IGNORE_CASE)) else null
        } catch (e: PatternSyntaxException) {
            null // Fallback to literal search if regex is invalid
        }
        for (guid in serverList) {
            val profile = MmkvManager.decodeServerConfig(guid) ?: continue
            if (kw.isEmpty()) {
                serversCache.add(ServersCache(guid, profile))
                continue
            }

            val remarks = profile.remarks
            val description = profile.description.orEmpty()
            val server = profile.server.orEmpty()
            val protocol = profile.configType.name
            if (remarks.matchesPattern(searchRegex, kw)
                || description.matchesPattern(searchRegex, kw)
                || server.matchesPattern(searchRegex, kw)
                || protocol.matchesPattern(searchRegex, kw)
            ) {
                serversCache.add(ServersCache(guid, profile))
            }
        }
    }

    /**
     * Updates the configuration via subscription for all servers.
     * @return Detailed result of the subscription update operation.
     */
    fun updateConfigViaSubAll(): SubscriptionUpdateResult {
        if (subscriptionId.isEmpty()) {
            return AngConfigManager.updateConfigViaSubAll()
        } else {
            val subItem = MmkvManager.decodeSubscription(subscriptionId) ?: return SubscriptionUpdateResult()
            return AngConfigManager.updateConfigViaSub(SubscriptionCache(subscriptionId, subItem))
        }
    }

    /**
     * Exports all servers.
     * @return The number of exported servers.
     */
    fun exportAllServer(): Int {
        val serverListCopy =
            if (subscriptionId.isEmpty() && keywordFilter.isEmpty()) {
                serverList
            } else {
                serversCache.map { it.guid }.toList()
            }

        val ret = AngConfigManager.shareNonCustomConfigsToClipboard(
            getApplication<AngApplication>(),
            serverListCopy
        )
        return ret
    }

    /**
     * Tests the TCP ping for all servers.
     */
    fun testAllTcping() {
        tcpingTestScope.coroutineContext[Job]?.cancelChildren()
        SpeedtestManager.closeAllTcpSockets()
        MmkvManager.clearAllTestDelayResults(serversCache.map { it.guid }.toList())

        val serversCopy = serversCache.toList()
        for (item in serversCopy) {
            item.profile.let { outbound ->
                val serverAddress = outbound.server
                val serverPort = outbound.serverPort
                if (serverAddress != null && serverPort != null) {
                    tcpingTestScope.launch {
                        val testResult = SpeedtestManager.tcping(serverAddress, serverPort.toInt())
                        launch(Dispatchers.Main) {
                            MmkvManager.encodeServerTestDelayMillis(item.guid, testResult)
                            updateListAction.value = getPosition(item.guid)
                        }
                    }
                }
            }
        }
    }

    /**
     * Tests the real ping for all servers.
     */
    fun testAllRealPing() {
        MessageUtil.sendMsg2TestService(
            getApplication(),
            TestServiceMessage(key = AppConfig.MSG_MEASURE_CONFIG_CANCEL)
        )
        MmkvManager.clearAllTestDelayResults(serversCache.map { it.guid }.toList())
        updateListAction.value = -1

        viewModelScope.launch(Dispatchers.Default) {
            if (serversCache.isEmpty()) {
                return@launch
            }
            MessageUtil.sendMsg2TestService(
                getApplication(),
                TestServiceMessage(
                    key = AppConfig.MSG_MEASURE_CONFIG,
                    subscriptionId = subscriptionId,
                    serverGuids = if (keywordFilter.isNotEmpty()) serversCache.map { it.guid } else emptyList()
                )
            )
        }
    }

    /**
     * Tests the real ping for the current server.
     */
    fun testCurrentServerRealPing() {
        MessageUtil.sendMsg2Service(getApplication(), AppConfig.MSG_MEASURE_DELAY, "")
    }

    /**
     * Changes the subscription ID.
     * @param id The new subscription ID.
     */
    fun subscriptionIdChanged(id: String) {
        if (subscriptionId != id) {
            subscriptionId = id
            MmkvManager.encodeSettings(AppConfig.CACHE_SUBSCRIPTION_ID, subscriptionId)
        }
        reloadServerList()
    }

    /**
     * Gets the subscriptions.
     * @param context The context.
     * @return A pair of lists containing the subscription IDs and remarks.
     */
    fun getSubscriptions(context: Context): List<GroupMapItem> {
        val subscriptions = MmkvManager.decodeSubscriptions()
        if (subscriptionId.isNotEmpty()
            && !subscriptions.map { it.guid }.contains(subscriptionId)
        ) {
            subscriptionIdChanged("")
        }

        val groups = mutableListOf<GroupMapItem>()
        if (MmkvManager.decodeSettingsBool(AppConfig.PREF_GROUP_ALL_DISPLAY)) {
            groups.add(
                GroupMapItem(
                    id = "",
                    remarks = context.getString(R.string.filter_config_all)
                )
            )
        }
        subscriptions.forEach { sub ->
            groups.add(
                GroupMapItem(
                    id = sub.guid,
                    remarks = sub.subscription.remarks
                )
            )
        }
        return groups
    }

    /**
     * Gets the position of a server by its GUID.
     * @param guid The GUID of the server.
     * @return The position of the server.
     */
    fun getPosition(guid: String): Int {
        serversCache.forEachIndexed { index, it ->
            if (it.guid == guid)
                return index
        }
        return -1
    }

    /**
     * Removes duplicate servers.
     * @return The number of removed servers.
     */
    fun removeDuplicateServer(): Int {
        val serversCacheCopy = serversCache.toList().toMutableList()
        val deleteServer = mutableListOf<String>()
        serversCacheCopy.forEachIndexed { index, sc ->
            val profile = sc.profile
            serversCacheCopy.forEachIndexed { index2, sc2 ->
                if (index2 > index) {
                    val profile2 = sc2.profile
                    if (profile == profile2 && !deleteServer.contains(sc2.guid)) {
                        deleteServer.add(sc2.guid)
                    }
                }
            }
        }
        for (it in deleteServer) {
            MmkvManager.removeServer(it)
        }

        return deleteServer.count()
    }

    /**
     * Removes all servers.
     * @return The number of removed servers.
     */
    fun removeAllServer(): Int {
        val count =
            if (subscriptionId.isEmpty() && keywordFilter.isEmpty()) {
                MmkvManager.removeAllServer()
            } else {
                val serversCopy = serversCache.toList()
                for (item in serversCopy) {
                    MmkvManager.removeServer(item.guid)
                }
                serversCache.toList().count()
            }
        return count
    }

    /**
     * Removes invalid servers.
     * @return The number of removed servers.
     */
    fun removeInvalidServer(): Int {
        var count = 0
        if (subscriptionId.isEmpty() && keywordFilter.isEmpty()) {
            count += MmkvManager.removeInvalidServer("")
        } else {
            val serversCopy = serversCache.toList()
            for (item in serversCopy) {
                count += MmkvManager.removeInvalidServer(item.guid)
            }
        }
        return count
    }

    /**
     * Sorts servers by their test results.
     */
    fun sortByTestResults() {
        if (subscriptionId.isEmpty()) {
            MmkvManager.decodeSubsList().forEach { guid ->
                sortByTestResultsForSub(guid)
            }
        } else {
            sortByTestResultsForSub(subscriptionId)
        }
    }

    /**
     * Sorts servers by their test results for a specific subscription.
     * @param subId The subscription ID to sort servers for.
     */
    private fun sortByTestResultsForSub(subId: String) {
        data class ServerDelay(var guid: String, var testDelayMillis: Long)

        val serverDelays = mutableListOf<ServerDelay>()
        val serverListToSort = MmkvManager.decodeServerList(subId)

        serverListToSort.forEach { key ->
            val delay = MmkvManager.decodeServerAffiliationInfo(key)?.testDelayMillis ?: 0L
            serverDelays.add(ServerDelay(key, if (delay <= 0L) 999999 else delay))
        }
        serverDelays.sortBy { it.testDelayMillis }

        val sortedServerList = serverDelays.map { it.guid }.toMutableList()

        // Save the sorted list for this subscription
        MmkvManager.encodeServerList(sortedServerList, subId)
    }


    /**
     * Filters the configuration by a keyword.
     * @param keyword The keyword to filter by.
     */
    fun filterConfig(keyword: String) {
        if (keyword == keywordFilter) {
            return
        }
        keywordFilter = keyword
        reloadServerList()
    }

    fun findSubscriptionIdBySelect(): String? {
        // Get the selected server GUID
        val selectedGuid = MmkvManager.getSelectServer()
        if (selectedGuid.isNullOrEmpty()) {
            return null
        }

        val config = MmkvManager.decodeServerConfig(selectedGuid)
        return config?.subscriptionId
    }

    fun onPrimaryActionClicked() {
        if (diagnosticsState.value?.isRunning == true) {
            return
        }

        if (isRunning.value == true) {
            clearConnectedStatus()
            CoreServiceManager.stopVService(getApplication())
            publishMainScreenState()
            return
        }

        clearPersistedError()
        lastConnectionCheckSucceeded = null
        lastPingText = null
        awaitingPingAfterConnectionCheck = false
        publishMainScreenState()

        viewModelScope.launch {
            when (val result = diagnosticsOrchestrator.prepareFullDiagnostics(
                onStageChanged = { postDiagnosticsStage(DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS, it) }
            )) {
                is DiagnosticsPreparationResult.Completed -> {
                    pendingConnectPrecheck = null
                    publishDiagnosticsResult(result.artifacts)
                    persistLaunchError(result.artifacts.humanMessage)
                    publishMainScreenState()
                }

                is DiagnosticsPreparationResult.Ready -> {
                    pendingConnectPrecheck = result.pending
                    if (SettingsManager.isVpnMode()) {
                        mainScreenEffect.postValue(MainScreenEffect.RequestVpnPermissionForConnect)
                    } else {
                        onPrimaryActionVpnPermissionGranted()
                    }
                }
            }
        }
    }

    fun onPrimaryActionVpnPermissionGranted() {
        val pending = pendingConnectPrecheck ?: return
        viewModelScope.launch {
            postDiagnosticsStage(DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS, DiagnosticsStage.STARTING_VPN)
            clearPersistedError()
            clearStatusOverride()
            var artifacts = diagnosticsOrchestrator.continueFullDiagnostics(
                pending = pending,
                onStageChanged = { postDiagnosticsStage(DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS, it) },
                awaitVpnStart = ::awaitVpnStartResult
            )
            pendingConnectPrecheck = null

            if (artifacts.report.vpn.finalState == com.v2ray.ang.diagnostics.DiagnosticsVpnState.CONNECTED.reportValue) {
                val realDelay = measureRealDelayForReport()
                artifacts = enrichArtifactsWithRealDelay(artifacts, realDelay)
                val recovery = nodeHealthRunner.maybeRecover(
                    artifacts = artifacts,
                    initialRealDelay = artifacts.report.realDelay,
                    autoUpload = true,
                    onStageChanged = { postDiagnosticsStage(DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS, it) },
                    awaitVpnStart = ::awaitVpnStartResult,
                    stopActiveVpn = ::stopActiveVpnAndAwait,
                    measureRealDelay = ::measureRealDelayForReport
                )
                if (recovery != null) {
                    artifacts = recovery.artifacts
                }
            }

            postDiagnosticsStage(DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS, DiagnosticsStage.BUILDING_REPORT)
            publishDiagnosticsResult(artifacts)
            if (isConnectionAvailable(artifacts)) {
                clearPersistedError()
                clearStatusOverride()
                lastConnectionCheckSucceeded = true
                awaitingPingAfterConnectionCheck = true
                testCurrentServerRealPing()
            } else {
                persistLaunchError(artifacts.humanMessage)
                clearStatusOverride()
                lastConnectionCheckSucceeded = false
                awaitingPingAfterConnectionCheck = false
                lastPingText = null
            }
            publishMainScreenState()
        }
    }

    fun onPrimaryActionVpnPermissionDenied() {
        pendingConnectPrecheck = null
        persistLaunchError(getApplication<AngApplication>().getString(R.string.diagnostics_error_vpn_permission_denied))
        latestDiagnosticsUiState = DiagnosticsUiState()
        diagnosticsState.postValue(latestDiagnosticsUiState)
        publishMainScreenState()
    }

    fun onConnectionCheckRequested() {
        if (diagnosticsState.value?.isRunning == true || isRunning.value != true) {
            return
        }

        clearStatusOverride()
        lastPingText = null
        awaitingPingAfterConnectionCheck = false
        publishMainScreenState()

        viewModelScope.launch {
            var artifacts = diagnosticsOrchestrator.runPostVpnDiagnostics(
                isVpnRunningHint = isRunning.value == true,
                onStageChanged = { postDiagnosticsStage(DiagnosticsMode.POST_VPN, it) }
            )
            val realDelay = measureRealDelayForReport()
            artifacts = enrichArtifactsWithRealDelay(artifacts, realDelay)
            val recovery = nodeHealthRunner.maybeRecover(
                artifacts = artifacts,
                initialRealDelay = artifacts.report.realDelay,
                autoUpload = false,
                onStageChanged = { postDiagnosticsStage(DiagnosticsMode.POST_VPN, it) },
                awaitVpnStart = ::awaitVpnStartResult,
                stopActiveVpn = ::stopActiveVpnAndAwait,
                measureRealDelay = ::measureRealDelayForReport
            )
            if (recovery != null) {
                artifacts = recovery.artifacts
            }
            postDiagnosticsStage(DiagnosticsMode.POST_VPN, DiagnosticsStage.BUILDING_REPORT)
            publishDiagnosticsResult(artifacts)

            val connectionAvailable = isConnectionAvailable(artifacts)
            lastConnectionCheckSucceeded = connectionAvailable
            if (connectionAvailable) {
                awaitingPingAfterConnectionCheck = true
                testCurrentServerRealPing()
            } else {
                awaitingPingAfterConnectionCheck = false
                lastPingText = null
            }

            mainScreenEffect.postValue(
                MainScreenEffect.ShowConnectionCheckResultDialog(
                    if (connectionAvailable) {
                        getApplication<AngApplication>().getString(R.string.main_screen_connection_available)
                    } else {
                        getApplication<AngApplication>().getString(R.string.main_screen_connection_unavailable)
                    }
                )
            )
            publishMainScreenState()
        }
    }

    fun consumeMainScreenEffect() {
        mainScreenEffect.value = null
    }

    fun getCurrentRoutingMode(): RoutingMode = RoutingModeManager.currentMode()

    fun getCurrentRoutingModeLabel(): String {
        return RoutingModeManager.displayName(getApplication(), getCurrentRoutingMode())
    }

    fun getCurrentRoutingModeLabelFor(mode: RoutingMode): String {
        return RoutingModeManager.displayName(getApplication(), mode)
    }

    fun isVpnAutostartEnabled(): Boolean = MmkvManager.decodeStartOnBoot()

    fun getAutostartLabel(): String {
        val app = getApplication<AngApplication>()
        return if (isVpnAutostartEnabled()) {
            app.getString(R.string.menu_toggle_enabled)
        } else {
            app.getString(R.string.menu_toggle_disabled)
        }
    }

    fun setVpnAutostartEnabled(enabled: Boolean) {
        MmkvManager.encodeStartOnBoot(enabled)
    }

    fun getSubscriptionExpiryText(): String {
        val app = getApplication<AngApplication>()
        val backendUiState = backendConfigStateStore.getUiState()
        val expiry = backendUiState?.subscriptionExpiresAt
            ?.takeIf { it.isNotBlank() }
            ?: app.getString(R.string.main_screen_subscription_placeholder_date)
        return app.getString(R.string.main_screen_subscription_until, expiry)
    }

    fun getAppVersionLabel(): String {
        return backendConfigStateStore.getUiState()
            ?.appVersionLabel
            ?.takeIf { it.isNotBlank() }
            ?: com.v2ray.ang.BuildConfig.VERSION_NAME.ifBlank {
                getApplication<AngApplication>().getString(R.string.menu_version_placeholder_value)
            }
    }

    fun isMockBackendConfigSupported(): Boolean = com.v2ray.ang.BuildConfig.DEBUG

    fun listMockBackendConfigs(): List<String> = backendConfigMockLoader.listMockConfigs()

    suspend fun applyMockBackendConfig(fileName: String): String {
        val app = getApplication<AngApplication>()
        val rawJson = backendConfigMockLoader.loadMockConfig(fileName)
        val result = backendConfigRepository.syncFromRawJson(rawJson)
        return when (result.status) {
            BackendConfigSyncStatus.APPLIED -> {
                refreshAfterBackendConfigChanged()
                app.getString(R.string.mock_backend_config_applied, fileName, result.version ?: 0)
            }

            BackendConfigSyncStatus.SKIPPED -> {
                refreshAfterBackendConfigChanged()
                app.getString(R.string.mock_backend_config_skipped, fileName, result.version ?: 0)
            }

            BackendConfigSyncStatus.FAILED -> {
                val message = result.error?.message ?: app.getString(R.string.toast_failure)
                app.getString(R.string.mock_backend_config_failed, fileName, message)
            }
        }
    }

    fun refreshMainScreenWarnings() {
        if (isRunning.value == true) {
            return
        }

        val routingIssue = RoutingModeManager.validateCurrentMode(getApplication())
        if (routingIssue != null) {
            persistLaunchError(routingIssue.message)
            return
        }

        if (isRecoverableGeoOrRoutingError(launchErrorMessage)) {
            clearPersistedError()
        }
    }

    fun applyRoutingMode(mode: RoutingMode): RoutingModeApplyResult {
        val result = RoutingModeManager.applyMode(getApplication(), mode)
        when (result) {
            RoutingModeApplyResult.Success -> {
                clearPersistedError()
                clearStatusOverride()
            }

            is RoutingModeApplyResult.Failure -> {
                showStatusOverride(result.issue.message, MainScreenTone.OFFLINE)
                persistLaunchError(result.issue.message)
                publishDiagnosticsResult(
                    diagnosticsOrchestrator.createIssueReport(
                        com.v2ray.ang.diagnostics.DiagnosticsIssue(
                            result.issue.errorCode,
                            "routing",
                            result.issue.message
                        )
                    )
                )
            }
        }
        publishMainScreenState()
        return result
    }

    fun latestReportAvailable(): Boolean {
        return !diagnosticsReportStore.loadLatestReportJson().isNullOrBlank()
    }

    fun prepareLatestReportUploadPayload(): String? {
        return diagnosticsReportStore.loadLatestReportJson()
    }

    fun startDiagnostics(mode: DiagnosticsMode) {
        if (diagnosticsState.value?.isRunning == true) {
            return
        }

        viewModelScope.launch {
            when (mode) {
                DiagnosticsMode.POST_VPN -> runPostVpnDiagnostics()
                DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS -> prepareFullDiagnostics()
            }
        }
    }

    fun onDiagnosticsVpnPermissionGranted() {
        val pending = pendingFullDiagnostics ?: return
        viewModelScope.launch {
            var artifacts = diagnosticsOrchestrator.continueFullDiagnostics(
                pending = pending,
                onStageChanged = { postDiagnosticsStage(DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS, it) },
                awaitVpnStart = ::awaitVpnStartResult
            )
            pendingFullDiagnostics = null
            if (artifacts.report.vpn.finalState == com.v2ray.ang.diagnostics.DiagnosticsVpnState.CONNECTED.reportValue) {
                val realDelay = measureRealDelayForReport()
                artifacts = enrichArtifactsWithRealDelay(artifacts, realDelay)
                val recovery = nodeHealthRunner.maybeRecover(
                    artifacts = artifacts,
                    initialRealDelay = artifacts.report.realDelay,
                    autoUpload = false,
                    onStageChanged = { postDiagnosticsStage(DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS, it) },
                    awaitVpnStart = ::awaitVpnStartResult,
                    stopActiveVpn = ::stopActiveVpnAndAwait,
                    measureRealDelay = ::measureRealDelayForReport
                )
                if (recovery != null) {
                    artifacts = recovery.artifacts
                } else {
                    stopActiveVpnAndAwait()
                }
            }
            diagnosticsEffect.postValue(null)
            postDiagnosticsStage(DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS, DiagnosticsStage.BUILDING_REPORT)
            publishDiagnosticsResult(artifacts)
        }
    }

    fun onDiagnosticsVpnPermissionDenied() {
        val pending = pendingFullDiagnostics ?: return
        pendingFullDiagnostics = null
        diagnosticsEffect.postValue(null)
        postDiagnosticsStage(DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS, DiagnosticsStage.BUILDING_REPORT)
        publishDiagnosticsResult(diagnosticsOrchestrator.failFullDiagnosticsBecausePermissionDenied(pending))
    }

    fun consumeDiagnosticsEffect() {
        diagnosticsEffect.value = null
    }

    private suspend fun runPostVpnDiagnostics() {
        var artifacts = diagnosticsOrchestrator.runPostVpnDiagnostics(
            isVpnRunningHint = isRunning.value == true,
            onStageChanged = { postDiagnosticsStage(DiagnosticsMode.POST_VPN, it) }
        )
        val realDelay = measureRealDelayForReport()
        artifacts = enrichArtifactsWithRealDelay(artifacts, realDelay)
        val recovery = nodeHealthRunner.maybeRecover(
            artifacts = artifacts,
            initialRealDelay = artifacts.report.realDelay,
            autoUpload = false,
            onStageChanged = { postDiagnosticsStage(DiagnosticsMode.POST_VPN, it) },
            awaitVpnStart = ::awaitVpnStartResult,
            stopActiveVpn = ::stopActiveVpnAndAwait,
            measureRealDelay = ::measureRealDelayForReport
        )
        if (recovery != null) {
            artifacts = recovery.artifacts
        }
        postDiagnosticsStage(DiagnosticsMode.POST_VPN, DiagnosticsStage.BUILDING_REPORT)
        publishDiagnosticsResult(artifacts)
    }

    private suspend fun prepareFullDiagnostics() {
        when (val result = diagnosticsOrchestrator.prepareFullDiagnostics(
            onStageChanged = { postDiagnosticsStage(DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS, it) }
        )) {
            is DiagnosticsPreparationResult.Completed -> {
                pendingFullDiagnostics = null
                postDiagnosticsStage(DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS, DiagnosticsStage.BUILDING_REPORT)
                publishDiagnosticsResult(result.artifacts)
            }

            is DiagnosticsPreparationResult.Ready -> {
                pendingFullDiagnostics = result.pending
                postDiagnosticsStage(DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS, DiagnosticsStage.STARTING_VPN)
                diagnosticsEffect.postValue(DiagnosticsUiEffect.RequestFullModeVpnPermission)
            }
        }
    }

    private suspend fun awaitVpnStartResult(): DiagnosticsVpnStartResult {
        return withTimeoutOrNull(20_000L) {
            vpnStartEvents.first()
        } ?: DiagnosticsVpnStartResult.TIMEOUT
    }

    private suspend fun stopActiveVpnAndAwait() {
        if (isRunning.value != true && !CoreServiceManager.isRunning()) {
            return
        }
        CoreServiceManager.stopVService(getApplication())
        withTimeoutOrNull(8_000L) {
            vpnStopEvents.first()
        }
    }

    private suspend fun measureRealDelayForReport(): DiagnosticsRealDelay {
        while (realDelayEvents.tryReceive().isSuccess) {
            // Drain stale delay events from previous runs.
        }
        MessageUtil.sendMsg2Service(getApplication(), AppConfig.MSG_MEASURE_DELAY, "")
        val content = withTimeoutOrNull(15_000L) {
            realDelayEvents.receive()
        }
        return parseRealDelayForReport(content)
    }

    private fun parseRealDelayForReport(content: String?): DiagnosticsRealDelay {
        if (content.isNullOrBlank()) {
            return DiagnosticsRealDelay(success = false)
        }
        val firstLine = content.lineSequence().firstOrNull().orEmpty()
        val match = Regex("(\\d+)\\s*(ms|\\u043C\\u0441)", RegexOption.IGNORE_CASE).find(firstLine)
        return DiagnosticsRealDelay(
            success = match != null,
            latencyMs = match?.groupValues?.getOrNull(1)?.toLongOrNull(),
            message = firstLine.ifBlank { null },
            rawOutput = content
        )
    }

    private fun enrichArtifactsWithRealDelay(
        artifacts: com.v2ray.ang.diagnostics.DiagnosticsRunArtifacts,
        realDelay: DiagnosticsRealDelay
    ): com.v2ray.ang.diagnostics.DiagnosticsRunArtifacts {
        if (artifacts.report.realDelay == realDelay) {
            return artifacts
        }
        val report = artifacts.report.copy(realDelay = realDelay)
        val reportJson = com.v2ray.ang.util.JsonUtil.toJsonPretty(report) ?: com.v2ray.ang.util.JsonUtil.toJson(report)
        val reportPath = diagnosticsReportStore.save(report.reportId, report.createdAt, reportJson) ?: artifacts.reportPath
        return artifacts.copy(
            report = report,
            reportJson = reportJson,
            reportPath = reportPath
        )
    }

    private fun isConnectionAvailable(artifacts: com.v2ray.ang.diagnostics.DiagnosticsRunArtifacts): Boolean {
        return artifacts.report.tests.afterVpn.any { it.success } || artifacts.report.realDelay?.success == true
    }

    private fun postDiagnosticsStage(mode: DiagnosticsMode, stage: DiagnosticsStage) {
        latestDiagnosticsUiState = DiagnosticsUiState(
            isRunning = true,
            mode = mode,
            stage = stage,
            stageMessage = getDiagnosticsStageMessage(stage)
        )
        diagnosticsState.postValue(latestDiagnosticsUiState)
        publishMainScreenState()
    }

    private fun publishDiagnosticsResult(artifacts: com.v2ray.ang.diagnostics.DiagnosticsRunArtifacts) {
        latestDiagnosticsUiState = DiagnosticsUiState(
            isRunning = false,
            mode = when (artifacts.report.mode) {
                DiagnosticsMode.POST_VPN.reportValue -> DiagnosticsMode.POST_VPN
                DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS.reportValue -> DiagnosticsMode.ENABLE_WITH_FULL_DIAGNOSTICS
                else -> null
            },
            humanMessage = artifacts.humanMessage,
            reportJson = artifacts.reportJson,
            reportPath = artifacts.reportPath,
            canCopyReport = artifacts.reportJson.isNotBlank(),
            canSendReport = true,
            success = artifacts.success,
            errorCode = artifacts.errorCode
        )
        diagnosticsState.postValue(latestDiagnosticsUiState)
        publishMainScreenState()
    }

    private fun getDiagnosticsStageMessage(stage: DiagnosticsStage): String {
        val app = getApplication<AngApplication>()
        return when (stage) {
            DiagnosticsStage.CHECKING_ENVIRONMENT -> app.getString(R.string.diagnostics_stage_checking_network)
            DiagnosticsStage.CHECKING_BEFORE_VPN -> app.getString(R.string.diagnostics_stage_checking_before_vpn)
            DiagnosticsStage.STARTING_VPN -> app.getString(R.string.diagnostics_stage_starting_vpn)
            DiagnosticsStage.CHECKING_AFTER_VPN -> app.getString(R.string.diagnostics_stage_checking_after_vpn)
            DiagnosticsStage.BUILDING_REPORT -> app.getString(R.string.diagnostics_stage_building_report)
        }
    }

    private fun publishMainScreenState() {
        mainScreenState.postValue(buildMainScreenState())
    }

    private fun buildMainScreenState(): MainScreenUiState {
        val app = getApplication<AngApplication>()
        val subscriptionText = getSubscriptionExpiryText()
        val running = isRunning.value == true
        val diagnostics = latestDiagnosticsUiState

        if (diagnostics.isRunning) {
            return when (diagnostics.stage) {
                DiagnosticsStage.CHECKING_ENVIRONMENT,
                DiagnosticsStage.CHECKING_BEFORE_VPN -> MainScreenUiState(
                    statusText = app.getString(R.string.main_screen_status_checking_network),
                    tone = MainScreenTone.IN_PROGRESS,
                    isAnimating = true,
                    primaryButtonText = app.getString(R.string.main_screen_action_connect),
                    isPrimaryButtonEnabled = false,
                    subscriptionText = subscriptionText
                )

                DiagnosticsStage.STARTING_VPN -> MainScreenUiState(
                    statusText = app.getString(R.string.main_screen_status_starting_vpn),
                    tone = MainScreenTone.IN_PROGRESS,
                    isAnimating = true,
                    primaryButtonText = app.getString(R.string.main_screen_action_connect),
                    isPrimaryButtonEnabled = false,
                    subscriptionText = subscriptionText
                )

                DiagnosticsStage.CHECKING_AFTER_VPN,
                DiagnosticsStage.BUILDING_REPORT -> MainScreenUiState(
                    statusText = app.getString(R.string.main_screen_status_checking_connection),
                    tone = MainScreenTone.IN_PROGRESS,
                    isAnimating = true,
                    primaryButtonText = app.getString(R.string.main_screen_action_disconnect),
                    isPrimaryButtonEnabled = false,
                    showConnectionCheckButton = running,
                    isConnectionCheckButtonEnabled = false,
                    subscriptionText = subscriptionText
                )

                null -> MainScreenUiState(
                    statusText = app.getString(R.string.main_screen_status_disconnected),
                    tone = MainScreenTone.OFFLINE,
                    primaryButtonText = app.getString(R.string.main_screen_action_connect),
                    subscriptionText = subscriptionText
                )
            }
        }

        if (!statusOverrideMessage.isNullOrBlank()) {
            return MainScreenUiState(
                statusText = statusOverrideMessage.orEmpty(),
                tone = statusOverrideTone ?: MainScreenTone.OFFLINE,
                primaryButtonText = if (running) {
                    app.getString(R.string.main_screen_action_disconnect)
                } else {
                    app.getString(R.string.main_screen_action_connect)
                },
                showConnectionCheckButton = running,
                isConnectionCheckButtonEnabled = running,
                subscriptionText = subscriptionText
            )
        }

        if (running) {
            val statusText = when (lastConnectionCheckSucceeded) {
                true -> app.getString(R.string.main_screen_connection_available)
                false -> app.getString(R.string.main_screen_connection_unavailable)
                null -> app.getString(R.string.main_screen_status_running)
            }
            return MainScreenUiState(
                statusText = statusText,
                pingText = if (lastConnectionCheckSucceeded == true) lastPingText else null,
                tone = if (lastConnectionCheckSucceeded == false) MainScreenTone.OFFLINE else MainScreenTone.ACTIVE,
                primaryButtonText = app.getString(R.string.main_screen_action_disconnect),
                showConnectionCheckButton = true,
                isConnectionCheckButtonEnabled = true,
                subscriptionText = subscriptionText
            )
        }

        if (!launchErrorMessage.isNullOrBlank()) {
            return MainScreenUiState(
                statusText = launchErrorMessage.orEmpty(),
                tone = MainScreenTone.OFFLINE,
                primaryButtonText = app.getString(R.string.main_screen_action_connect),
                subscriptionText = subscriptionText
            )
        }

        return MainScreenUiState(
            statusText = app.getString(R.string.main_screen_status_disconnected),
            tone = MainScreenTone.OFFLINE,
            primaryButtonText = app.getString(R.string.main_screen_action_connect),
            subscriptionText = subscriptionText
        )
    }

    private fun showStatusOverride(message: String, tone: MainScreenTone) {
        statusOverrideMessage = message
        statusOverrideTone = tone
    }

    private fun clearStatusOverride() {
        statusOverrideMessage = null
        statusOverrideTone = null
    }

    private fun persistLaunchError(message: String?) {
        launchErrorMessage = message
        MmkvManager.encodeLastMainScreenError(message)
    }

    private fun clearPersistedError() {
        launchErrorMessage = null
        MmkvManager.encodeLastMainScreenError(null)
    }

    private fun isRecoverableGeoOrRoutingError(message: String?): Boolean {
        if (message.isNullOrBlank()) {
            return false
        }
        val app = getApplication<AngApplication>()
        return message == app.getString(R.string.geo_files_error_missing) ||
            message == app.getString(R.string.geo_files_error_download_failed) ||
            message == app.getString(R.string.routing_error_assets_missing) ||
            message == app.getString(R.string.routing_error_rules_missing)
    }

    private fun clearConnectedStatus() {
        lastConnectionCheckSucceeded = null
        lastPingText = null
        awaitingPingAfterConnectionCheck = false
        clearStatusOverride()
    }

    private fun updatePingFromServiceResult(content: String?) {
        if (!awaitingPingAfterConnectionCheck || content.isNullOrBlank()) {
            return
        }

        val firstLine = content.lineSequence().firstOrNull().orEmpty()
        val match = Regex("(\\d+)\\s*(ms|\\u043C\\u0441)", RegexOption.IGNORE_CASE).find(firstLine)
        lastPingText = match?.groupValues?.getOrNull(1)?.let {
            getApplication<AngApplication>().getString(R.string.main_screen_ping_format, it)
        }
        awaitingPingAfterConnectionCheck = false
        publishMainScreenState()
    }

    fun onTestsFinished() {
        viewModelScope.launch(Dispatchers.Default) {
            if (MmkvManager.decodeSettingsBool(AppConfig.PREF_AUTO_REMOVE_INVALID_AFTER_TEST)) {
                removeInvalidServer()
            }

            if (MmkvManager.decodeSettingsBool(AppConfig.PREF_AUTO_SORT_AFTER_TEST)) {
                sortByTestResults()
            }

            withContext(Dispatchers.Main) {
                reloadServerList()
            }
        }
    }

    private val mMsgReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.getIntExtra("key", 0)) {
                AppConfig.MSG_STATE_RUNNING -> {
                    isRunning.value = true
                    publishMainScreenState()
                }

                AppConfig.MSG_STATE_NOT_RUNNING -> {
                    isRunning.value = false
                    vpnStopEvents.tryEmit(Unit)
                    publishMainScreenState()
                }

                AppConfig.MSG_STATE_START_SUCCESS -> {
                    isRunning.value = true
                    vpnStartEvents.tryEmit(DiagnosticsVpnStartResult.CONNECTED)
                    if (pendingConnectPrecheck == null && pendingFullDiagnostics == null && diagnosticsState.value?.isRunning != true) {
                        getApplication<AngApplication>().toastSuccess(R.string.toast_services_success)
                        latestDiagnosticsUiState = DiagnosticsUiState()
                        diagnosticsState.postValue(latestDiagnosticsUiState)
                        clearPersistedError()
                        clearStatusOverride()
                    }
                    publishMainScreenState()
                }

                AppConfig.MSG_STATE_START_FAILURE -> {
                    isRunning.value = false
                    vpnStartEvents.tryEmit(DiagnosticsVpnStartResult.START_FAILED)
                    if (pendingConnectPrecheck == null && pendingFullDiagnostics == null && diagnosticsState.value?.isRunning != true) {
                        getApplication<AngApplication>().toastError(R.string.toast_services_failure)
                        latestDiagnosticsUiState = DiagnosticsUiState()
                        diagnosticsState.postValue(latestDiagnosticsUiState)
                        persistLaunchError(getApplication<AngApplication>().getString(R.string.main_screen_status_start_failed))
                    }
                    publishMainScreenState()
                }

                AppConfig.MSG_STATE_STOP_SUCCESS -> {
                    isRunning.value = false
                    vpnStopEvents.tryEmit(Unit)
                    if (pendingConnectPrecheck == null && pendingFullDiagnostics == null && diagnosticsState.value?.isRunning != true) {
                        clearConnectedStatus()
                        latestDiagnosticsUiState = DiagnosticsUiState()
                        diagnosticsState.postValue(latestDiagnosticsUiState)
                    }
                    publishMainScreenState()
                }

                AppConfig.MSG_MEASURE_DELAY_SUCCESS -> {
                    val content = intent.getStringExtra("content")
                    content?.let { realDelayEvents.trySend(it) }
                    updateTestResultAction.value = content
                    updatePingFromServiceResult(content)
                }

                AppConfig.MSG_MEASURE_CONFIG_SUCCESS -> {
                    val resultPair = intent.serializable<Pair<String, Long>>("content") ?: return
                    MmkvManager.encodeServerTestDelayMillis(resultPair.first, resultPair.second)
                    updateListAction.value = getPosition(resultPair.first)
                }

                AppConfig.MSG_MEASURE_CONFIG_NOTIFY -> {
                    val content = intent.getStringExtra("content")
                    updateTestResultAction.value =
                        getApplication<AngApplication>().getString(R.string.connection_runing_task_left, content)
                }

                AppConfig.MSG_MEASURE_CONFIG_FINISH -> {
                    val content = intent.getStringExtra("content")
                    if (content == "0") {
                        onTestsFinished()
                    }
                }
            }
        }
    }

    private fun refreshAfterBackendConfigChanged() {
        refreshMainScreenWarnings()
        reloadServerList()
        publishMainScreenState()
    }
}
