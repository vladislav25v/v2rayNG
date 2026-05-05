package com.v2ray.ang.settings

import com.v2ray.ang.backendconfig.storage.BackendConfigStateStore

object SettingsMigrationManager {
    private const val MIGRATION_VERSION = 1

    private val layerStore = SettingsLayerStore()
    private val backendStateStore = BackendConfigStateStore()

    fun migrateIfNeeded() {
        if (layerStore.readMigrationVersion() >= MIGRATION_VERSION) {
            return
        }

        SettingRegistry.all().forEach { spec ->
            migrateSetting(spec)
        }

        layerStore.writeMigrationVersion(MIGRATION_VERSION)
    }

    private fun migrateSetting(spec: SettingSpec) {
        val currentValue = when (spec) {
            is SettingSpec.BooleanSetting -> layerStore.readUserBoolean(spec.key)?.toString()
            is SettingSpec.StringSetting -> layerStore.readUserString(spec.key)
        }
        val hasCurrentValue = layerStore.hasUserValue(spec.key)
        val appDefault = SettingRegistry.getDefaultString(spec.key)
        val backendState = backendStateStore.getSettingState(spec.key)
            ?: LEGACY_BACKEND_FIELD_BY_PREF_KEY[spec.key]?.let(backendStateStore::getSettingState)

        if (backendState != null) {
            val backendDefault = backendState.lastBackendDefault ?: backendState.lastBackendApplied
            val backendApplied = backendState.lastBackendApplied ?: backendDefault
            if (backendDefault != null) {
                layerStore.writeBackendDefault(spec.key, backendDefault)
            }
            if (backendState.locked && backendApplied != null) {
                layerStore.writeBackendForced(spec.key, backendApplied)
            } else {
                layerStore.writeBackendForced(spec.key, null)
            }

            val keepUserOverride = when {
                backendState.locked -> false
                backendState.userModified -> true
                hasCurrentValue && currentValue != null && backendApplied != null -> currentValue != backendApplied
                else -> false
            }
            if (!keepUserOverride || currentValue == appDefault) {
                layerStore.removeUserValue(spec.key)
            }
            return
        }

        if (hasCurrentValue && currentValue == appDefault) {
            layerStore.removeUserValue(spec.key)
        }
    }

    private val LEGACY_BACKEND_FIELD_BY_PREF_KEY = mapOf(
        "pref_speed_enabled" to "speedDisplayEnabled",
        "pref_ipv6_enabled" to "ipv6Enabled",
        "pref_prefer_ipv6" to "preferIpv6",
        "pref_local_dns_enabled" to "localDnsEnabled",
        "pref_fake_dns_enabled" to "fakeDnsEnabled",
        "pref_append_http_proxy" to "appendHttpProxyToVpn",
        "pref_vpn_dns" to "vpnDns",
        "pref_vpn_bypass_lan" to "vpnBypassLanMode",
        "pref_vpn_interface_address_config_index" to "vpnInterfaceAddressProfile",
        "pref_vpn_mtu" to "vpnMtu",
        "pref_use_hev_tunnel_v2" to "hevTunEnabled",
        "pref_hev_tunnel_loglevel" to "hevTunLogLevel",
        "pref_hev_tunnel_rw_timeout_v2" to "hevTunRwTimeout",
        "pref_sniffing_enabled" to "sniffingEnabled",
        "pref_route_only_enabled" to "routeOnlyEnabled",
        "pref_allow_insecure" to "allowInsecure",
        "pref_enable_local_proxy" to "localProxyEnabled",
        "pref_dynamic_socks_port" to "dynamicLocalProxyPort",
        "pref_socks_enable_udp" to "socksUdpEnabled",
        "pref_remote_dns" to "remoteDns",
        "pref_domestic_dns" to "domesticDns",
        "pref_dns_hosts" to "dnsHosts",
        "pref_core_loglevel" to "coreLogLevel",
        "pref_outbound_domain_resolve_method" to "outboundDomainResolveMethod",
        "pref_mux_enabled" to "muxEnabled",
        "pref_mux_concurrency" to "muxTcpConcurrency",
        "pref_mux_xudp_concurrency" to "muxXudpConcurrency",
        "pref_mux_xudp_quic" to "muxXudpQuic",
        "pref_fragment_enabled" to "fragmentEnabled",
        "pref_fragment_length" to "fragmentLength",
        "pref_fragment_interval" to "fragmentInterval",
        "pref_fragment_packets" to "fragmentPackets",
        "pref_delay_test_url" to "delayTestUrl",
        "pref_ip_api_url" to "ipInfoUrl",
        "pref_mode" to "mode"
    )
}
