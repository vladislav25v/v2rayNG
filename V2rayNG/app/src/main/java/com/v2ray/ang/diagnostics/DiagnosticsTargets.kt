package com.v2ray.ang.diagnostics

object DiagnosticsTargets {
    val beforeVpn = listOf(
        DiagnosticsTarget(
            id = "yandex_check",
            resource = "yandex",
            url = "https://ya.ru/",
            acceptedHttpStatusCodes = setOf(200)
        ),
        DiagnosticsTarget(
            id = "vk_check",
            resource = "vk",
            url = "https://vk.com/",
            acceptedHttpStatusCodes = setOf(200)
        ),
        DiagnosticsTarget(
            id = "google_check",
            resource = "google",
            url = "https://www.google.com/generate_204",
            acceptedHttpStatusCodes = setOf(204)
        )
    )

    val afterVpn = listOf(
        DiagnosticsTarget(
            id = "youtube_check",
            resource = "youtube",
            url = "https://www.youtube.com/",
            acceptedHttpStatusCodes = setOf(200)
        ),
        DiagnosticsTarget(
            id = "telegram_check",
            resource = "telegram",
            url = "https://web.telegram.org/",
            acceptedHttpStatusCodes = setOf(200)
        ),
        DiagnosticsTarget(
            id = "whatsapp_check",
            resource = "whatsapp",
            url = "https://web.whatsapp.com/",
            acceptedHttpStatusCodes = setOf(200)
        ),
        DiagnosticsTarget(
            id = "instagram_check",
            resource = "instagram",
            url = "https://www.instagram.com/",
            acceptedHttpStatusCodes = setOf(200)
        )
    )
}
