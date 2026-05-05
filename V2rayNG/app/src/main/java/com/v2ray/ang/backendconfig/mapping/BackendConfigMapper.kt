package com.v2ray.ang.backendconfig.mapping

import com.v2ray.ang.AppConfig
import com.v2ray.ang.backendconfig.BackendGeoSourceRegistry
import com.v2ray.ang.backendconfig.dto.BackendConfigDto
import com.v2ray.ang.backendconfig.dto.BackendSettingsDefaultsDto
import com.v2ray.ang.backendconfig.dto.BackendSettingsOverridesDto
import com.v2ray.ang.backendconfig.model.BackendFeatureState
import com.v2ray.ang.backendconfig.model.BackendResolvedServer
import com.v2ray.ang.backendconfig.model.BackendResolvedServerGroup
import com.v2ray.ang.backendconfig.model.BackendResolvedSetting
import com.v2ray.ang.backendconfig.model.BackendSettingMode
import com.v2ray.ang.backendconfig.model.BackendSettingStorageType
import com.v2ray.ang.backendconfig.model.BackendUiState
import com.v2ray.ang.backendconfig.model.BackendGeoSelectionState
import com.v2ray.ang.backendconfig.model.ResolvedBackendConfig

class BackendConfigMapper {
    fun map(dto: BackendConfigDto): ResolvedBackendConfig {
        val defaults = requireNotNull(dto.settingsDefaults)
        val overrides = dto.settingsOverrides

        val servers = requireNotNull(dto.servers).map {
            BackendResolvedServer(
                id = requireNotNull(it.id).trim(),
                remarks = requireNotNull(it.remarks).trim(),
                importFormat = requireNotNull(it.importFormat).trim(),
                payload = requireNotNull(it.payload).trim(),
                enabled = requireNotNull(it.enabled)
            )
        }

        val serverGroupDto = requireNotNull(dto.serverGroup)
        val serverGroup = BackendResolvedServerGroup(
            id = requireNotNull(serverGroupDto.id).trim(),
            remarks = requireNotNull(serverGroupDto.remarks).trim(),
            strategy = requireNotNull(serverGroupDto.strategy).trim(),
            syncPolicy = requireNotNull(serverGroupDto.syncPolicy).trim(),
            createWhenCountAtLeast = requireNotNull(serverGroupDto.createWhenCountAtLeast),
            enabled = requireNotNull(serverGroupDto.enabled)
        )

        val geoDto = requireNotNull(dto.geo)
        val geo = BackendGeoSelectionState(
            sourcePreset = requireNotNull(geoDto.sourcePreset).trim(),
            sourceAddress = requireNotNull(geoDto.sourceAddress).trim(),
            requiredFiles = requireNotNull(geoDto.requiredFiles).map { it.trim() }
        )

        val uiDto = requireNotNull(dto.ui)
        val ui = BackendUiState(
            subscriptionExpiresAt = uiDto.subscriptionExpiresAt,
            appVersionLabel = uiDto.appVersionLabel
        )

        val featureDto = requireNotNull(dto.feature)
        val feature = BackendFeatureState(
            simplifiedMainScreenEnabled = requireNotNull(featureDto.simplifiedMainScreenEnabled),
            routingMenuEnabled = requireNotNull(featureDto.routingMenuEnabled),
            autostartMenuEnabled = requireNotNull(featureDto.autostartMenuEnabled),
            manualConnectionCheckEnabled = requireNotNull(featureDto.manualConnectionCheckEnabled),
            reportUploadEnabled = requireNotNull(featureDto.reportUploadEnabled),
            updateCheckEnabled = requireNotNull(featureDto.updateCheckEnabled),
            subscriptionExpiryEnabled = requireNotNull(featureDto.subscriptionExpiryEnabled)
        )

        return ResolvedBackendConfig(
            version = requireNotNull(dto.version),
            schemaVersion = requireNotNull(dto.schemaVersion),
            ui = ui,
            servers = servers,
            serverGroup = serverGroup,
            geo = geo,
            settings = mapSettings(defaults, overrides),
            feature = feature
        )
    }

    private fun mapSettings(
        defaults: BackendSettingsDefaultsDto,
        overrides: BackendSettingsOverridesDto?
    ): List<BackendResolvedSetting> {
        return listOf(
            bool("speedDisplayEnabled", AppConfig.PREF_SPEED_ENABLED, BackendSettingMode.BACKEND_DEFAULT, defaults.speedDisplayEnabled, overrides?.speedDisplayEnabled?.value, overrides?.speedDisplayEnabled?.locked),
            bool("ipv6Enabled", AppConfig.PREF_IPV6_ENABLED, BackendSettingMode.BACKEND_DEFAULT, defaults.ipv6Enabled, overrides?.ipv6Enabled?.value, overrides?.ipv6Enabled?.locked),
            bool("preferIpv6", AppConfig.PREF_PREFER_IPV6, BackendSettingMode.BACKEND_DEFAULT, defaults.preferIpv6, overrides?.preferIpv6?.value, overrides?.preferIpv6?.locked),
            bool("localDnsEnabled", AppConfig.PREF_LOCAL_DNS_ENABLED, BackendSettingMode.BACKEND_OVERRIDE_ALLOWED, defaults.localDnsEnabled, overrides?.localDnsEnabled?.value, overrides?.localDnsEnabled?.locked),
            bool("fakeDnsEnabled", AppConfig.PREF_FAKE_DNS_ENABLED, BackendSettingMode.BACKEND_OVERRIDE_ALLOWED, defaults.fakeDnsEnabled, overrides?.fakeDnsEnabled?.value, overrides?.fakeDnsEnabled?.locked),
            bool("appendHttpProxyToVpn", AppConfig.PREF_APPEND_HTTP_PROXY, BackendSettingMode.BACKEND_OVERRIDE_ALLOWED, defaults.appendHttpProxyToVpn, overrides?.appendHttpProxyToVpn?.value, overrides?.appendHttpProxyToVpn?.locked),
            string("vpnDns", AppConfig.PREF_VPN_DNS, BackendSettingMode.BACKEND_DEFAULT, requireNotNull(defaults.vpnDns), overrides?.vpnDns?.value, overrides?.vpnDns?.locked),
            string("vpnBypassLanMode", AppConfig.PREF_VPN_BYPASS_LAN, BackendSettingMode.BACKEND_OVERRIDE_ALLOWED, mapVpnBypassLanMode(requireNotNull(defaults.vpnBypassLanMode)), overrides?.vpnBypassLanMode?.value?.let(::mapVpnBypassLanMode), overrides?.vpnBypassLanMode?.locked),
            string("vpnInterfaceAddressProfile", AppConfig.PREF_VPN_INTERFACE_ADDRESS_CONFIG_INDEX, BackendSettingMode.BACKEND_DEFAULT, mapVpnInterfaceProfile(requireNotNull(defaults.vpnInterfaceAddressProfile)), overrides?.vpnInterfaceAddressProfile?.value?.let(::mapVpnInterfaceProfile), overrides?.vpnInterfaceAddressProfile?.locked),
            string("vpnMtu", AppConfig.PREF_VPN_MTU, BackendSettingMode.BACKEND_DEFAULT, requireNotNull(defaults.vpnMtu).toString(), overrides?.vpnMtu?.value?.toString(), overrides?.vpnMtu?.locked),
            bool("hevTunEnabled", AppConfig.PREF_USE_HEV_TUNNEL, BackendSettingMode.BACKEND_OVERRIDE_ALLOWED, defaults.hevTunEnabled, overrides?.hevTunEnabled?.value, overrides?.hevTunEnabled?.locked),
            string("hevTunLogLevel", AppConfig.PREF_HEV_TUNNEL_LOGLEVEL, BackendSettingMode.BACKEND_DEFAULT, requireNotNull(defaults.hevTunLogLevel), overrides?.hevTunLogLevel?.value, overrides?.hevTunLogLevel?.locked),
            string("hevTunRwTimeout", AppConfig.PREF_HEV_TUNNEL_RW_TIMEOUT, BackendSettingMode.BACKEND_DEFAULT, requireNotNull(defaults.hevTunRwTimeout), overrides?.hevTunRwTimeout?.value, overrides?.hevTunRwTimeout?.locked),
            bool("sniffingEnabled", AppConfig.PREF_SNIFFING_ENABLED, BackendSettingMode.BACKEND_OVERRIDE_ALLOWED, defaults.sniffingEnabled, overrides?.sniffingEnabled?.value, overrides?.sniffingEnabled?.locked),
            bool("routeOnlyEnabled", AppConfig.PREF_ROUTE_ONLY_ENABLED, BackendSettingMode.BACKEND_OVERRIDE_ALLOWED, defaults.routeOnlyEnabled, overrides?.routeOnlyEnabled?.value, overrides?.routeOnlyEnabled?.locked),
            bool("allowInsecure", AppConfig.PREF_ALLOW_INSECURE, BackendSettingMode.BACKEND_FORCED, defaults.allowInsecure, overrides?.allowInsecure?.value, overrides?.allowInsecure?.locked),
            bool("localProxyEnabled", AppConfig.PREF_ENABLE_LOCAL_PROXY, BackendSettingMode.BACKEND_OVERRIDE_ALLOWED, defaults.localProxyEnabled, overrides?.localProxyEnabled?.value, overrides?.localProxyEnabled?.locked),
            bool("dynamicLocalProxyPort", AppConfig.PREF_DYNAMIC_SOCKS_PORT, BackendSettingMode.BACKEND_DEFAULT, defaults.dynamicLocalProxyPort, overrides?.dynamicLocalProxyPort?.value, overrides?.dynamicLocalProxyPort?.locked),
            bool("socksUdpEnabled", AppConfig.PREF_SOCKS_ENABLE_UDP, BackendSettingMode.BACKEND_OVERRIDE_ALLOWED, defaults.socksUdpEnabled, overrides?.socksUdpEnabled?.value, overrides?.socksUdpEnabled?.locked),
            string("remoteDns", AppConfig.PREF_REMOTE_DNS, BackendSettingMode.BACKEND_DEFAULT, requireNotNull(defaults.remoteDns).joinToString(","), overrides?.remoteDns?.value?.joinToString(","), overrides?.remoteDns?.locked),
            string("domesticDns", AppConfig.PREF_DOMESTIC_DNS, BackendSettingMode.BACKEND_DEFAULT, requireNotNull(defaults.domesticDns).joinToString(","), overrides?.domesticDns?.value?.joinToString(","), overrides?.domesticDns?.locked),
            string("dnsHosts", AppConfig.PREF_DNS_HOSTS, BackendSettingMode.BACKEND_OVERRIDE_ALLOWED, requireNotNull(defaults.dnsHosts).joinToString(","), overrides?.dnsHosts?.value?.joinToString(","), overrides?.dnsHosts?.locked),
            string("coreLogLevel", AppConfig.PREF_LOGLEVEL, BackendSettingMode.BACKEND_DEFAULT, requireNotNull(defaults.coreLogLevel), overrides?.coreLogLevel?.value, overrides?.coreLogLevel?.locked),
            string("outboundDomainResolveMethod", AppConfig.PREF_OUTBOUND_DOMAIN_RESOLVE_METHOD, BackendSettingMode.BACKEND_OVERRIDE_ALLOWED, mapOutboundDomainResolveMethod(requireNotNull(defaults.outboundDomainResolveMethod)), overrides?.outboundDomainResolveMethod?.value?.let(::mapOutboundDomainResolveMethod), overrides?.outboundDomainResolveMethod?.locked),
            bool("muxEnabled", AppConfig.PREF_MUX_ENABLED, BackendSettingMode.BACKEND_DEFAULT, defaults.muxEnabled, overrides?.muxEnabled?.value, overrides?.muxEnabled?.locked),
            string("muxTcpConcurrency", AppConfig.PREF_MUX_CONCURRENCY, BackendSettingMode.BACKEND_DEFAULT, requireNotNull(defaults.muxTcpConcurrency).toString(), overrides?.muxTcpConcurrency?.value?.toString(), overrides?.muxTcpConcurrency?.locked),
            string("muxXudpConcurrency", AppConfig.PREF_MUX_XUDP_CONCURRENCY, BackendSettingMode.BACKEND_DEFAULT, requireNotNull(defaults.muxXudpConcurrency).toString(), overrides?.muxXudpConcurrency?.value?.toString(), overrides?.muxXudpConcurrency?.locked),
            string("muxXudpQuic", AppConfig.PREF_MUX_XUDP_QUIC, BackendSettingMode.BACKEND_DEFAULT, requireNotNull(defaults.muxXudpQuic), overrides?.muxXudpQuic?.value, overrides?.muxXudpQuic?.locked),
            bool("fragmentEnabled", AppConfig.PREF_FRAGMENT_ENABLED, BackendSettingMode.BACKEND_OVERRIDE_ALLOWED, defaults.fragmentEnabled, overrides?.fragmentEnabled?.value, overrides?.fragmentEnabled?.locked),
            string("fragmentLength", AppConfig.PREF_FRAGMENT_LENGTH, BackendSettingMode.BACKEND_OVERRIDE_ALLOWED, requireNotNull(defaults.fragmentLength), overrides?.fragmentLength?.value, overrides?.fragmentLength?.locked),
            string("fragmentInterval", AppConfig.PREF_FRAGMENT_INTERVAL, BackendSettingMode.BACKEND_OVERRIDE_ALLOWED, requireNotNull(defaults.fragmentInterval), overrides?.fragmentInterval?.value, overrides?.fragmentInterval?.locked),
            string("fragmentPackets", AppConfig.PREF_FRAGMENT_PACKETS, BackendSettingMode.BACKEND_OVERRIDE_ALLOWED, requireNotNull(defaults.fragmentPackets), overrides?.fragmentPackets?.value, overrides?.fragmentPackets?.locked),
            string("delayTestUrl", AppConfig.PREF_DELAY_TEST_URL, BackendSettingMode.BACKEND_DEFAULT, requireNotNull(defaults.delayTestUrl), overrides?.delayTestUrl?.value, overrides?.delayTestUrl?.locked),
            string("ipInfoUrl", AppConfig.PREF_IP_API_URL, BackendSettingMode.BACKEND_DEFAULT, requireNotNull(defaults.ipInfoUrl), overrides?.ipInfoUrl?.value, overrides?.ipInfoUrl?.locked),
            string("mode", AppConfig.PREF_MODE, BackendSettingMode.BACKEND_FORCED, mapMode(requireNotNull(defaults.mode)), overrides?.mode?.value?.let(::mapMode), overrides?.mode?.locked)
        )
    }

    private fun bool(
        fieldName: String,
        preferenceKey: String,
        mode: BackendSettingMode,
        defaultValue: Boolean?,
        overrideValue: Boolean?,
        locked: Boolean?
    ) = BackendResolvedSetting(
        fieldName = fieldName,
        preferenceKey = preferenceKey,
        storageType = BackendSettingStorageType.BOOLEAN,
        mode = mode,
        defaultValue = requireNotNull(defaultValue).toString(),
        overrideValue = overrideValue?.toString(),
        locked = locked == true
    )

    private fun string(
        fieldName: String,
        preferenceKey: String,
        mode: BackendSettingMode,
        defaultValue: String,
        overrideValue: String?,
        locked: Boolean?
    ) = BackendResolvedSetting(
        fieldName = fieldName,
        preferenceKey = preferenceKey,
        storageType = BackendSettingStorageType.STRING,
        mode = mode,
        defaultValue = defaultValue,
        overrideValue = overrideValue,
        locked = locked == true
    )

    private fun mapVpnBypassLanMode(value: String): String = when (value) {
        "follow_config" -> "0"
        "bypass" -> "1"
        "not_bypass" -> "2"
        else -> value
    }

    private fun mapVpnInterfaceProfile(value: String): String {
        val index = listOf(
            "10.10.14.x",
            "10.1.0.x",
            "10.0.0.x",
            "172.31.0.x",
            "172.20.0.x",
            "172.16.0.x",
            "192.168.100.x"
        ).indexOf(value)
        return if (index >= 0) index.toString() else value
    }

    private fun mapOutboundDomainResolveMethod(value: String): String = when (value) {
        "do_not_resolve" -> "0"
        "add_to_dns_hosts" -> "1"
        "replace_domain" -> "2"
        else -> value
    }

    private fun mapMode(value: String): String = when (value) {
        "vpn" -> AppConfig.VPN
        "proxy_only" -> "Proxy only"
        else -> value
    }
}
