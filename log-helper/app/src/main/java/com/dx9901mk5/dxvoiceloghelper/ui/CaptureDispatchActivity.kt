package com.dx9901mk5.dxvoiceloghelper.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dx9901mk5.dxvoiceloghelper.BuildConfig
import com.dx9901mk5.dxvoiceloghelper.diag.DxVoiceDiagnosticCollector
import com.dx9901mk5.dxvoiceloghelper.diag.GmailReportLauncher
import com.dx9901mk5.dxvoiceloghelper.service.CaptureReport
import com.dx9901mk5.dxvoiceloghelper.service.LogMonitorService
import com.dx9901mk5.dxvoiceloghelper.service.MonitorSessionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Launched directly when the user taps the ongoing monitoring notification (or in-app Capture button).
 * Captures sanitized DxVoice-IME settings + Shizuku logcat, stops monitoring, and immediately opens
 * a Gmail compose draft to dx9901mk5@gmail.com — leaving the final Send button completely to the user.
 */
class CaptureDispatchActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sessionStart = intent?.getLongExtra(EXTRA_SESSION_START_MS, 0L)
            ?: MonitorSessionStore.state.value.sessionStartMillis

        setContent {
            DxVoiceHelperTheme {
                CaptureDispatchScreen(
                    sessionStartMillis = sessionStart,
                    onOpenGmail = { report -> GmailReportLauncher.openGmailOrChooser(this, report) },
                    onOpenChooser = { report -> GmailReportLauncher.openChooser(this, report) },
                    onGoHome = {
                        startActivity(
                            Intent(this, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            }
                        )
                        finish()
                    },
                    onClose = { finish() }
                )
            }
        }
    }

    companion object {
        const val EXTRA_SESSION_START_MS = "extra_session_start_ms"

        fun createCaptureIntent(context: Context, sessionStartMillis: Long): Intent =
            Intent(context, CaptureDispatchActivity::class.java).apply {
                putExtra(EXTRA_SESSION_START_MS, sessionStartMillis)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
    }
}

@Composable
private fun CaptureDispatchScreen(
    sessionStartMillis: Long,
    onOpenGmail: (CaptureReport) -> GmailReportLauncher.LaunchOutcome,
    onOpenChooser: (CaptureReport) -> GmailReportLauncher.LaunchOutcome,
    onGoHome: () -> Unit,
    onClose: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var capturing by remember { mutableStateOf(true) }
    var report by remember { mutableStateOf<CaptureReport?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var launchStatus by remember { mutableStateOf<String?>(null) }
    var showPreview by remember { mutableStateOf(false) }
    var previewContent by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        MonitorSessionStore.markCapturing(true)
        val result = DxVoiceDiagnosticCollector.collectReport(context, sessionStartMillis)
        // Automatically stop the ongoing notification once captured
        runCatching { context.startService(LogMonitorService.stopIntent(context)) }
        MonitorSessionStore.markMonitoringStopped()

        result.onSuccess { captured ->
            MonitorSessionStore.setLastReport(captured)
            report = captured
            capturing = false
            launchStatus = when (onOpenGmail(captured)) {
                GmailReportLauncher.LaunchOutcome.OPENED_GMAIL ->
                    "已為您開啟 Gmail 撰寫草稿（收件人：${BuildConfig.DEVELOPER_EMAIL}），請確認內容後由您自行點擊「傳送」。"
                GmailReportLauncher.LaunchOutcome.OPENED_CHOOSER ->
                    "此裝置未偵測到 Gmail，已開啟系統郵件選單供您選擇寄送。"
                GmailReportLauncher.LaunchOutcome.FAILED ->
                    "找不到可用的郵件 App，請先點下方「預覽 Log」或改用其他郵件 App 分享。"
            }
        }.onFailure { err ->
            val msg = err.localizedMessage ?: "透過 Shizuku 抓取 Log 失敗"
            MonitorSessionStore.setLastError(msg)
            errorMsg = msg
            capturing = false
        }
    }

    LaunchedEffect(showPreview, report) {
        if (showPreview && report != null) {
            previewContent = withContext(Dispatchers.IO) {
                runCatching {
                    val text = report!!.file.readText(Charsets.UTF_8)
                    if (text.length > 28_000) {
                        text.take(12_000) + "\n\n...（中間略過以保持流暢預覽，完整檔案已夾帶於附件）...\n\n" + text.takeLast(14_000)
                    } else {
                        text
                    }
                }.getOrElse { "無法讀取預覽：${it.message}" }
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (capturing) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(30.dp), strokeWidth = 3.dp)
                            Column {
                                Text(
                                    text = "正在透過 Shizuku 抓取診斷紀錄…",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "正在收集 DxVoice-IME 設定、音訊/輸入法狀態與去隱私化 Logcat，完成後將自動開啟 Gmail",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else if (errorMsg != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = "抓取失敗",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Text(
                            text = errorMsg!!,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = onGoHome, modifier = Modifier.weight(1f)) {
                                Text("回到診斷助手檢查 Shizuku")
                            }
                            OutlinedButton(onClick = onClose) {
                                Text("關閉")
                            }
                        }
                    } else if (report != null) {
                        val rep = report!!
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = "診斷 Log 與設定已抓取完成",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        if (!launchStatus.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                            ) {
                                Text(
                                    text = launchStatus!!,
                                    modifier = Modifier.padding(12.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "檔案：${rep.fileName}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = rep.summaryPreview,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "已排除語音/輸入文字/密碼/詞庫與 API Key，寄出按鈕完全由您決定。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Button(
                            onClick = { onOpenGmail(rep) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text("開啟 Gmail（寄給 ${BuildConfig.DEVELOPER_EMAIL}）")
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showPreview = true },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("預覽內容")
                            }
                            OutlinedButton(
                                onClick = { onOpenChooser(rep) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("其他郵件 App")
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = onGoHome) {
                                Text("返回主畫面")
                            }
                            TextButton(onClick = onClose) {
                                Text("關閉")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPreview && report != null) {
        AlertDialog(
            onDismissRequest = { showPreview = false },
            title = { Text("診斷檔案預覽（確認無隱私）") },
            text = {
                Column(
                    modifier = Modifier
                        .height(380.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = previewContent.ifBlank { "載入中…" },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showPreview = false }) {
                    Text("關閉預覽")
                }
            }
        )
    }
}
