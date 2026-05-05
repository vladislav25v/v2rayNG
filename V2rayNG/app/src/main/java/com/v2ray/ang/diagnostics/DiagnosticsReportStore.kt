package com.v2ray.ang.diagnostics

import android.content.Context
import java.io.File

class DiagnosticsReportStore(
    private val context: Context
) {
    fun loadLatestReportJson(): String? {
        return runCatching {
            val reportsDir = File(context.filesDir, "diagnostics")
            val latest = File(reportsDir, "latest_report.json")
            if (latest.exists()) latest.readText() else null
        }.getOrNull()
    }

    fun save(reportId: String, createdAt: String, reportJson: String): String? {
        return runCatching {
            val reportsDir = File(context.filesDir, "diagnostics")
            if (!reportsDir.exists()) {
                reportsDir.mkdirs()
            }

            val timestamp = createdAt
                .replace(":", "-")
                .replace(".", "-")
            val reportFile = File(reportsDir, "${timestamp}_$reportId.json")
            reportFile.writeText(reportJson)
            File(reportsDir, "latest_report.json").writeText(reportJson)
            trimOldReports(reportsDir)
            reportFile.absolutePath
        }.getOrNull()
    }

    private fun trimOldReports(reportsDir: File) {
        val reportFiles = reportsDir.listFiles { file ->
            file.isFile && file.name.endsWith(".json") && file.name != "latest_report.json"
        }?.sortedByDescending { it.lastModified() } ?: return

        if (reportFiles.size <= 20) {
            return
        }

        reportFiles.drop(20).forEach { file ->
            runCatching { file.delete() }
        }
    }
}
