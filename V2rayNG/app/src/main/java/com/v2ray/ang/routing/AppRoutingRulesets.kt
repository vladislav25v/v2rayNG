package com.v2ray.ang.routing

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.RulesetItem

object AppRoutingRulesets {
    const val PIXEL_PREFIX = "PIXEL ["

    private val routingPrefixes = mapOf(
        RoutingMode.RU1 to "RU-1 [",
        RoutingMode.RU2 to "RU-2 [",
        RoutingMode.RU3 to "RU-3 ["
    )

    private val managedPrefixes = listOf(
        PIXEL_PREFIX,
        routingPrefixes.getValue(RoutingMode.RU1),
        routingPrefixes.getValue(RoutingMode.RU2),
        routingPrefixes.getValue(RoutingMode.RU3)
    )

    fun defaultRulesets(): MutableList<RulesetItem> {
        return mutableListOf(
            RulesetItem(
                remarks = "PIXEL [Исправление значка сети]",
                domain = listOf(
                    "domain:gstatic.com",
                    "domain:android.com",
                    "domain:google.com",
                    "domain:hicloud.com"
                ),
                outboundTag = AppConfig.TAG_PROXY,
                enabled = false
            ),
            RulesetItem(
                remarks = "RU-1 [Блокировка рекламы]",
                domain = listOf("geosite:category-ads-all"),
                outboundTag = AppConfig.TAG_BLOCKED,
                enabled = false
            ),
            RulesetItem(
                remarks = "RU-1 [Приватные сети напрямую]",
                ip = listOf("geoip:private"),
                outboundTag = AppConfig.TAG_DIRECT,
                enabled = false
            ),
            RulesetItem(
                remarks = "RU-1 [Приватные домены напрямую]",
                domain = listOf("geosite:private"),
                outboundTag = AppConfig.TAG_DIRECT,
                enabled = false
            ),
            RulesetItem(
                remarks = "RU-1 [Остальное в прокси]",
                outboundTag = AppConfig.TAG_PROXY,
                port = "0-65535",
                enabled = false
            ),
            RulesetItem(
                remarks = "RU-2 [Торрент напрямую]",
                outboundTag = AppConfig.TAG_DIRECT,
                protocol = listOf("bittorrent"),
                enabled = false
            ),
            RulesetItem(
                remarks = "RU-2 [Блокировка рекламы]",
                domain = listOf("geosite:category-ads-all"),
                outboundTag = AppConfig.TAG_BLOCKED,
                enabled = false
            ),
            RulesetItem(
                remarks = "RU-2 [Приватные сети напрямую]",
                ip = listOf("geoip:private"),
                outboundTag = AppConfig.TAG_DIRECT,
                enabled = false
            ),
            RulesetItem(
                remarks = "RU-2 [Приватные домены напрямую]",
                domain = listOf("geosite:private"),
                outboundTag = AppConfig.TAG_DIRECT,
                enabled = false
            ),
            RulesetItem(
                remarks = "RU-2 [Российские домены напрямую]",
                domain = listOf("geosite:category-ru"),
                outboundTag = AppConfig.TAG_DIRECT,
                enabled = false
            ),
            RulesetItem(
                remarks = "RU-2 [Доступные только в России напрямую]",
                ip = listOf("geoip:ru"),
                outboundTag = AppConfig.TAG_DIRECT,
                enabled = false
            ),
            RulesetItem(
                remarks = "RU-2 [Остальное в прокси]",
                outboundTag = AppConfig.TAG_PROXY,
                port = "0-65535",
                enabled = false
            ),
            RulesetItem(
                remarks = "RU-3 [Торрент напрямую]",
                outboundTag = AppConfig.TAG_DIRECT,
                protocol = listOf("bittorrent"),
                enabled = false
            ),
            RulesetItem(
                remarks = "RU-3 [Блокировка рекламы]",
                domain = listOf("geosite:category-ads-all"),
                outboundTag = AppConfig.TAG_BLOCKED,
                enabled = false
            ),
            RulesetItem(
                remarks = "RU-3 [Приватные сети напрямую]",
                ip = listOf("geoip:private"),
                outboundTag = AppConfig.TAG_DIRECT,
                enabled = false
            ),
            RulesetItem(
                remarks = "RU-3 [Приватные домены напрямую]",
                domain = listOf("geosite:private"),
                outboundTag = AppConfig.TAG_DIRECT,
                enabled = false
            ),
            RulesetItem(
                remarks = "RU-3 [DNS в прокси]",
                ip = listOf("1.0.0.1", "1.1.1.1", "8.8.8.8", "8.8.4.4"),
                outboundTag = AppConfig.TAG_PROXY,
                enabled = false
            ),
            RulesetItem(
                remarks = "RU-3 [Дискорд (Голосовой) в прокси]",
                outboundTag = AppConfig.TAG_PROXY,
                network = "udp",
                port = "50000-65535",
                enabled = false
            ),
            RulesetItem(
                remarks = "RU-3 [Заблокированные сети в прокси]",
                ip = listOf("geoip:ru-blocked"),
                outboundTag = AppConfig.TAG_PROXY,
                enabled = false
            ),
            RulesetItem(
                remarks = "RU-3 [Заблокированные домены в прокси]",
                domain = listOf("geosite:ru-blocked"),
                outboundTag = AppConfig.TAG_PROXY,
                enabled = false
            ),
            RulesetItem(
                remarks = "RU-3 [Остальное напрямую]",
                outboundTag = AppConfig.TAG_DIRECT,
                port = "0-65535",
                enabled = false
            )
        )
    }

    fun mergeWithExisting(existing: List<RulesetItem>?, mode: RoutingMode): MutableList<RulesetItem> {
        val merged = existing
            .orEmpty()
            .filterNot { isManagedRule(it.remarks) || isLegacyRussiaPresetRule(it) }
            .map { it.copy() }
            .toMutableList()

        merged.addAll(0, defaultRulesets())
        applyMode(merged, mode)
        return merged
    }

    fun hasRequiredRules(mode: RoutingMode, rulesets: List<RulesetItem>?): Boolean {
        if (mode == RoutingMode.DISABLED || rulesets.isNullOrEmpty()) {
            return mode == RoutingMode.DISABLED
        }

        val pixelRules = rulesets.filter { it.remarks.startsWithPrefix(PIXEL_PREFIX) }
        val modeRules = rulesets.filter { it.remarks.startsWithPrefix(routingPrefixes[mode]) }
        return pixelRules.isNotEmpty() && modeRules.isNotEmpty()
    }

    fun applyMode(rules: MutableList<RulesetItem>, mode: RoutingMode) {
        rules.forEach { rule ->
            rule.enabled = when {
                rule.remarks.startsWithPrefix(PIXEL_PREFIX) -> mode != RoutingMode.DISABLED
                rule.remarks.startsWithPrefix(routingPrefixes[RoutingMode.RU1]) -> mode == RoutingMode.RU1
                rule.remarks.startsWithPrefix(routingPrefixes[RoutingMode.RU2]) -> mode == RoutingMode.RU2
                rule.remarks.startsWithPrefix(routingPrefixes[RoutingMode.RU3]) -> mode == RoutingMode.RU3
                else -> rule.enabled
            }
        }
    }

    fun forPresetIndex(index: Int): MutableList<RulesetItem>? {
        return if (index == 4) {
            defaultRulesets()
        } else {
            null
        }
    }

    private fun isManagedRule(remarks: String?): Boolean {
        return managedPrefixes.any { remarks.startsWithPrefix(it) }
    }

    private fun isLegacyRussiaPresetRule(rule: RulesetItem): Boolean {
        val domains = rule.domain.orEmpty().toSet()
        val ips = rule.ip.orEmpty().toSet()
        val protocols = rule.protocol.orEmpty().toSet()

        return when {
            rule.outboundTag == AppConfig.TAG_BLOCKED &&
                rule.network == "udp" &&
                rule.port == "443" -> true

            rule.outboundTag == AppConfig.TAG_PROXY &&
                domains == setOf("geosite:google") -> true

            rule.outboundTag == AppConfig.TAG_DIRECT &&
                ips == setOf("geoip:private") &&
                domains.isEmpty() &&
                protocols.isEmpty() -> true

            rule.outboundTag == AppConfig.TAG_DIRECT &&
                domains == setOf("geosite:private") &&
                ips.isEmpty() &&
                protocols.isEmpty() -> true

            rule.outboundTag == AppConfig.TAG_DIRECT &&
                domains == setOf("geosite:category-ru") -> true

            rule.outboundTag == AppConfig.TAG_DIRECT &&
                ips == setOf("geoip:ru") &&
                domains.isEmpty() &&
                protocols.isEmpty() -> true

            rule.outboundTag == AppConfig.TAG_DIRECT &&
                protocols == setOf("bittorrent") &&
                domains.isEmpty() &&
                ips.isEmpty() -> true

            else -> false
        }
    }

    private fun String?.startsWithPrefix(prefix: String?): Boolean {
        return this?.startsWith(prefix.orEmpty()) == true
    }
}
