package com.v2ray.ang.ui.main

enum class MainScreenTone {
    OFFLINE,
    ACTIVE,
    IN_PROGRESS
}

data class MainScreenUiState(
    val statusText: String,
    val pingText: String? = null,
    val tone: MainScreenTone = MainScreenTone.OFFLINE,
    val isAnimating: Boolean = false,
    val primaryButtonText: String,
    val isPrimaryButtonEnabled: Boolean = true,
    val showConnectionCheckButton: Boolean = false,
    val isConnectionCheckButtonEnabled: Boolean = false,
    val subscriptionText: String
)

sealed interface MainScreenEffect {
    data object RequestVpnPermissionForConnect : MainScreenEffect
    data class ShowConnectionCheckResultDialog(val message: String) : MainScreenEffect
}
