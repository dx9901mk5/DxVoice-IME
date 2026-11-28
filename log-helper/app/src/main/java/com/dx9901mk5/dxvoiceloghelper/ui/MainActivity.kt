package com.dx9901mk5.dxvoiceloghelper.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dx9901mk5.dxvoiceloghelper.BuildConfig
import com.dx9901mk5.dxvoiceloghelper.DxVoiceLogHelperApp
import com.dx9901mk5.dxvoiceloghelper.diag.GmailReportLauncher
import com.dx9901mk5.dxvoiceloghelper.service.LogMonitorService
import com.dx9901mk5.dxvoiceloghelper.service.MonitorSessionStore
import com.dx9901mk5.dxvoiceloghelper.shizuku.ShizukuBridge
import com.dx9901mk5.dxvoiceloghelper.updater.DownloadProgress
import com.dx9901mk5.dxvoiceloghelper.updater.GitHubUpdater
import com.dx9901mk5.dxvoiceloghelper.updater.ReleaseInfo
import com.dx9901mk5.dxvoiceloghelper.updater.UpdateCheckResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val updater = (application as DxVoiceLogHelperApp).updater

        setContent {
            DxVoiceHelperTheme {
                MainHelperScreen(updater = updater)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MainHelperScreen(updater: GitHubUpdater) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val prefs = remember { context.getSharedPreferences("helper_ui_prefs", Context.MODE_PRIVATE) }
    var showGuideDialog by remember {
        mutableStateOf(!prefs.getBoolean("guide_acknowledged_v1", false))
    }

    val shizukuStatus by ShizukuBridge.status.collectAsState()
    val monitorState by MonitorSessionStore.state.collectAsState()

    var hasNotificationPerm by remember { mutableStateOf(checkNotificationPermission(context)) }
    var targetImeVersion by remember { mutableStateOf(queryTargetImeVersion(context)) }
    var pendingStartAfterNotifPerm by remember { mutableStateOf(false) }

    // Preview last report dialog
    var showPreviewDialog by remember { mutableStateOf(false) }
    var previewText by remember { mutableStateOf("") }

    // GitHub Updater state
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<ReleaseInfo?>(null) }
    var showUpdatePromptDialog by remember { mutableStateOf(false) }
    var updateStatusMessage by remember { mutableStateOf<String?>(null) }
    var downloadingApk by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf<DownloadProgress?>(null) }
    var pendingInstallApk by remember { mutableStateOf<File?>(null) }
    var showUnknownSourceDialog by remember { mutableStateOf(false) }

    fun refreshAllStatus() {
        ShizukuBridge.refreshStatus()
        hasNotificationPerm = checkNotificationPermission(context)
        targetImeVersion = queryTargetImeVersion(context)
    }

    fun startMonitoringNow() {
        ContextCompat.startForegroundService(context, LogMonitorService.startIntent(context))
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPerm = granted || checkNotificationPermission(context)
        if (hasNotificationPerm && pendingStartAfterNotifPerm) {
            pendingStartAfterNotifPerm = false
            startMonitoringNow()
        } else {
            pendingStartAfterNotifPerm = false
        }
    }

    fun triggerStartMonitoring() {
        if (!ShizukuBridge.refreshStatus().isReady) {
            if (ShizukuBridge.status.value.binderAlive && !ShizukuBridge.status.value.permissionGranted) {
                ShizukuBridge.requestPermission()
            }
            return
        }
        if (!checkNotificationPermission(context) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            scope.launch {
                val grantedByShizuku = ShizukuBridge.tryGrantNotificationPermission(context)
                hasNotificationPerm = grantedByShizuku || checkNotificationPermission(context)
                if (hasNotificationPerm) {
                    startMonitoringNow()
                } else {
                    pendingStartAfterNotifPerm = true
                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        } else {
            startMonitoringNow()
        }
    }

    fun checkGitHubUpdates(showUpToDateToast: Boolean) {
        if (checkingUpdate || downloadingApk) return
        checkingUpdate = true
        if (showUpToDateToast) {
            updateStatusMessage = "正在連線 GitHub 檢查最新版本…"
        }
        scope.launch {
            when (val res = updater.checkLatestRelease(BuildConfig.GITHUB_REPO_URL)) {
                is UpdateCheckResult.Success -> {
                    updateInfo = res.info
                    checkingUpdate = false
                    if (res.info.hasUpdate) {
                        updateStatusMessage = "發現新版本 ${res.info.tagName}（目前為 v${BuildConfig.VERSION_NAME}）"
                        showUpdatePromptDialog = true
                    } else if (showUpToDateToast) {
                        updateStatusMessage = "目前已是最新版本（v${BuildConfig.VERSION_NAME} / 遠端 ${res.info.tagName}）"
                    }
                }

                is UpdateCheckResult.Error -> {
                    checkingUpdate = false
                    if (showUpToDateToast) {
                        updateStatusMessage = "檢查更新失敗：${res.message}"
                    }
                }
            }
        }
    }

    fun startApkDownload(info: ReleaseInfo) {
        val url = info.apkDownloadUrl
        if (url.isNullOrBlank()) {
            updateStatusMessage = "此 Release (${info.tagName}) 尚未附加 APK 檔案"
            return
        }
        showUpdatePromptDialog = false
        downloadingApk = true
        downloadProgress = DownloadProgress(0f, 0L, info.apkSizeBytes)
        updateStatusMessage = "正在下載 ${info.tagName} 更新檔…"

        scope.launch {
            val res = updater.downloadApk(
                context = context,
                downloadUrl = url,
                expectedTotalBytes = info.apkSizeBytes,
                onProgress = { progress -> downloadProgress = progress }
            )
            downloadingApk = false
            res.onSuccess { apkFile ->
                pendingInstallApk = apkFile
                if (updater.canRequestPackageInstalls(context)) {
                    updateStatusMessage = "下載完成，正在啟動系統安裝程式…"
                    updater.launchApkInstaller(context, apkFile)
                } else {
                    updateStatusMessage = "下載完成！請先允許「安裝未知應用程式」權限即可安裝。"
                    showUnknownSourceDialog = true
                }
            }.onFailure { err ->
                updateStatusMessage = "下載失敗：${err.localizedMessage ?: "未知錯誤"}"
            }
        }
    }

    // Refresh permissions & pending APK install when returning to foreground
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshAllStatus()
                val waitingApk = pendingInstallApk
                if (waitingApk != null && waitingApk.exists() && updater.canRequestPackageInstalls(context)) {
                    showUnknownSourceDialog = false
                    updateStatusMessage = "已取得安裝權限，正在啟動安裝程式…"
                    updater.launchApkInstaller(context, waitingApk)
                    pendingInstallApk = null
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Silent GitHub update check on launch
    LaunchedEffect(Unit) {
        refreshAllStatus()
        checkGitHubUpdates(showUpToDateToast = false)
    }

    LaunchedEffect(showPreviewDialog, monitorState.lastReport) {
        val rep = monitorState.lastReport
        if (showPreviewDialog && rep != null) {
            previewText = withContext(Dispatchers.IO) {
                runCatching {
                    val full = rep.file.readText(Charsets.UTF_8)
                    if (full.length > 28_000) {
                        full.take(12_000) + "\n\n...（中間略過以維持預覽流暢，完整檔案已夾帶於附件）...\n\n" + full.takeLast(14_000)
                    } else {
                        full
                    }
                }.getOrElse { "無法讀取檔案：${it.message}" }
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                modifier = Modifier.statusBarsPadding(),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                ),
                title = {
                    Column {
                        Text(
                            text = "DxVoice 診斷助手",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "v${BuildConfig.VERSION_NAME} ・ Shizuku 異常回報輔助工具",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showGuideDialog = true }) {
                        Icon(Icons.Rounded.HelpOutline, contentDescription = "使用說明與隱私保證")
                    }
                    IconButton(onClick = { refreshAllStatus() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "重新整理狀態")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 0. Update available inline banner (if user dismissed dialog or downloading)
            val availableUpdate = updateInfo
            if ((availableUpdate?.hasUpdate == true) || downloadingApk) {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Rounded.SystemUpdate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = if (downloadingApk) {
                                    "正在下載更新 ${availableUpdate?.tagName.orEmpty()}"
                                } else {
                                    "GitHub 有新版本可下載：${availableUpdate?.tagName.orEmpty()}"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        if (downloadingApk) {
                            val prog = downloadProgress
                            if (prog != null && prog.fraction >= 0f) {
                                LinearProgressIndicator(
                                    progress = { prog.fraction },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                val pct = (prog.fraction * 100).toInt()
                                val dlMb = prog.downloadedBytes / (1024f * 1024f)
                                val totMb = prog.totalBytes / (1024f * 1024f)
                                Text(
                                    text = if (prog.totalBytes > 0L) {
                                        "下載進度：$pct%（${String.format(Locale.US, "%.2f", dlMb)} / ${String.format(Locale.US, "%.2f", totMb)} MB）"
                                    } else {
                                        "已下載 ${String.format(Locale.US, "%.2f", dlMb)} MB…"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        } else if (availableUpdate != null) {
                            if (availableUpdate.body.isNotBlank()) {
                                Text(
                                    text = availableUpdate.body.trim().take(240),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { startApkDownload(availableUpdate) }) {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text("立即下載並安裝")
                                }
                                OutlinedButton(onClick = { openUrl(context, availableUpdate.htmlUrl) }) {
                                    Text("前往 GitHub")
                                }
                            }
                        }
                    }
                }
            }

            // 1. Primary Control Card (Start / Active Monitoring / Capture)
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (monitorState.isMonitoring) {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.surface
                    }
                ),
                border = BorderStroke(
                    1.dp,
                    if (monitorState.isMonitoring) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline
                )
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (monitorState.isMonitoring) {
                                Icons.Rounded.NotificationsActive
                            } else {
                                Icons.Rounded.BugReport
                            },
                            contentDescription = null,
                            tint = if (monitorState.isMonitoring) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                        )
                        Column {
                            Text(
                                text = if (monitorState.isMonitoring) {
                                    "異常 Log 偵測中（通知欄已啟動）"
                                } else {
                                    "一鍵啟動異常偵測"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (monitorState.isMonitoring) {
                                    val since = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                                        .format(Date(monitorState.sessionStartMillis))
                                    "自 $since 開始記錄；請切到其他 App 復現問題，完成後點通知即可抓取"
                                } else {
                                    "需由您手動點擊開始，不會在背景偷偷執行"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (!monitorState.isMonitoring) {
                        Button(
                            onClick = { triggerStartMonitoring() },
                            enabled = shizukuStatus.isReady,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(Modifier.size(8.dp))
                            Text(
                                text = if (shizukuStatus.isReady) {
                                    "開始偵測 Log（於通知欄發出提示）"
                                } else {
                                    "請先於下方完成 Shizuku 啟動與授權"
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (shizukuStatus.isReady) {
                            OutlinedButton(
                                onClick = {
                                    context.startActivity(
                                        CaptureDispatchActivity.createCaptureIntent(context, 0L)
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Rounded.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(8.dp))
                                Text("剛才已經異常？直接抓取最近 Log 與設定")
                            }
                        }
                    } else {
                        Button(
                            onClick = {
                                context.startActivity(
                                    CaptureDispatchActivity.createCaptureIntent(
                                        context,
                                        monitorState.sessionStartMillis
                                    )
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            )
                        ) {
                            Icon(Icons.Rounded.Email, contentDescription = null)
                            Spacer(Modifier.size(8.dp))
                            Text("已復現問題：立即抓取 Log 並開啟 Gmail", fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                runCatching { context.startService(LogMonitorService.stopIntent(context)) }
                                MonitorSessionStore.markMonitoringStopped()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("停止偵測並關閉通知")
                        }
                    }

                    if (!monitorState.lastError.isNullOrBlank()) {
                        Text(
                            text = "上次擷取錯誤：${monitorState.lastError}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            // 2. Last Captured Report Card (if any)
            val lastReport = monitorState.lastReport
            if (lastReport != null) {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "最近一次抓取的診斷紀錄",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${lastReport.fileName}\n${lastReport.summaryPreview}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(onClick = { GmailReportLauncher.openGmailOrChooser(context, lastReport) }) {
                                Icon(Icons.Rounded.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("開啟 Gmail（自行按傳送）")
                            }
                            OutlinedButton(onClick = { showPreviewDialog = true }) {
                                Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("預覽完整內容")
                            }
                        }
                    }
                }
            }

            // 3. Shizuku & Environment Checklist Card
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "環境與權限狀態檢查",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    StatusRow(
                        ok = shizukuStatus.isReady,
                        title = "Shizuku 連線與授權",
                        detail = shizukuStatus.privilegeLabel
                    )
                    StatusRow(
                        ok = hasNotificationPerm,
                        title = "通知欄顯示權限",
                        detail = if (hasNotificationPerm) "已允許（啟動偵測時將顯示通知按鈕）" else "尚未允許（Android 13+ 需允許通知）"
                    )
                    StatusRow(
                        ok = targetImeVersion != null,
                        title = "目標輸入法（DxVoice-IME）",
                        detail = targetImeVersion ?: "未偵測到 com.dx9901mk5.pixelvoiceime"
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!shizukuStatus.installed) {
                            Button(onClick = {
                                openUrl(context, "https://play.google.com/store/apps/details?id=${ShizukuBridge.SHIZUKU_PACKAGE}")
                            }) {
                                Text("前往安裝 Shizuku")
                            }
                        } else if (!shizukuStatus.binderAlive) {
                            Button(onClick = { launchPackage(context, ShizukuBridge.SHIZUKU_PACKAGE) }) {
                                Text("開啟 Shizuku 啟動服務")
                            }
                        } else if (!shizukuStatus.permissionGranted) {
                            Button(onClick = { ShizukuBridge.requestPermission() }) {
                                Text("一鍵授權 Shizuku")
                            }
                        }

                        if (!hasNotificationPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            OutlinedButton(onClick = {
                                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }) {
                                Text("允許通知權限")
                            }
                        }

                        OutlinedButton(onClick = { refreshAllStatus() }) {
                            Text("重新檢查")
                        }
                    }
                }
            }

            // 4. Step-by-Step User Tutorial Card
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "使用步驟教學（4 步驟完成回報）",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    StepItem("1", "啟動並授權 Shizuku", "先在 Shizuku App 內以「無線除錯」啟動服務，再回到本 App 點擊「一鍵授權 Shizuku」。")
                    StepItem("2", "點擊「開始偵測 Log」", "確認通知欄出現「DxVoice 異常 Log 偵測中」提示後，可按 Home 鍵縮小本 App。")
                    StepItem("3", "回到平常的 App 復現問題", "切回 LINE / 瀏覽器等 App 打開 DxVoice-IME 操作，讓異常再次出現（例如無反應、未偵測語音、閃退等）。")
                    StepItem("4", "下拉通知欄點擊通知 → Gmail 寄出", "點一下偵測通知即可透過 Shizuku 抓取問題期間 Log 與輸入法設定，並自動開啟 Gmail 填妥收件人（${BuildConfig.DEVELOPER_EMAIL}）與附件；您可先檢視內容，最後由您自己按下「傳送」。")
                }
            }

            // 5. Privacy Zero-Leak Guarantee Card
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.30f)
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.VerifiedUser,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Text(
                            text = "隱私安全承諾（絕不涉及個人隱私）",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    Text(
                        text = "• 不會自動背景執行或私下回傳：只有在您手動按「開始偵測」並點擊「抓取」時才運作。\n" +
                            "• 僅記錄技術除錯資訊：只擷取 DxVoice-IME 程式設定開關、離線語言包安裝狀態、麥克風/音訊/輸入法系統事件與崩潰堆疊。\n" +
                            "• 絕對排除個人敏感資料：不收集您說的話、輸入文字、密碼、簡訊、通知內容、聯絡人、自訂詞庫字詞、聲紋特徵檔，也不會讀取任何 API Key 原文（僅記錄是否已設定）。\n" +
                            "• 寄出前完全透明由您把關：只會開啟 Gmail 草稿並附上純文字 .txt 檔，隨時可點「預覽完整內容」，送出按鈕 100% 由您自行選擇按下。",
                        style = MaterialTheme.typography.bodySmall,
                        lineHeight = 19.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // 6. GitHub Update & Fixed Signature Info Card
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "GitHub 自動更新與固定簽章",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "目前版本：v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})\n" +
                            "簽章指紋（固定簽名）：SHA-256 77:41:24:FC:…:7A:69:BF\n" +
                            "開源倉庫：${BuildConfig.GITHUB_REPO_URL}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (!updater.canRequestPackageInstalls(context) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        OutlinedButton(onClick = { openUnknownSourcesSettings(context) }) {
                            Text("允許安裝未知來源更新檔")
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            enabled = !checkingUpdate && !downloadingApk,
                            onClick = { checkGitHubUpdates(showUpToDateToast = true) }
                        ) {
                            Text(if (checkingUpdate) "檢查中…" else "檢查 GitHub 更新")
                        }

                        if (availableUpdate?.hasUpdate == true && !downloadingApk) {
                            Button(onClick = { startApkDownload(availableUpdate) }) {
                                Text("下載 ${availableUpdate.tagName}")
                            }
                        }

                        OutlinedButton(onClick = { openUrl(context, BuildConfig.GITHUB_REPO_URL) }) {
                            Text("查看開源原始碼")
                        }
                    }

                    if (!updateStatusMessage.isNullOrBlank()) {
                        Text(
                            text = updateStatusMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }

    // First-launch & help guide dialog
    if (showGuideDialog) {
        AlertDialog(
            onDismissRequest = {
                prefs.edit().putBoolean("guide_acknowledged_v1", true).apply()
                showGuideDialog = false
            },
            icon = {
                Icon(
                    Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary
                )
            },
            title = { Text("歡迎使用 DxVoice 診斷助手") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "本工具專為協助排查「DxVoice-IME」異常而設計，完全開源且不涉及任何個人隱私：",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "【使用方式】\n" +
                            "1. 先啟動並授權 Shizuku。\n" +
                            "2. 點擊「開始偵測 Log」，通知欄會顯示常駐偵測提示。\n" +
                            "3. 切回其他 App 操作輸入法，讓異常再次出現。\n" +
                            "4. 下拉通知欄點擊該通知，即可抓取問題期間 Log 與輸入法設定，並直接開啟 Gmail 填好收件人（${BuildConfig.DEVELOPER_EMAIL}）與附件，最後由您決定是否按下傳送。",
                        style = MaterialTheme.typography.bodySmall,
                        lineHeight = 19.sp
                    )
                    HorizontalDivider()
                    Text(
                        text = "【隱私安全保證】\n" +
                            "• 絕不擷取您講過的話、輸入的文字、密碼、簡訊、通知、聯絡人、自訂詞庫或聲紋資料。\n" +
                            "• 絕不讀取任何 API Key 原文（設定紀錄僅標示已設定／未設定）。\n" +
                            "• 絕不會自動送出郵件，寄送前皆可預覽 .txt 內容，由您親自點擊傳送。",
                        style = MaterialTheme.typography.bodySmall,
                        lineHeight = 19.sp,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        prefs.edit().putBoolean("guide_acknowledged_v1", true).apply()
                        showGuideDialog = false
                    }
                ) {
                    Text("我已了解，開始使用")
                }
            }
        )
    }

    // Update Available confirmation dialog
    val infoForDialog = updateInfo
    if (showUpdatePromptDialog && infoForDialog != null && infoForDialog.hasUpdate) {
        AlertDialog(
            onDismissRequest = { showUpdatePromptDialog = false },
            icon = {
                Icon(
                    Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text("發現新版本 ${infoForDialog.tagName}") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "目前版本：v${BuildConfig.VERSION_NAME}\n最新版本：${infoForDialog.tagName}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (infoForDialog.body.isNotBlank()) {
                        Text(
                            text = infoForDialog.body.trim(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "確定後將顯示下載進度條，下載完成後自動進入系統安裝畫面（固定簽名直接覆蓋更新）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            confirmButton = {
                Button(onClick = { startApkDownload(infoForDialog) }) {
                    Text("確定下載並安裝")
                }
            },
            dismissButton = {
                TextButton(onClick = { showUpdatePromptDialog = false }) {
                    Text("稍後再說")
                }
            }
        )
    }

    // Unknown sources permission dialog before installing downloaded APK
    if (showUnknownSourceDialog && pendingInstallApk != null) {
        AlertDialog(
            onDismissRequest = { showUnknownSourceDialog = false },
            title = { Text("需要允許安裝更新檔") },
            text = {
                Text("新版 APK 已下載完成。請在系統設定中開啟「允許來自此來源的應用程式」，返回後將自動進入安裝畫面。")
            },
            confirmButton = {
                Button(onClick = { openUnknownSourcesSettings(context) }) {
                    Text("前往開啟權限")
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnknownSourceDialog = false }) {
                    Text("稍後")
                }
            }
        )
    }

    // Full log preview dialog
    if (showPreviewDialog && monitorState.lastReport != null) {
        AlertDialog(
            onDismissRequest = { showPreviewDialog = false },
            title = { Text("診斷檔案預覽（確認無隱私）") },
            text = {
                Column(
                    modifier = Modifier
                        .height(400.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = previewText.ifBlank { "載入中…" },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showPreviewDialog = false }) {
                    Text("關閉預覽")
                }
            }
        )
    }
}

@Composable
private fun StatusRow(ok: Boolean, title: String, detail: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
            contentDescription = null,
            tint = if (ok) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Column {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StepItem(number: String, title: String, desc: String) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            Text(
                text = number,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun checkNotificationPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}

private fun queryTargetImeVersion(context: Context): String? {
    return runCatching {
        val info = context.packageManager.getPackageInfo(BuildConfig.TARGET_IME_PACKAGE, 0)
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        "已安裝 v${info.versionName} (code $code)"
    }.getOrNull()
}

private fun openUrl(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

private fun launchPackage(context: Context, pkg: String) {
    val launch = context.packageManager.getLaunchIntentForPackage(pkg)
    if (launch != null) {
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(launch) }
    }
}

private fun openUnknownSourcesSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }
}
