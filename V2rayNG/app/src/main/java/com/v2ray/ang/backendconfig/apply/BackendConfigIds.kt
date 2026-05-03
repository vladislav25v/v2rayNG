package com.v2ray.ang.backendconfig.apply

object BackendConfigIds {
    const val SUBSCRIPTION_ID = "__backend_config_subscription__"
    const val POLICY_GROUP_GUID = "__backend_config_policy_group__"
    const val SERVER_GUID_PREFIX = "backend_config_server_"

    fun buildServerGuid(serverId: String): String = "$SERVER_GUID_PREFIX$serverId"

    fun parseServerId(guid: String?): String? {
        if (guid.isNullOrBlank() || !guid.startsWith(SERVER_GUID_PREFIX)) {
            return null
        }
        return guid.removePrefix(SERVER_GUID_PREFIX).takeIf { it.isNotBlank() }
    }
}
