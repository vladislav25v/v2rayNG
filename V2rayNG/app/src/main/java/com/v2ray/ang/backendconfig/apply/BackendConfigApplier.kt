package com.v2ray.ang.backendconfig.apply

import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.backendconfig.BackendGeoSourceRegistry
import com.v2ray.ang.backendconfig.model.BackendConfigError
import com.v2ray.ang.backendconfig.model.BackendConfigErrorCode
import com.v2ray.ang.backendconfig.model.BackendConfigSettingState
import com.v2ray.ang.backendconfig.model.BackendFeatureState
import com.v2ray.ang.backendconfig.model.BackendGeoSelectionState
import com.v2ray.ang.backendconfig.model.BackendResolvedServer
import com.v2ray.ang.backendconfig.model.BackendResolvedSetting
import com.v2ray.ang.backendconfig.model.BackendSettingMode
import com.v2ray.ang.backendconfig.model.BackendSettingStorageType
import com.v2ray.ang.backendconfig.model.BackendUiState
import com.v2ray.ang.backendconfig.model.ResolvedBackendConfig
import com.v2ray.ang.backendconfig.storage.BackendConfigSettingsBridge
import com.v2ray.ang.backendconfig.storage.BackendConfigStateStore
import com.v2ray.ang.dto.ProfileItem
import com.v2ray.ang.dto.SubscriptionItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.fmt.CustomFmt
import com.v2ray.ang.fmt.Hysteria2Fmt
import com.v2ray.ang.fmt.ShadowsocksFmt
import com.v2ray.ang.fmt.SocksFmt
import com.v2ray.ang.fmt.TrojanFmt
import com.v2ray.ang.fmt.VlessFmt
import com.v2ray.ang.fmt.VmessFmt
import com.v2ray.ang.fmt.WireguardFmt
import com.v2ray.ang.geodownloader.GeoDownloaderCoordinator
import com.v2ray.ang.geodownloader.GeoFilesManager
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.settings.SettingValueSource
import com.v2ray.ang.settings.SettingsLayerStore
import com.v2ray.ang.settings.SettingsResolver
import com.v2ray.ang.util.JsonUtil

class BackendConfigApplier(
    private val stateStore: BackendConfigStateStore = BackendConfigStateStore(),
    private val settingsBridge: BackendConfigSettingsBridge = BackendConfigSettingsBridge(),
    private val settingsLayerStore: SettingsLayerStore = SettingsLayerStore()
) {
    fun apply(config: ResolvedBackendConfig, rawJson: String): ApplyResult {
        val snapshot = captureSnapshot(config.settings)
        return try {
            applySettings(config.settings)
            applyServers(config.servers)
            applyServerGroup(config)
            applyGeo(config.geo)
            stateStore.setUiState(config.ui)
            stateStore.setFeatureState(config.feature)
            stateStore.setAppliedVersion(config.version)
            stateStore.setLastRawConfig(rawJson)
            stateStore.setLastSyncStatus("applied")
            stateStore.setLastSyncError(null)
            stateStore.setLastSyncAt(System.currentTimeMillis())
            ApplyResult.success()
        } catch (t: Throwable) {
            rollback(snapshot)
            ApplyResult.failure(
                BackendConfigError(
                    BackendConfigErrorCode.APPLY_FAILED,
                    t.message ?: "Failed to apply backend config"
                )
            )
        }
    }

    private fun applySettings(settings: List<BackendResolvedSetting>) {
        settings.forEach { setting ->
            val locked = setting.mode == BackendSettingMode.BACKEND_FORCED || setting.locked
            val backendDefaultValue = if (locked) setting.defaultValue else setting.backendValue
            settingsLayerStore.writeBackendDefault(setting.preferenceKey, backendDefaultValue)
            settingsLayerStore.writeBackendForced(
                setting.preferenceKey,
                if (locked) setting.backendValue else null
            )

            val resolvedSource = when (resolveSettingSource(setting)) {
                SettingValueSource.BACKEND_FORCED -> "backend_forced"
                SettingValueSource.USER_OVERRIDE -> "user"
                SettingValueSource.BACKEND_DEFAULT -> if (setting.overrideValue != null && !locked) "backend_override" else "backend_default"
                SettingValueSource.APP_DEFAULT -> "app_default"
                SettingValueSource.UNMANAGED -> "unmanaged"
            }

            stateStore.setSettingState(
                setting.preferenceKey,
                BackendConfigSettingState(
                    userModified = !locked && settingsBridge.read(setting) != null,
                    lastBackendDefault = backendDefaultValue,
                    lastBackendApplied = setting.backendValue,
                    effectiveSource = resolvedSource,
                    locked = locked
                )
            )
        }
    }

    private fun applyServers(servers: List<BackendResolvedServer>) {
        MmkvManager.removeServerViaSubid(BackendConfigIds.SUBSCRIPTION_ID)

        val backendSubscription = SubscriptionItem(
            remarks = "Backend",
            url = "backend://config",
            enabled = true,
            autoUpdate = false
        )
        MmkvManager.encodeSubscription(BackendConfigIds.SUBSCRIPTION_ID, backendSubscription)

        val serverIds = mutableListOf<String>()
        servers.filter { it.enabled }.forEach { server ->
            val profile = parseServerPayload(server)
            val guid = BackendConfigIds.buildServerGuid(server.id)
            MmkvManager.encodeProfileDirect(guid, JsonUtil.toJson(profile))
            MmkvManager.encodeServerRaw(guid, server.payload)
            serverIds.add(guid)
        }

        MmkvManager.encodeServerList(serverIds, BackendConfigIds.SUBSCRIPTION_ID)
        if (serverIds.isNotEmpty()) {
            MmkvManager.setSelectServer(serverIds.first())
        }
    }

    private fun applyServerGroup(config: ResolvedBackendConfig) {
        val enabledServers = config.servers.count { it.enabled }
        if (!config.serverGroup.enabled || enabledServers < 2) {
            return
        }

        val policyGroup = ProfileItem.create(EConfigType.POLICYGROUP).apply {
            subscriptionId = BackendConfigIds.SUBSCRIPTION_ID
            remarks = config.serverGroup.remarks
            policyGroupType = "0"
            policyGroupSubscriptionId = BackendConfigIds.SUBSCRIPTION_ID
            policyGroupFilter = ""
            description = "Least Ping - Backend"
        }

        MmkvManager.encodeProfileDirect(BackendConfigIds.POLICY_GROUP_GUID, JsonUtil.toJson(policyGroup))
        val serverList = MmkvManager.decodeServerList(BackendConfigIds.SUBSCRIPTION_ID)
        if (!serverList.contains(BackendConfigIds.POLICY_GROUP_GUID)) {
            serverList.add(0, BackendConfigIds.POLICY_GROUP_GUID)
            MmkvManager.encodeServerList(serverList, BackendConfigIds.SUBSCRIPTION_ID)
        }
        MmkvManager.setSelectServer(BackendConfigIds.POLICY_GROUP_GUID)
    }

    private fun applyGeo(geo: BackendGeoSelectionState) {
        val selectionValue = BackendGeoSourceRegistry.resolveSelectionValue(geo.sourcePreset)
            ?: throw IllegalArgumentException("Unsupported geo source preset: ${geo.sourcePreset}")
        val previousSelection = MmkvManager.decodeSettingsString(AppConfig.PREF_GEO_FILES_SOURCES)
        val previousGeoState = stateStore.getGeoSelectionState()
        MmkvManager.encodeSettings(AppConfig.PREF_GEO_FILES_SOURCES, selectionValue)
        stateStore.setGeoSelectionState(geo)
        val context = AngApplication.application
        val requiresBootstrap = previousSelection != selectionValue ||
            previousGeoState?.requiredFiles != geo.requiredFiles ||
            !GeoFilesManager.getStatus(context).hasAllFiles
        if (requiresBootstrap) {
            GeoDownloaderCoordinator.onSourceChanged(context, triggerImmediateBootstrap = true)
        } else {
            GeoDownloaderCoordinator.sync(context)
        }
    }

    private fun parseServerPayload(server: BackendResolvedServer): ProfileItem {
        val profile = when (server.importFormat) {
            "xray_uri" -> parseUriPayload(server.payload)
            "xray_json" -> CustomFmt.parse(server.payload)
            else -> null
        } ?: throw IllegalArgumentException("Invalid server payload for ${server.id}")

        profile.remarks = server.remarks
        profile.subscriptionId = BackendConfigIds.SUBSCRIPTION_ID
        profile.description = AngConfigManager.generateDescription(profile)
        return profile
    }

    private fun parseUriPayload(payload: String): ProfileItem? {
        return when {
            payload.startsWith(EConfigType.VMESS.protocolScheme) -> VmessFmt.parse(payload)
            payload.startsWith(EConfigType.SHADOWSOCKS.protocolScheme) -> ShadowsocksFmt.parse(payload)
            payload.startsWith(EConfigType.SOCKS.protocolScheme) -> SocksFmt.parse(payload)
            payload.startsWith(EConfigType.TROJAN.protocolScheme) -> TrojanFmt.parse(payload)
            payload.startsWith(EConfigType.VLESS.protocolScheme) -> VlessFmt.parse(payload)
            payload.startsWith(EConfigType.WIREGUARD.protocolScheme) -> WireguardFmt.parse(payload)
            payload.startsWith(EConfigType.HYSTERIA2.protocolScheme) || payload.startsWith(AppConfig.HY2) -> Hysteria2Fmt.parse(payload)
            else -> null
        }
    }

    private fun captureSnapshot(settings: List<BackendResolvedSetting>): BackendApplySnapshot {
        val serverIds = MmkvManager.decodeServerList(BackendConfigIds.SUBSCRIPTION_ID)
        val serverConfigs = serverIds.associateWithNotNull { MmkvManager.decodeServerConfig(it)?.let(JsonUtil::toJson) }
        val serverRaws = serverIds.associateWithNotNull { MmkvManager.decodeServerRaw(it) }
        val backendSub = MmkvManager.decodeSubscription(BackendConfigIds.SUBSCRIPTION_ID)

        val settingSnapshots = settings.map { setting ->
            SettingSnapshot(
                setting = setting,
                existed = settingsBridge.read(setting) != null,
                value = settingsBridge.read(setting),
                backendDefaultValue = settingsLayerStore.readBackendDefault(setting.preferenceKey),
                backendForcedValue = settingsLayerStore.readBackendForced(setting.preferenceKey),
                state = stateStore.getSettingState(setting.preferenceKey)
            )
        }

        return BackendApplySnapshot(
            selectedServer = MmkvManager.getSelectServer(),
            subscriptionItem = backendSub,
            serverIds = serverIds,
            serverConfigs = serverConfigs,
            serverRaws = serverRaws,
            geoSourceSelection = MmkvManager.decodeSettingsString(AppConfig.PREF_GEO_FILES_SOURCES),
            uiState = stateStore.getUiState(),
            featureState = stateStore.getFeatureState(),
            geoState = stateStore.getGeoSelectionState(),
            settingSnapshots = settingSnapshots,
            appliedVersion = stateStore.getAppliedVersion(),
            rawConfig = stateStore.getLastRawConfig()
        )
    }

    private fun rollback(snapshot: BackendApplySnapshot) {
        snapshot.settingSnapshots.forEach { settingSnapshot ->
            if (settingSnapshot.existed && settingSnapshot.value != null) {
                settingsBridge.write(settingSnapshot.setting, settingSnapshot.value)
            } else {
                settingsBridge.remove(settingSnapshot.setting)
            }
            settingsLayerStore.writeBackendDefault(settingSnapshot.setting.preferenceKey, settingSnapshot.backendDefaultValue)
            settingsLayerStore.writeBackendForced(settingSnapshot.setting.preferenceKey, settingSnapshot.backendForcedValue)
            if (settingSnapshot.state != null) {
                stateStore.setSettingState(settingSnapshot.setting.preferenceKey, settingSnapshot.state)
            } else {
                stateStore.clearSettingState(settingSnapshot.setting.preferenceKey)
            }
        }

        MmkvManager.removeServerViaSubid(BackendConfigIds.SUBSCRIPTION_ID)
        MmkvManager.removeSubscription(BackendConfigIds.SUBSCRIPTION_ID)
        snapshot.subscriptionItem?.let { MmkvManager.encodeSubscription(BackendConfigIds.SUBSCRIPTION_ID, it) }
        snapshot.serverConfigs.forEach { (guid, json) -> MmkvManager.encodeProfileDirect(guid, json) }
        snapshot.serverRaws.forEach { (guid, raw) -> MmkvManager.encodeServerRaw(guid, raw) }
        if (snapshot.serverIds.isNotEmpty()) {
            MmkvManager.encodeServerList(snapshot.serverIds.toMutableList(), BackendConfigIds.SUBSCRIPTION_ID)
        }

        snapshot.geoSourceSelection?.let { MmkvManager.encodeSettings(AppConfig.PREF_GEO_FILES_SOURCES, it) }
        snapshot.uiState?.let { stateStore.setUiState(it) }
        snapshot.featureState?.let { stateStore.setFeatureState(it) }
        snapshot.geoState?.let { stateStore.setGeoSelectionState(it) }
        stateStore.setAppliedVersion(snapshot.appliedVersion)
        snapshot.rawConfig?.let { stateStore.setLastRawConfig(it) }
        snapshot.selectedServer?.let { MmkvManager.setSelectServer(it) }
    }

    private fun resolveSettingSource(setting: BackendResolvedSetting): SettingValueSource {
        return when (setting.storageType) {
            BackendSettingStorageType.BOOLEAN -> SettingsResolver.resolveBoolean(setting.preferenceKey).source
            BackendSettingStorageType.STRING -> SettingsResolver.resolveString(setting.preferenceKey).source
        }
    }

    data class ApplyResult(
        val success: Boolean,
        val error: BackendConfigError? = null
    ) {
        companion object {
            fun success() = ApplyResult(success = true)
            fun failure(error: BackendConfigError) = ApplyResult(success = false, error = error)
        }
    }

    private data class SettingSnapshot(
        val setting: BackendResolvedSetting,
        val existed: Boolean,
        val value: String?,
        val backendDefaultValue: String?,
        val backendForcedValue: String?,
        val state: BackendConfigSettingState?
    )

    private data class BackendApplySnapshot(
        val selectedServer: String?,
        val subscriptionItem: SubscriptionItem?,
        val serverIds: MutableList<String>,
        val serverConfigs: Map<String, String>,
        val serverRaws: Map<String, String>,
        val geoSourceSelection: String?,
        val uiState: BackendUiState?,
        val featureState: BackendFeatureState?,
        val geoState: BackendGeoSelectionState?,
        val settingSnapshots: List<SettingSnapshot>,
        val appliedVersion: Int,
        val rawConfig: String?
    )

    companion object {
        private inline fun <K, V> Iterable<K>.associateWithNotNull(valueTransform: (K) -> V?): Map<K, V> {
            val destination = LinkedHashMap<K, V>()
            for (element in this) {
                val value = valueTransform(element) ?: continue
                destination[element] = value
            }
            return destination
        }
    }
}
