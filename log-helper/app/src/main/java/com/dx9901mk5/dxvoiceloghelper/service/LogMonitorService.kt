package com.dx9901mk5.dxvoiceloghelper.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.dx9901mk5.dxvoiceloghelper.R
import com.dx9901mk5.dxvoiceloghelper.ui.CaptureDispatchActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * User-initiated foreground service that posts a persistent notification while the user
 * reproduces a DxVoice-IME issue. Tapping the notification (or its action button) opens
 * CaptureDispatchActivity to collect sanitized logs/settings via Shizuku and open Gmail.
 */
class LogMonitorService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                MonitorSessionStore.markMonitoringStopped()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            else -> {
                val startMillis = System.currentTimeMillis()
                MonitorSessionStore.markMonitoringStarted(startMillis)
                Log.i(
                    TAG,
                    "=== MONITOR_SESSION_STARTED at ${
                        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(startMillis))
                    } ==="
                )
                ensureChannel()
                val notification = buildMonitoringNotification(startMillis)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                return START_STICKY
            }
        }
    }

    override fun onDestroy() {
        MonitorSessionStore.markMonitoringStopped()
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "DxVoice 異常偵測通知",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "由使用者手動啟動，於問題復現後點擊即可透過 Shizuku 抓取 Log 與設定並開啟 Gmail"
                enableVibration(true)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildMonitoringNotification(startMillis: Long): Notification {
        val timeLabel = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(startMillis))

        val captureIntent = CaptureDispatchActivity.createCaptureIntent(this, startMillis)
        val capturePendingIntent = PendingIntent.getActivity(
            this,
            REQ_CAPTURE,
            captureIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = stopIntent(this)
        val stopPendingIntent = PendingIntent.getService(
            this,
            REQ_STOP,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_diag)
            .setContentTitle("DxVoice 異常 Log 偵測中（自 $timeLabel 開始）")
            .setContentText("請去操作輸入法復現問題；完成後點此通知抓取 Log 並開啟 Gmail")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "已開始監控 DxVoice-IME 除錯事件（不涉及隱私，不會自動寄出）。\n" +
                        "1. 請切換到原本的 App 重現問題。\n" +
                        "2. 問題出現後，直接點擊本通知即可透過 Shizuku 抓取設定與 Log 並開啟 Gmail，由您決定是否按傳送。"
                )
            )
            .setOngoing(true)
            .setOnlyAlertOnce(false)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(capturePendingIntent)
            .addAction(
                R.drawable.ic_notif_diag,
                "抓取 Log 並開 Gmail",
                capturePendingIntent
            )
            .addAction(
                0,
                "停止偵測",
                stopPendingIntent
            )
            .build()
    }

    companion object {
        private const val TAG = "DxVoiceLogHelper"
        private const val CHANNEL_ID = "dxvoice_log_monitor_v1"
        private const val NOTIFICATION_ID = 7701
        private const val REQ_CAPTURE = 7702
        private const val REQ_STOP = 7703

        const val ACTION_START = "com.dx9901mk5.dxvoiceloghelper.ACTION_START_MONITOR"
        const val ACTION_STOP = "com.dx9901mk5.dxvoiceloghelper.ACTION_STOP_MONITOR"

        fun startIntent(context: Context): Intent =
            Intent(context, LogMonitorService::class.java).apply { action = ACTION_START }

        fun stopIntent(context: Context): Intent =
            Intent(context, LogMonitorService::class.java).apply { action = ACTION_STOP }
    }
}
