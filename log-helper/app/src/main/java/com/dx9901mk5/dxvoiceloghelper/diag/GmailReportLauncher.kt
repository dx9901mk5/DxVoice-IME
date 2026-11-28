package com.dx9901mk5.dxvoiceloghelper.diag

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.dx9901mk5.dxvoiceloghelper.BuildConfig
import com.dx9901mk5.dxvoiceloghelper.service.CaptureReport
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Opens a pre-filled Gmail compose draft addressed to dx9901mk5@gmail.com with the diagnostic log attached.
 * Never auto-sends: the user always reviews the draft and taps Send themselves.
 */
object GmailReportLauncher {

    private const val GMAIL_PACKAGE = "com.google.android.gm"

    enum class LaunchOutcome {
        OPENED_GMAIL,
        OPENED_CHOOSER,
        FAILED
    }

    fun isGmailInstalled(context: Context): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(GMAIL_PACKAGE, 0)
            true
        }.getOrDefault(false)
    }

    fun buildReportIntent(context: Context, report: CaptureReport): Intent {
        val timeLabel = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            .format(Date(report.capturedAtMillis))
        val subject = "[DxVoice-IME 異常回報] ${Build.BRAND} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}) - $timeLabel"
        val body = buildString {
            appendLine("您好，以下是由「DxVoice 診斷助手」擷取的異常診斷檔（已去隱私化，不含語音/文字/詞庫/金鑰）：")
            appendLine()
            appendLine("【請簡述剛才遇到的異常狀況（選填）】")
            appendLine("例如：按下麥克風顯示未偵測到語音 / 鍵盤高度異常 / 閃退等：")
            appendLine("→ ")
            appendLine()
            appendLine("【本次自動擷取摘要】")
            appendLine(report.summaryPreview)
            appendLine()
            appendLine("※ 附件檔案：${report.fileName}")
            appendLine("※ 請確認內容無誤後，由您自行點擊右上角「傳送」寄出。")
        }

        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_EMAIL, arrayOf(BuildConfig.DEVELOPER_EMAIL))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
            putExtra(Intent.EXTRA_STREAM, report.fileUri)
            clipData = ClipData.newRawUri("DxVoice Diagnostic Log", report.fileUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun openGmailOrChooser(context: Context, report: CaptureReport): LaunchOutcome {
        val baseIntent = buildReportIntent(context, report)

        if (isGmailInstalled(context)) {
            val gmailIntent = Intent(baseIntent).apply {
                setPackage(GMAIL_PACKAGE)
            }
            val resolved = context.packageManager.queryIntentActivities(
                gmailIntent,
                PackageManager.MATCH_DEFAULT_ONLY
            )
            if (resolved.isNotEmpty()) {
                val started = runCatching {
                    context.startActivity(gmailIntent)
                    true
                }.getOrDefault(false)
                if (started) return LaunchOutcome.OPENED_GMAIL
            }
        }

        return openChooser(context, report)
    }

    fun openChooser(context: Context, report: CaptureReport): LaunchOutcome {
        val baseIntent = buildReportIntent(context, report)
        val chooser = Intent.createChooser(baseIntent, "選擇郵件 App 寄送至 ${BuildConfig.DEVELOPER_EMAIL}").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return if (runCatching { context.startActivity(chooser); true }.getOrDefault(false)) {
            LaunchOutcome.OPENED_CHOOSER
        } else {
            LaunchOutcome.FAILED
        }
    }
}
