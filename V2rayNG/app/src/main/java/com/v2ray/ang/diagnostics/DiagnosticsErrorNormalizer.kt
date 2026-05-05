package com.v2ray.ang.diagnostics

import android.content.Context
import com.v2ray.ang.R

class DiagnosticsErrorNormalizer {
    fun toHumanMessage(
        context: Context,
        errorCode: DiagnosticsErrorCode,
        resource: String? = null
    ): String {
        val resourceLabel = resource?.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        return when (errorCode) {
            DiagnosticsErrorCode.NO_BASE_NETWORK -> context.getString(R.string.diagnostics_error_no_base_network)
            DiagnosticsErrorCode.OTHER_VPN_ACTIVE -> context.getString(R.string.diagnostics_error_other_vpn_active)
            DiagnosticsErrorCode.FULL_MODE_NOT_ALLOWED_WHILE_VPN_ON -> context.getString(R.string.diagnostics_error_full_mode_while_vpn_on)
            DiagnosticsErrorCode.VPN_NOT_RUNNING -> context.getString(R.string.diagnostics_error_vpn_not_running)
            DiagnosticsErrorCode.START_FAILED -> context.getString(R.string.diagnostics_error_start_failed)
            DiagnosticsErrorCode.VPN_CONNECT_TIMEOUT -> context.getString(R.string.diagnostics_error_vpn_connect_timeout)
            DiagnosticsErrorCode.VPN_PERMISSION_DENIED -> context.getString(R.string.diagnostics_error_vpn_permission_denied)
            DiagnosticsErrorCode.NO_SELECTED_SERVER -> context.getString(R.string.diagnostics_error_no_selected_server)
            DiagnosticsErrorCode.LOCAL_PROXY_DISABLED -> context.getString(R.string.diagnostics_error_local_proxy_disabled)
            DiagnosticsErrorCode.GEO_FILES_MISSING -> context.getString(R.string.geo_files_error_missing)
            DiagnosticsErrorCode.GEO_DOWNLOAD_FAILED -> context.getString(R.string.geo_files_error_download_failed)
            DiagnosticsErrorCode.ROUTING_ASSETS_MISSING -> context.getString(R.string.routing_error_assets_missing)
            DiagnosticsErrorCode.ROUTING_RULES_MISSING -> context.getString(R.string.routing_error_rules_missing)
            DiagnosticsErrorCode.DNS_FAILURE -> context.getString(R.string.diagnostics_error_dns_failure, resourceLabel ?: context.getString(R.string.diagnostics_resource_unknown))
            DiagnosticsErrorCode.TCP_CONNECT_FAILURE -> context.getString(R.string.diagnostics_error_tcp_failure, resourceLabel ?: context.getString(R.string.diagnostics_resource_unknown))
            DiagnosticsErrorCode.TLS_FAILURE -> context.getString(R.string.diagnostics_error_tls_failure, resourceLabel ?: context.getString(R.string.diagnostics_resource_unknown))
            DiagnosticsErrorCode.HTTP_FAILURE -> context.getString(R.string.diagnostics_error_http_failure, resourceLabel ?: context.getString(R.string.diagnostics_resource_unknown))
            DiagnosticsErrorCode.HTTP_RATE_LIMIT -> context.getString(R.string.diagnostics_error_http_rate_limit, resourceLabel ?: context.getString(R.string.diagnostics_resource_unknown))
            DiagnosticsErrorCode.RESOURCE_BLOCKED -> context.getString(R.string.diagnostics_error_resource_blocked, resourceLabel ?: context.getString(R.string.diagnostics_resource_unknown))
            DiagnosticsErrorCode.TIMEOUT -> context.getString(R.string.diagnostics_error_timeout, resourceLabel ?: context.getString(R.string.diagnostics_resource_unknown))
            DiagnosticsErrorCode.UNREACHABLE -> context.getString(R.string.diagnostics_error_unreachable, resourceLabel ?: context.getString(R.string.diagnostics_resource_unknown))
            DiagnosticsErrorCode.UNKNOWN -> context.getString(R.string.diagnostics_error_unknown)
        }
    }
}
