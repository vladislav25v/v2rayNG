package com.v2ray.ang.settings

import com.v2ray.ang.AppConfig

sealed class SettingSpec(
    val key: String
) {
    class BooleanSetting(
        key: String,
        val appDefault: Boolean
    ) : SettingSpec(key)

    class StringSetting(
        key: String,
        val appDefault: String
    ) : SettingSpec(key)
}

object SettingRegistry {
    private val specs: Map<String, SettingSpec> = listOf(
        SettingSpec.BooleanSetting(AppConfig.PREF_SPEED_ENABLED, false),
        SettingSpec.BooleanSetting(AppConfig.PREF_CONFIRM_REMOVE, false),
        SettingSpec.BooleanSetting(AppConfig.PREF_START_SCAN_IMMEDIATE, false),
        SettingSpec.BooleanSetting(AppConfig.PREF_DOUBLE_COLUMN_DISPLAY, false),
        SettingSpec.BooleanSetting(AppConfig.PREF_GROUP_ALL_DISPLAY, false),
        SettingSpec.StringSetting(AppConfig.PREF_LANGUAGE, "ru"),
        SettingSpec.StringSetting(AppConfig.PREF_UI_MODE_NIGHT, "0"),
        SettingSpec.BooleanSetting(AppConfig.PREF_IPV6_ENABLED, false),
        SettingSpec.BooleanSetting(AppConfig.PREF_PREFER_IPV6, false),
        SettingSpec.BooleanSetting(AppConfig.PREF_LOCAL_DNS_ENABLED, true),
        SettingSpec.BooleanSetting(AppConfig.PREF_FAKE_DNS_ENABLED, true),
        SettingSpec.BooleanSetting(AppConfig.PREF_APPEND_HTTP_PROXY, false),
        SettingSpec.StringSetting(AppConfig.PREF_VPN_DNS, "1.1.1.1"),
        SettingSpec.StringSetting(AppConfig.PREF_VPN_BYPASS_LAN, "1"),
        SettingSpec.StringSetting(AppConfig.PREF_VPN_INTERFACE_ADDRESS_CONFIG_INDEX, "0"),
        SettingSpec.StringSetting(AppConfig.PREF_VPN_MTU, AppConfig.VPN_MTU.toString()),
        SettingSpec.BooleanSetting(AppConfig.PREF_USE_HEV_TUNNEL, false),
        SettingSpec.StringSetting(AppConfig.PREF_HEV_TUNNEL_LOGLEVEL, "warn"),
        SettingSpec.StringSetting(AppConfig.PREF_HEV_TUNNEL_RW_TIMEOUT, AppConfig.HEVTUN_RW_TIMEOUT),
        SettingSpec.BooleanSetting(AppConfig.PREF_SNIFFING_ENABLED, true),
        SettingSpec.BooleanSetting(AppConfig.PREF_ROUTE_ONLY_ENABLED, false),
        SettingSpec.BooleanSetting(AppConfig.PREF_ALLOW_INSECURE, false),
        SettingSpec.BooleanSetting(AppConfig.PREF_ENABLE_LOCAL_PROXY, true),
        SettingSpec.BooleanSetting(AppConfig.PREF_PROXY_SHARING, false),
        SettingSpec.StringSetting(AppConfig.PREF_SOCKS_PORT, AppConfig.PORT_SOCKS),
        SettingSpec.BooleanSetting(AppConfig.PREF_DYNAMIC_SOCKS_PORT, false),
        SettingSpec.StringSetting(AppConfig.PREF_SOCKS_USERNAME, "v2rayng"),
        SettingSpec.StringSetting(AppConfig.PREF_SOCKS_PASSWORD, "local_proxy_9f4k2m"),
        SettingSpec.BooleanSetting(AppConfig.PREF_SOCKS_ENABLE_UDP, true),
        SettingSpec.StringSetting(AppConfig.PREF_REMOTE_DNS, "https://dns10.quad9.net/dns-query"),
        SettingSpec.StringSetting(AppConfig.PREF_DOMESTIC_DNS, "https://dns.google"),
        SettingSpec.StringSetting(AppConfig.PREF_DNS_HOSTS, ""),
        SettingSpec.StringSetting(AppConfig.PREF_LOGLEVEL, "warning"),
        SettingSpec.StringSetting(AppConfig.PREF_OUTBOUND_DOMAIN_RESOLVE_METHOD, "1"),
        SettingSpec.BooleanSetting(AppConfig.PREF_MUX_ENABLED, false),
        SettingSpec.StringSetting(AppConfig.PREF_MUX_CONCURRENCY, "8"),
        SettingSpec.StringSetting(AppConfig.PREF_MUX_XUDP_CONCURRENCY, "8"),
        SettingSpec.StringSetting(AppConfig.PREF_MUX_XUDP_QUIC, "reject"),
        SettingSpec.BooleanSetting(AppConfig.PREF_FRAGMENT_ENABLED, false),
        SettingSpec.StringSetting(AppConfig.PREF_FRAGMENT_LENGTH, "50-100"),
        SettingSpec.StringSetting(AppConfig.PREF_FRAGMENT_INTERVAL, "10-20"),
        SettingSpec.StringSetting(AppConfig.PREF_FRAGMENT_PACKETS, "tlshello"),
        SettingSpec.BooleanSetting(AppConfig.PREF_IS_BOOTED, false),
        SettingSpec.BooleanSetting(AppConfig.PREF_AUTO_REMOVE_INVALID_AFTER_TEST, false),
        SettingSpec.BooleanSetting(AppConfig.PREF_AUTO_SORT_AFTER_TEST, false),
        SettingSpec.StringSetting(AppConfig.PREF_DELAY_TEST_URL, AppConfig.DELAY_TEST_URL),
        SettingSpec.StringSetting(AppConfig.PREF_IP_API_URL, AppConfig.IP_API_URL),
        SettingSpec.StringSetting(AppConfig.PREF_MODE, AppConfig.VPN)
    ).associateBy { it.key }

    fun get(key: String): SettingSpec? = specs[key]

    fun getBoolean(key: String): SettingSpec.BooleanSetting? = specs[key] as? SettingSpec.BooleanSetting

    fun getString(key: String): SettingSpec.StringSetting? = specs[key] as? SettingSpec.StringSetting

    fun getDefaultString(key: String): String? = when (val spec = specs[key]) {
        is SettingSpec.BooleanSetting -> spec.appDefault.toString()
        is SettingSpec.StringSetting -> spec.appDefault
        null -> null
    }

    fun all(): Collection<SettingSpec> = specs.values
}
