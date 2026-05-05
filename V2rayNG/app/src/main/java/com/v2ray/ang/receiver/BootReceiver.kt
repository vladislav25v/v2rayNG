package com.v2ray.ang.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.v2ray.ang.AppConfig
import com.v2ray.ang.diagnostics.DiagnosticsIssue
import com.v2ray.ang.diagnostics.DiagnosticsOrchestrator
import com.v2ray.ang.geodownloader.GeoDownloaderCoordinator
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SubscriptionUpdater
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.routing.RoutingModeManager
import com.v2ray.ang.util.LogUtil

class BootReceiver : BroadcastReceiver() {
    /**
     * This method is called when the BroadcastReceiver is receiving an Intent broadcast.
     * It checks if the context is not null and the action is ACTION_BOOT_COMPLETED.
     * If the conditions are met, it starts the V2Ray service.
     *
     * @param context The Context in which the receiver is running.
     * @param intent The Intent being received.
     */
    override fun onReceive(context: Context?, intent: Intent?) {
        LogUtil.i(AppConfig.TAG, "BootReceiver received: ${intent?.action}")

        if (context == null || intent?.action != Intent.ACTION_BOOT_COMPLETED) {
            LogUtil.w(AppConfig.TAG, "BootReceiver: Invalid context or action")
            return
        }

        if (!MmkvManager.decodeStartOnBoot()) {
            LogUtil.i(AppConfig.TAG, "BootReceiver: Auto-start on boot is disabled")
            return
        }

        if (MmkvManager.getSelectServer().isNullOrEmpty()) {
            LogUtil.w(AppConfig.TAG, "BootReceiver: No server selected")
            return
        }

        if (VpnService.prepare(context) != null) {
            val message = context.getString(com.v2ray.ang.R.string.diagnostics_error_vpn_permission_denied)
            MmkvManager.encodeLastMainScreenError(message)
            DiagnosticsOrchestrator(context).createIssueReport(
                DiagnosticsIssue(com.v2ray.ang.diagnostics.DiagnosticsErrorCode.VPN_PERMISSION_DENIED, "boot", message)
            )
            LogUtil.w(AppConfig.TAG, "BootReceiver: VPN permission not granted")
            return
        }

        RoutingModeManager.validateCurrentMode(context)?.let { issue ->
            MmkvManager.encodeLastMainScreenError(issue.message)
            DiagnosticsOrchestrator(context).createIssueReport(
                DiagnosticsIssue(issue.errorCode, "boot", issue.message)
            )
            LogUtil.w(AppConfig.TAG, "BootReceiver: Routing validation failed")
            return
        }

        RoutingModeManager.applyMode(context, RoutingModeManager.currentMode())
        LogUtil.i(AppConfig.TAG, "BootReceiver: Starting V2Ray service")
        MmkvManager.encodeLastMainScreenError(null)
        GeoDownloaderCoordinator.sync(context)
        CoreServiceManager.startVService(context)
        SubscriptionUpdater.sync(context)
    }
}
