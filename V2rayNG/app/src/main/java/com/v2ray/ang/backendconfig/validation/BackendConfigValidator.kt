package com.v2ray.ang.backendconfig.validation

import com.google.gson.JsonObject
import com.v2ray.ang.backendconfig.BackendGeoSourceRegistry
import com.v2ray.ang.backendconfig.dto.BackendConfigDto
import com.v2ray.ang.backendconfig.dto.BackendFeatureDto
import com.v2ray.ang.backendconfig.dto.BackendGeoDto
import com.v2ray.ang.backendconfig.dto.BackendServerDto
import com.v2ray.ang.backendconfig.dto.BackendServerGroupDto
import com.v2ray.ang.backendconfig.dto.BackendSettingsDefaultsDto
import com.v2ray.ang.backendconfig.dto.BackendSettingsOverridesDto
import com.v2ray.ang.backendconfig.dto.BackendUiDto
import com.v2ray.ang.backendconfig.model.BackendConfigError
import com.v2ray.ang.backendconfig.model.BackendConfigErrorCode
import com.v2ray.ang.util.JsonUtil

class BackendConfigValidator {
    fun parse(rawJson: String): Result {
        val json = JsonUtil.parseString(rawJson)
            ?: return Result.failure(
                BackendConfigError(
                    BackendConfigErrorCode.PARSE_ERROR,
                    "Failed to parse backend config JSON"
                )
            )

        val dto = JsonUtil.fromJson(rawJson, BackendConfigDto::class.java)
            ?: return Result.failure(
                BackendConfigError(
                    BackendConfigErrorCode.PARSE_ERROR,
                    "Failed to deserialize backend config DTO"
                )
            )

        return validate(json, dto)
    }

    fun validate(root: JsonObject, dto: BackendConfigDto): Result {
        validateTopLevelKeys(root)?.let { return Result.failure(it) }

        if ((dto.version ?: 0) < 1) {
            return Result.failure(BackendConfigError(BackendConfigErrorCode.INVALID_VERSION, "Backend config version must be >= 1", "version"))
        }
        if (dto.schemaVersion != 1) {
            return Result.failure(
                BackendConfigError(
                    BackendConfigErrorCode.INVALID_SCHEMA_VERSION,
                    "Unsupported backend config schemaVersion: ${dto.schemaVersion}",
                    "schemaVersion"
                )
            )
        }

        requireUi(dto.ui)?.let { return Result.failure(it) }
        requireServers(dto.servers)?.let { return Result.failure(it) }
        requireServerGroup(dto.serverGroup, dto.servers.orEmpty())?.let { return Result.failure(it) }
        requireGeo(dto.geo)?.let { return Result.failure(it) }
        requireSettingsDefaults(dto.settingsDefaults)?.let { return Result.failure(it) }
        requireFeatures(dto.feature)?.let { return Result.failure(it) }
        validateSettingsDependencies(dto.settingsDefaults, dto.settingsOverrides)?.let { return Result.failure(it) }

        return Result.success(dto)
    }

    private fun validateTopLevelKeys(root: JsonObject): BackendConfigError? {
        val allowed = setOf(
            "version",
            "schemaVersion",
            "ui",
            "servers",
            "serverGroup",
            "geo",
            "settingsDefaults",
            "settingsOverrides",
            "feature"
        )
        val unknown = root.keySet().firstOrNull { it !in allowed }
        if (unknown != null) {
            return BackendConfigError(
                BackendConfigErrorCode.MISSING_REQUIRED_SECTION,
                "Unknown top-level section: $unknown",
                unknown
            )
        }
        return null
    }

    private fun requireUi(ui: BackendUiDto?): BackendConfigError? {
        if (ui == null) {
            return missing("ui")
        }
        return null
    }

    private fun requireServers(servers: List<BackendServerDto>?): BackendConfigError? {
        if (servers.isNullOrEmpty()) {
            return BackendConfigError(BackendConfigErrorCode.INVALID_SERVERS, "At least one server is required", "servers")
        }
        if (servers.none { it.enabled == true }) {
            return BackendConfigError(BackendConfigErrorCode.INVALID_SERVERS, "At least one enabled server is required", "servers")
        }
        val ids = mutableSetOf<String>()
        servers.forEachIndexed { index, server ->
            val field = "servers[$index]"
            val id = server.id?.trim().orEmpty()
            val remarks = server.remarks?.trim().orEmpty()
            val importFormat = server.importFormat?.trim().orEmpty()
            val payload = server.payload?.trim().orEmpty()
            if (id.isBlank() || remarks.isBlank() || importFormat.isBlank() || payload.isBlank() || server.enabled == null) {
                return BackendConfigError(BackendConfigErrorCode.INVALID_SERVERS, "Server item is incomplete", field)
            }
            if (!ids.add(id)) {
                return BackendConfigError(BackendConfigErrorCode.INVALID_SERVERS, "Duplicate server id: $id", field)
            }
            if (importFormat != "xray_uri" && importFormat != "xray_json") {
                return BackendConfigError(BackendConfigErrorCode.INVALID_SERVERS, "Unsupported import format: $importFormat", field)
            }
        }
        return null
    }

    private fun requireServerGroup(
        group: BackendServerGroupDto?,
        servers: List<BackendServerDto>
    ): BackendConfigError? {
        if (group == null) {
            return missing("serverGroup")
        }
        if (group.id.isNullOrBlank() || group.remarks.isNullOrBlank()) {
            return BackendConfigError(BackendConfigErrorCode.INVALID_SERVER_GROUP, "Server group is incomplete", "serverGroup")
        }
        if (group.strategy != "least_ping") {
            return BackendConfigError(BackendConfigErrorCode.INVALID_SERVER_GROUP, "Only least_ping strategy is supported", "serverGroup.strategy")
        }
        if (group.syncPolicy != "replace_all") {
            return BackendConfigError(BackendConfigErrorCode.INVALID_SERVER_GROUP, "Only replace_all syncPolicy is supported", "serverGroup.syncPolicy")
        }
        if (group.createWhenCountAtLeast != 2) {
            return BackendConfigError(BackendConfigErrorCode.INVALID_SERVER_GROUP, "createWhenCountAtLeast must be 2", "serverGroup.createWhenCountAtLeast")
        }
        if (group.enabled == null) {
            return BackendConfigError(BackendConfigErrorCode.INVALID_SERVER_GROUP, "Server group enabled flag is missing", "serverGroup.enabled")
        }
        val enabledCount = servers.count { it.enabled == true }
        if (enabledCount >= 2 && group.enabled != true) {
            return BackendConfigError(BackendConfigErrorCode.INVALID_SERVER_GROUP, "Server group must be enabled when two or more servers are enabled", "serverGroup.enabled")
        }
        return null
    }

    private fun requireGeo(geo: BackendGeoDto?): BackendConfigError? {
        if (geo == null) {
            return missing("geo")
        }
        val preset = geo.sourcePreset?.trim().orEmpty()
        if (preset.isBlank() || !BackendGeoSourceRegistry.isSupportedPreset(preset)) {
            return BackendConfigError(BackendConfigErrorCode.INVALID_GEO_SOURCE, "Unsupported geo sourcePreset: $preset", "geo.sourcePreset")
        }
        if (geo.sourceAddress.isNullOrBlank()) {
            return BackendConfigError(BackendConfigErrorCode.INVALID_GEO_SOURCE, "Geo sourceAddress is required", "geo.sourceAddress")
        }
        val files = geo.requiredFiles.orEmpty()
        if (!files.contains("geoip.dat") || !files.contains("geosite.dat")) {
            return BackendConfigError(
                BackendConfigErrorCode.INVALID_REQUIRED_GEO_FILES,
                "Geo requiredFiles must contain geoip.dat and geosite.dat",
                "geo.requiredFiles"
            )
        }
        return null
    }

    private fun requireSettingsDefaults(defaults: BackendSettingsDefaultsDto?): BackendConfigError? {
        if (defaults == null) {
            return missing("settingsDefaults")
        }
        val requiredFields = listOf(
            defaults.speedDisplayEnabled,
            defaults.ipv6Enabled,
            defaults.preferIpv6,
            defaults.localDnsEnabled,
            defaults.fakeDnsEnabled,
            defaults.appendHttpProxyToVpn,
            defaults.vpnDns,
            defaults.vpnBypassLanMode,
            defaults.vpnInterfaceAddressProfile,
            defaults.vpnMtu,
            defaults.hevTunEnabled,
            defaults.hevTunLogLevel,
            defaults.hevTunRwTimeout,
            defaults.sniffingEnabled,
            defaults.routeOnlyEnabled,
            defaults.allowInsecure,
            defaults.localProxyEnabled,
            defaults.dynamicLocalProxyPort,
            defaults.socksUdpEnabled,
            defaults.remoteDns,
            defaults.domesticDns,
            defaults.dnsHosts,
            defaults.coreLogLevel,
            defaults.outboundDomainResolveMethod,
            defaults.muxEnabled,
            defaults.muxTcpConcurrency,
            defaults.muxXudpConcurrency,
            defaults.muxXudpQuic,
            defaults.fragmentEnabled,
            defaults.fragmentLength,
            defaults.fragmentInterval,
            defaults.fragmentPackets,
            defaults.delayTestUrl,
            defaults.ipInfoUrl,
            defaults.mode
        )
        if (requiredFields.any { it == null }) {
            return BackendConfigError(BackendConfigErrorCode.INVALID_SETTINGS, "settingsDefaults contains null fields", "settingsDefaults")
        }
        return null
    }

    private fun requireFeatures(feature: BackendFeatureDto?): BackendConfigError? {
        if (feature == null) {
            return missing("feature")
        }
        val requiredFields = listOf(
            feature.simplifiedMainScreenEnabled,
            feature.routingMenuEnabled,
            feature.autostartMenuEnabled,
            feature.manualConnectionCheckEnabled,
            feature.reportUploadEnabled,
            feature.updateCheckEnabled,
            feature.subscriptionExpiryEnabled
        )
        if (requiredFields.any { it == null }) {
            return BackendConfigError(BackendConfigErrorCode.MISSING_REQUIRED_SECTION, "feature contains null fields", "feature")
        }
        return null
    }

    private fun validateSettingsDependencies(
        defaults: BackendSettingsDefaultsDto?,
        overrides: BackendSettingsOverridesDto?
    ): BackendConfigError? {
        if (defaults == null) return missing("settingsDefaults")
        val localProxyEnabled = overrides?.localProxyEnabled?.value ?: defaults.localProxyEnabled ?: false
        val appendHttpProxy = overrides?.appendHttpProxyToVpn?.value ?: defaults.appendHttpProxyToVpn ?: false
        val hevTunEnabled = overrides?.hevTunEnabled?.value ?: defaults.hevTunEnabled ?: false

        if (hevTunEnabled && !localProxyEnabled) {
            return BackendConfigError(
                BackendConfigErrorCode.INVALID_SETTING_DEPENDENCY,
                "hevTunEnabled requires localProxyEnabled",
                "settingsDefaults.hevTunEnabled"
            )
        }
        if (!localProxyEnabled && appendHttpProxy) {
            return BackendConfigError(
                BackendConfigErrorCode.INVALID_SETTING_DEPENDENCY,
                "appendHttpProxyToVpn cannot be true when localProxyEnabled is false",
                "settingsDefaults.appendHttpProxyToVpn"
            )
        }
        return null
    }

    private fun missing(field: String): BackendConfigError {
        return BackendConfigError(
            BackendConfigErrorCode.MISSING_REQUIRED_SECTION,
            "Missing required section: $field",
            field
        )
    }

    data class Result(
        val dto: BackendConfigDto? = null,
        val error: BackendConfigError? = null
    ) {
        companion object {
            fun success(dto: BackendConfigDto): Result = Result(dto = dto)
            fun failure(error: BackendConfigError): Result = Result(error = error)
        }

        val isSuccess: Boolean
            get() = dto != null && error == null
    }
}
