package com.v2ray.ang.routing

import android.content.Context
import com.v2ray.ang.R
import com.v2ray.ang.diagnostics.DiagnosticsErrorCode
import com.v2ray.ang.dto.RulesetItem
import com.v2ray.ang.geodownloader.GeoFilesManager
import com.v2ray.ang.handler.MmkvManager

enum class RoutingMode(val storedValue: String) {
    DISABLED("disabled"),
    RU1("ru1"),
    RU2("ru2"),
    RU3("ru3");

    companion object {
        fun fromStoredValue(value: String?): RoutingMode {
            return entries.firstOrNull { it.storedValue == value } ?: DISABLED
        }
    }
}

data class RoutingModeIssue(
    val errorCode: DiagnosticsErrorCode,
    val message: String
)

sealed interface RoutingModeApplyResult {
    data object Success : RoutingModeApplyResult
    data class Failure(val issue: RoutingModeIssue) : RoutingModeApplyResult
}

object RoutingModeManager {
    fun requiresGeoFiles(mode: RoutingMode): Boolean = mode != RoutingMode.DISABLED

    fun currentMode(): RoutingMode {
        return RoutingMode.fromStoredValue(MmkvManager.decodeRoutingMode(RoutingMode.DISABLED.storedValue))
    }

    fun saveMode(mode: RoutingMode) {
        MmkvManager.encodeRoutingMode(mode.storedValue)
    }

    fun displayName(context: Context, mode: RoutingMode = currentMode()): String {
        return when (mode) {
            RoutingMode.DISABLED -> context.getString(R.string.menu_routing_mode_disabled)
            RoutingMode.RU1 -> context.getString(R.string.menu_routing_mode_ru1)
            RoutingMode.RU2 -> context.getString(R.string.menu_routing_mode_ru2)
            RoutingMode.RU3 -> context.getString(R.string.menu_routing_mode_ru3)
        }
    }

    fun applyMode(context: Context, mode: RoutingMode): RoutingModeApplyResult {
        val rules = MmkvManager.decodeRoutingRulesets()?.toMutableList()
            ?: return RoutingModeApplyResult.Failure(
                RoutingModeIssue(
                    DiagnosticsErrorCode.ROUTING_RULES_MISSING,
                    context.getString(R.string.routing_error_rules_missing)
                )
            )

        val validationIssue = validateMode(context, mode, rules)
        if (validationIssue != null) {
            return RoutingModeApplyResult.Failure(validationIssue)
        }

        AppRoutingRulesets.applyMode(rules, mode)
        MmkvManager.encodeRoutingRulesets(rules)
        saveMode(mode)
        return RoutingModeApplyResult.Success
    }

    fun validateCurrentMode(context: Context): RoutingModeIssue? {
        return validateMode(context, currentMode(), MmkvManager.decodeRoutingRulesets())
    }

    private fun validateMode(
        context: Context,
        mode: RoutingMode,
        rulesets: List<RulesetItem>?
    ): RoutingModeIssue? {
        if (!requiresGeoFiles(mode)) {
            return null
        }
        if (rulesets.isNullOrEmpty()) {
            return RoutingModeIssue(
                DiagnosticsErrorCode.ROUTING_RULES_MISSING,
                context.getString(R.string.routing_error_rules_missing)
            )
        }

        if (!AppRoutingRulesets.hasRequiredRules(mode, rulesets)) {
            return RoutingModeIssue(
                DiagnosticsErrorCode.ROUTING_RULES_MISSING,
                context.getString(R.string.routing_error_rules_missing)
            )
        }

        val geoStatus = GeoFilesManager.getStatus(context)
        return if (!geoStatus.hasAllFiles) {
            RoutingModeIssue(
                if (geoStatus.lastDownloadFailed) {
                    DiagnosticsErrorCode.GEO_DOWNLOAD_FAILED
                } else {
                    DiagnosticsErrorCode.GEO_FILES_MISSING
                },
                context.getString(
                    if (geoStatus.lastDownloadFailed) {
                        R.string.geo_files_error_download_failed
                    } else {
                        R.string.geo_files_error_missing
                    }
                )
            )
        } else {
            null
        }
    }

}
