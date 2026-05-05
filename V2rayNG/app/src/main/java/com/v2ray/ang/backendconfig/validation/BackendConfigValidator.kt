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
import java.nio.charset.StandardCharsets

class BackendConfigValidator {
    fun parse(rawJson: String): Result {
        validateRawSize(rawJson)?.let { return Result.failure(it) }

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
        validateLimits(dto)?.let { return Result.failure(it) }

        return Result.success(dto)
    }

    fun validateRawSize(rawJson: String): BackendConfigError? {
        if (rawJson.isBlank()) {
            return BackendConfigError(
                BackendConfigErrorCode.PARSE_ERROR,
                "Backend config payload is empty"
            )
        }
        val sizeBytes = rawJson.toByteArray(StandardCharsets.UTF_8).size
        if (sizeBytes > MAX_CONFIG_BYTES) {
            return BackendConfigError(
                BackendConfigErrorCode.CONFIG_TOO_LARGE,
                "Backend config exceeds max size of $MAX_CONFIG_BYTES bytes",
                "rawJson"
            )
        }
        return null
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
        files.forEachIndexed { index, fileName ->
            validateGeoFileName(fileName, "geo.requiredFiles[$index]")?.let { return it }
        }
        if (!files.contains("geoip.dat") || !files.contains("geosite.dat")) {
            return BackendConfigError(
                BackendConfigErrorCode.INVALID_REQUIRED_GEO_FILES,
                "Geo requiredFiles must contain geoip.dat and geosite.dat",
                "geo.requiredFiles"
            )
        }
        return null
    }

    fun validateLimits(dto: BackendConfigDto): BackendConfigError? {
        val servers = dto.servers.orEmpty()
        if (servers.size > MAX_SERVERS) {
            return BackendConfigError(
                BackendConfigErrorCode.TOO_MANY_SERVERS,
                "Backend config contains more than $MAX_SERVERS servers",
                "servers"
            )
        }
        val enabledServers = servers.count { it.enabled == true }
        if (enabledServers > MAX_ENABLED_SERVERS) {
            return BackendConfigError(
                BackendConfigErrorCode.TOO_MANY_ENABLED_SERVERS,
                "Backend config contains more than $MAX_ENABLED_SERVERS enabled servers",
                "servers"
            )
        }
        servers.forEachIndexed { index, server ->
            validateLength(server.id, MAX_SERVER_ID_LENGTH, "servers[$index].id")?.let { return it }
            validateLength(server.remarks, MAX_SERVER_REMARKS_LENGTH, "servers[$index].remarks")?.let { return it }
            validatePayloadLength(server.payload, "servers[$index].payload")?.let { return it }
        }

        dto.serverGroup?.let { group ->
            validateLength(group.id, MAX_SERVER_GROUP_ID_LENGTH, "serverGroup.id")?.let { return it }
            validateLength(group.remarks, MAX_SERVER_GROUP_REMARKS_LENGTH, "serverGroup.remarks")?.let { return it }
        }

        dto.ui?.let { ui ->
            validateLength(ui.appVersionLabel, MAX_UI_LABEL_LENGTH, "ui.appVersionLabel")?.let { return it }
            validateLength(ui.subscriptionExpiresAt, MAX_SETTING_STRING_LENGTH, "ui.subscriptionExpiresAt")?.let { return it }
        }

        dto.geo?.requiredFiles?.let { files ->
            if (files.size > MAX_REQUIRED_GEO_FILES) {
                return BackendConfigError(
                    BackendConfigErrorCode.TOO_MANY_GEO_FILES,
                    "Backend config contains more than $MAX_REQUIRED_GEO_FILES geo files",
                    "geo.requiredFiles"
                )
            }
        }

        dto.settingsDefaults?.let { defaults ->
            validateLength(defaults.vpnDns, MAX_SETTING_STRING_LENGTH, "settingsDefaults.vpnDns")?.let { return it }
            validateLength(defaults.vpnBypassLanMode, MAX_SETTING_STRING_LENGTH, "settingsDefaults.vpnBypassLanMode")?.let { return it }
            validateLength(defaults.vpnInterfaceAddressProfile, MAX_SETTING_STRING_LENGTH, "settingsDefaults.vpnInterfaceAddressProfile")?.let { return it }
            validateLength(defaults.hevTunLogLevel, MAX_SETTING_STRING_LENGTH, "settingsDefaults.hevTunLogLevel")?.let { return it }
            validateLength(defaults.hevTunRwTimeout, MAX_SETTING_STRING_LENGTH, "settingsDefaults.hevTunRwTimeout")?.let { return it }
            validateDnsList(defaults.remoteDns, "settingsDefaults.remoteDns")?.let { return it }
            validateDnsList(defaults.domesticDns, "settingsDefaults.domesticDns")?.let { return it }
            validateDnsHostsList(defaults.dnsHosts, "settingsDefaults.dnsHosts")?.let { return it }
            validateLength(defaults.coreLogLevel, MAX_SETTING_STRING_LENGTH, "settingsDefaults.coreLogLevel")?.let { return it }
            validateLength(defaults.outboundDomainResolveMethod, MAX_SETTING_STRING_LENGTH, "settingsDefaults.outboundDomainResolveMethod")?.let { return it }
            validateLength(defaults.muxXudpQuic, MAX_SETTING_STRING_LENGTH, "settingsDefaults.muxXudpQuic")?.let { return it }
            validateLength(defaults.fragmentLength, MAX_SETTING_STRING_LENGTH, "settingsDefaults.fragmentLength")?.let { return it }
            validateLength(defaults.fragmentInterval, MAX_SETTING_STRING_LENGTH, "settingsDefaults.fragmentInterval")?.let { return it }
            validateLength(defaults.fragmentPackets, MAX_SETTING_STRING_LENGTH, "settingsDefaults.fragmentPackets")?.let { return it }
            validateLength(defaults.delayTestUrl, MAX_SETTING_STRING_LENGTH, "settingsDefaults.delayTestUrl")?.let { return it }
            validateLength(defaults.ipInfoUrl, MAX_SETTING_STRING_LENGTH, "settingsDefaults.ipInfoUrl")?.let { return it }
            validateLength(defaults.mode, MAX_SETTING_STRING_LENGTH, "settingsDefaults.mode")?.let { return it }
        }

        dto.settingsOverrides?.let { overrides ->
            validateLength(overrides.vpnDns?.value, MAX_SETTING_STRING_LENGTH, "settingsOverrides.vpnDns.value")?.let { return it }
            validateLength(overrides.vpnBypassLanMode?.value, MAX_SETTING_STRING_LENGTH, "settingsOverrides.vpnBypassLanMode.value")?.let { return it }
            validateLength(overrides.vpnInterfaceAddressProfile?.value, MAX_SETTING_STRING_LENGTH, "settingsOverrides.vpnInterfaceAddressProfile.value")?.let { return it }
            validateLength(overrides.hevTunLogLevel?.value, MAX_SETTING_STRING_LENGTH, "settingsOverrides.hevTunLogLevel.value")?.let { return it }
            validateLength(overrides.hevTunRwTimeout?.value, MAX_SETTING_STRING_LENGTH, "settingsOverrides.hevTunRwTimeout.value")?.let { return it }
            validateDnsList(overrides.remoteDns?.value, "settingsOverrides.remoteDns.value")?.let { return it }
            validateDnsList(overrides.domesticDns?.value, "settingsOverrides.domesticDns.value")?.let { return it }
            validateDnsHostsList(overrides.dnsHosts?.value, "settingsOverrides.dnsHosts.value")?.let { return it }
            validateLength(overrides.coreLogLevel?.value, MAX_SETTING_STRING_LENGTH, "settingsOverrides.coreLogLevel.value")?.let { return it }
            validateLength(overrides.outboundDomainResolveMethod?.value, MAX_SETTING_STRING_LENGTH, "settingsOverrides.outboundDomainResolveMethod.value")?.let { return it }
            validateLength(overrides.muxXudpQuic?.value, MAX_SETTING_STRING_LENGTH, "settingsOverrides.muxXudpQuic.value")?.let { return it }
            validateLength(overrides.fragmentLength?.value, MAX_SETTING_STRING_LENGTH, "settingsOverrides.fragmentLength.value")?.let { return it }
            validateLength(overrides.fragmentInterval?.value, MAX_SETTING_STRING_LENGTH, "settingsOverrides.fragmentInterval.value")?.let { return it }
            validateLength(overrides.fragmentPackets?.value, MAX_SETTING_STRING_LENGTH, "settingsOverrides.fragmentPackets.value")?.let { return it }
            validateLength(overrides.delayTestUrl?.value, MAX_SETTING_STRING_LENGTH, "settingsOverrides.delayTestUrl.value")?.let { return it }
            validateLength(overrides.ipInfoUrl?.value, MAX_SETTING_STRING_LENGTH, "settingsOverrides.ipInfoUrl.value")?.let { return it }
            validateLength(overrides.mode?.value, MAX_SETTING_STRING_LENGTH, "settingsOverrides.mode.value")?.let { return it }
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

    private fun validateLength(value: String?, maxLength: Int, field: String): BackendConfigError? {
        if (value != null && value.length > maxLength) {
            return BackendConfigError(
                BackendConfigErrorCode.FIELD_TOO_LONG,
                "$field exceeds max length of $maxLength characters",
                field
            )
        }
        return null
    }

    private fun validatePayloadLength(value: String?, field: String): BackendConfigError? {
        if (value != null && value.length > MAX_SERVER_PAYLOAD_LENGTH) {
            return BackendConfigError(
                BackendConfigErrorCode.SERVER_PAYLOAD_TOO_LARGE,
                "$field exceeds max length of $MAX_SERVER_PAYLOAD_LENGTH characters",
                field
            )
        }
        return null
    }

    private fun validateDnsList(values: List<String>?, field: String): BackendConfigError? {
        if (values == null) {
            return null
        }
        if (values.size > MAX_DNS_LIST_SIZE) {
            return BackendConfigError(
                BackendConfigErrorCode.FIELD_TOO_LONG,
                "$field contains more than $MAX_DNS_LIST_SIZE entries",
                field
            )
        }
        values.forEachIndexed { index, value ->
            if (value.length > MAX_DNS_ENTRY_LENGTH) {
                return BackendConfigError(
                    BackendConfigErrorCode.FIELD_TOO_LONG,
                    "$field[$index] exceeds max length of $MAX_DNS_ENTRY_LENGTH characters",
                    "$field[$index]"
                )
            }
        }
        return null
    }

    private fun validateDnsHostsList(values: List<String>?, field: String): BackendConfigError? {
        if (values == null) {
            return null
        }
        if (values.size > MAX_DNS_HOSTS_LIST_SIZE) {
            return BackendConfigError(
                BackendConfigErrorCode.FIELD_TOO_LONG,
                "$field contains more than $MAX_DNS_HOSTS_LIST_SIZE entries",
                field
            )
        }
        values.forEachIndexed { index, value ->
            if (value.length > MAX_DNS_HOSTS_ENTRY_LENGTH) {
                return BackendConfigError(
                    BackendConfigErrorCode.FIELD_TOO_LONG,
                    "$field[$index] exceeds max length of $MAX_DNS_HOSTS_ENTRY_LENGTH characters",
                    "$field[$index]"
                )
            }
        }
        return null
    }

    private fun validateGeoFileName(value: String?, field: String): BackendConfigError? {
        val fileName = value?.trim().orEmpty()
        if (fileName.isBlank()) {
            return BackendConfigError(
                BackendConfigErrorCode.INVALID_GEO_FILE_NAME,
                "Geo file name must not be blank",
                field
            )
        }
        if (fileName.length > MAX_GEO_FILE_NAME_LENGTH) {
            return BackendConfigError(
                BackendConfigErrorCode.INVALID_GEO_FILE_NAME,
                "Geo file name exceeds max length of $MAX_GEO_FILE_NAME_LENGTH characters",
                field
            )
        }
        if (fileName.contains('/') || fileName.contains('\\') || fileName.contains("..") || !SAFE_GEO_FILE_NAME.matches(fileName)) {
            return BackendConfigError(
                BackendConfigErrorCode.INVALID_GEO_FILE_NAME,
                "Geo file name contains unsupported characters",
                field
            )
        }
        return null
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

    companion object {
        private const val MAX_CONFIG_BYTES = 262_144
        private const val MAX_SERVERS = 32
        private const val MAX_ENABLED_SERVERS = 32
        private const val MAX_SERVER_ID_LENGTH = 64
        private const val MAX_SERVER_REMARKS_LENGTH = 128
        private const val MAX_SERVER_PAYLOAD_LENGTH = 16_384
        private const val MAX_SERVER_GROUP_ID_LENGTH = 64
        private const val MAX_SERVER_GROUP_REMARKS_LENGTH = 128
        private const val MAX_UI_LABEL_LENGTH = 64
        private const val MAX_REQUIRED_GEO_FILES = 8
        private const val MAX_GEO_FILE_NAME_LENGTH = 64
        private const val MAX_DNS_LIST_SIZE = 8
        private const val MAX_DNS_ENTRY_LENGTH = 128
        private const val MAX_DNS_HOSTS_LIST_SIZE = 64
        private const val MAX_DNS_HOSTS_ENTRY_LENGTH = 256
        private const val MAX_SETTING_STRING_LENGTH = 512
        private val SAFE_GEO_FILE_NAME = Regex("^[A-Za-z0-9._-]+$")
    }
}
