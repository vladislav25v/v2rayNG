package com.v2ray.ang.backendconfig.dto

data class BackendConfigDto(
    val version: Int? = null,
    val schemaVersion: Int? = null,
    val ui: BackendUiDto? = null,
    val servers: List<BackendServerDto>? = null,
    val serverGroup: BackendServerGroupDto? = null,
    val geo: BackendGeoDto? = null,
    val settingsDefaults: BackendSettingsDefaultsDto? = null,
    val settingsOverrides: BackendSettingsOverridesDto? = null,
    val feature: BackendFeatureDto? = null
)

data class BackendUiDto(
    val subscriptionExpiresAt: String? = null,
    val appVersionLabel: String? = null
)

data class BackendServerDto(
    val id: String? = null,
    val remarks: String? = null,
    val importFormat: String? = null,
    val payload: String? = null,
    val enabled: Boolean? = null
)

data class BackendServerGroupDto(
    val id: String? = null,
    val remarks: String? = null,
    val strategy: String? = null,
    val syncPolicy: String? = null,
    val createWhenCountAtLeast: Int? = null,
    val enabled: Boolean? = null
)

data class BackendGeoDto(
    val sourcePreset: String? = null,
    val sourceAddress: String? = null,
    val requiredFiles: List<String>? = null
)

data class BackendBooleanOverrideDto(
    val value: Boolean? = null,
    val locked: Boolean? = null
)

data class BackendStringOverrideDto(
    val value: String? = null,
    val locked: Boolean? = null
)

data class BackendIntOverrideDto(
    val value: Int? = null,
    val locked: Boolean? = null
)

data class BackendStringListOverrideDto(
    val value: List<String>? = null,
    val locked: Boolean? = null
)

data class BackendSettingsDefaultsDto(
    val speedDisplayEnabled: Boolean? = null,
    val ipv6Enabled: Boolean? = null,
    val preferIpv6: Boolean? = null,
    val localDnsEnabled: Boolean? = null,
    val fakeDnsEnabled: Boolean? = null,
    val appendHttpProxyToVpn: Boolean? = null,
    val vpnDns: String? = null,
    val vpnBypassLanMode: String? = null,
    val vpnInterfaceAddressProfile: String? = null,
    val vpnMtu: Int? = null,
    val hevTunEnabled: Boolean? = null,
    val hevTunLogLevel: String? = null,
    val hevTunRwTimeout: String? = null,
    val sniffingEnabled: Boolean? = null,
    val routeOnlyEnabled: Boolean? = null,
    val allowInsecure: Boolean? = null,
    val localProxyEnabled: Boolean? = null,
    val dynamicLocalProxyPort: Boolean? = null,
    val socksUdpEnabled: Boolean? = null,
    val remoteDns: List<String>? = null,
    val domesticDns: List<String>? = null,
    val dnsHosts: List<String>? = null,
    val coreLogLevel: String? = null,
    val outboundDomainResolveMethod: String? = null,
    val muxEnabled: Boolean? = null,
    val muxTcpConcurrency: Int? = null,
    val muxXudpConcurrency: Int? = null,
    val muxXudpQuic: String? = null,
    val fragmentEnabled: Boolean? = null,
    val fragmentLength: String? = null,
    val fragmentInterval: String? = null,
    val fragmentPackets: String? = null,
    val delayTestUrl: String? = null,
    val ipInfoUrl: String? = null,
    val mode: String? = null
)

data class BackendSettingsOverridesDto(
    val speedDisplayEnabled: BackendBooleanOverrideDto? = null,
    val ipv6Enabled: BackendBooleanOverrideDto? = null,
    val preferIpv6: BackendBooleanOverrideDto? = null,
    val localDnsEnabled: BackendBooleanOverrideDto? = null,
    val fakeDnsEnabled: BackendBooleanOverrideDto? = null,
    val appendHttpProxyToVpn: BackendBooleanOverrideDto? = null,
    val vpnDns: BackendStringOverrideDto? = null,
    val vpnBypassLanMode: BackendStringOverrideDto? = null,
    val vpnInterfaceAddressProfile: BackendStringOverrideDto? = null,
    val vpnMtu: BackendIntOverrideDto? = null,
    val hevTunEnabled: BackendBooleanOverrideDto? = null,
    val hevTunLogLevel: BackendStringOverrideDto? = null,
    val hevTunRwTimeout: BackendStringOverrideDto? = null,
    val sniffingEnabled: BackendBooleanOverrideDto? = null,
    val routeOnlyEnabled: BackendBooleanOverrideDto? = null,
    val allowInsecure: BackendBooleanOverrideDto? = null,
    val localProxyEnabled: BackendBooleanOverrideDto? = null,
    val dynamicLocalProxyPort: BackendBooleanOverrideDto? = null,
    val socksUdpEnabled: BackendBooleanOverrideDto? = null,
    val remoteDns: BackendStringListOverrideDto? = null,
    val domesticDns: BackendStringListOverrideDto? = null,
    val dnsHosts: BackendStringListOverrideDto? = null,
    val coreLogLevel: BackendStringOverrideDto? = null,
    val outboundDomainResolveMethod: BackendStringOverrideDto? = null,
    val muxEnabled: BackendBooleanOverrideDto? = null,
    val muxTcpConcurrency: BackendIntOverrideDto? = null,
    val muxXudpConcurrency: BackendIntOverrideDto? = null,
    val muxXudpQuic: BackendStringOverrideDto? = null,
    val fragmentEnabled: BackendBooleanOverrideDto? = null,
    val fragmentLength: BackendStringOverrideDto? = null,
    val fragmentInterval: BackendStringOverrideDto? = null,
    val fragmentPackets: BackendStringOverrideDto? = null,
    val delayTestUrl: BackendStringOverrideDto? = null,
    val ipInfoUrl: BackendStringOverrideDto? = null,
    val mode: BackendStringOverrideDto? = null
)

data class BackendFeatureDto(
    val simplifiedMainScreenEnabled: Boolean? = null,
    val routingMenuEnabled: Boolean? = null,
    val autostartMenuEnabled: Boolean? = null,
    val manualConnectionCheckEnabled: Boolean? = null,
    val reportUploadEnabled: Boolean? = null,
    val updateCheckEnabled: Boolean? = null,
    val subscriptionExpiryEnabled: Boolean? = null
)
