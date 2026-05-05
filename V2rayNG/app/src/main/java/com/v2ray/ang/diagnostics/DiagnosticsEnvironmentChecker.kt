package com.v2ray.ang.diagnostics

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.backendconfig.storage.BackendConfigStateStore
import com.v2ray.ang.dto.ProfileItem
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager

class DiagnosticsEnvironmentChecker(
    private val context: Context
) {
    private val connectivityManager by lazy {
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    }
    private val backendConfigStateStore by lazy { BackendConfigStateStore() }

    fun collectNetworkInfo(): DiagnosticsNetworkInfo {
        val activeNetwork = connectivityManager.activeNetwork
        val capabilities = activeNetwork?.let { connectivityManager.getNetworkCapabilities(it) }
        val isConnected = capabilities != null && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val hasValidatedInternet = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true

        return DiagnosticsNetworkInfo(
            type = resolveNetworkType(capabilities),
            isConnected = isConnected,
            isMetered = connectivityManager.isActiveNetworkMetered,
            hasValidatedInternet = hasValidatedInternet
        )
    }

    fun isVpnTransportActive(): Boolean {
        val capabilities = connectivityManager.getNetworkCapabilities(connectivityManager.activeNetwork)
        return capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    }

    fun buildVpnInfo(
        initialState: DiagnosticsVpnState,
        finalState: DiagnosticsVpnState = initialState
    ): DiagnosticsVpnInfo {
        val selectedProfile = getSelectedProfile()
        val alwaysOnPackage = readSecureSetting("always_on_vpn_app")
        val lockdownValue = readSecureIntSetting("always_on_vpn_lockdown")
        val alwaysOn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            alwaysOnPackage == BuildConfig.APPLICATION_ID
        } else {
            null
        }
        val lockdown = if (alwaysOn == true) {
            lockdownValue == 1
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            false
        } else {
            null
        }

        return DiagnosticsVpnInfo(
            initialState = initialState.reportValue,
            finalState = finalState.reportValue,
            alwaysOn = alwaysOn,
            lockdown = lockdown,
            alwaysOnDetectionSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N,
            vpnMode = SettingsManager.isVpnMode(),
            serverRef = selectedProfile?.remarks?.takeIf { it.isNotBlank() }?.take(64)
                ?: selectedProfile?.configType?.name,
            configVersion = selectedProfile?.configVersion
        )
    }

    fun buildConfigInfo(): DiagnosticsConfigInfo {
        val subscriptionId = getSelectedProfile()?.subscriptionId
        val subscription = subscriptionId?.takeIf { it.isNotBlank() }?.let(MmkvManager::decodeSubscription)
        val updateMode = if (subscription?.autoUpdate == true) "auto" else "manual"
        return DiagnosticsConfigInfo(updateMode = updateMode)
    }

    fun buildSelectedProfileInfo(): DiagnosticsSelectedProfile? {
        val selectedGuid = MmkvManager.getSelectServer().orEmpty()
        val selectedProfile = getSelectedProfile() ?: return null
        return DiagnosticsSelectedProfile(
            guid = selectedGuid,
            remarks = selectedProfile.remarks.takeIf { it.isNotBlank() },
            configType = selectedProfile.configType.name
        )
    }

    fun getBackendConfigVersion(): Int? {
        return backendConfigStateStore.getAppliedVersion().takeIf { it > 0 }
    }

    private fun resolveNetworkType(capabilities: NetworkCapabilities?): String {
        return when {
            capabilities == null -> "unknown"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
            else -> "other"
        }
    }

    private fun getSelectedProfile(): ProfileItem? {
        val selectedGuid = MmkvManager.getSelectServer().orEmpty()
        if (selectedGuid.isBlank()) {
            return null
        }
        return MmkvManager.decodeServerConfig(selectedGuid)
    }

    private fun readSecureSetting(key: String): String? {
        return try {
            Settings.Secure.getString(context.contentResolver, key)
        } catch (_: Exception) {
            null
        }
    }

    private fun readSecureIntSetting(key: String): Int? {
        return try {
            Settings.Secure.getInt(context.contentResolver, key)
        } catch (_: Exception) {
            null
        }
    }
}
