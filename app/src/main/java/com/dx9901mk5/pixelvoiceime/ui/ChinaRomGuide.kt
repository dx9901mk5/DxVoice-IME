package com.dx9901mk5.pixelvoiceime.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dx9901mk5.pixelvoiceime.PixelVoiceApp
import com.dx9901mk5.pixelvoiceime.R
import com.dx9901mk5.pixelvoiceime.asr.AndroidSpeechEngine

private const val GOOGLE_SPEECH_PKG = "com.google.android.tts"

private val CHINA_ROM_BRANDS = listOf(
    "vivo", "iqoo", "oppo", "realme", "oneplus", "xiaomi", "redmi", "poco",
    "huawei", "honor", "meizu", "nubia", "zte"
)

/** 中國品牌手機，且系統預設辨識服務是陸版助理或沒有可用的 Google 辨識服務。 */
private fun needsGoogleSpeechGuide(context: Context): Boolean {
    val brand = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
    if (CHINA_ROM_BRANDS.none { it in brand }) return false
    return AndroidSpeechEngine(context).needsGoogleSpeechSetup()
}

private fun isInstalled(context: Context, pkg: String): Boolean =
    runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess

private fun open(context: Context, vararg intents: Intent) {
    for (intent in intents) {
        val ok = runCatching {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (ok) return
    }
}

private fun appDetails(pkg: String) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))

@Composable
private fun GuideActions(context: Context) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Button(
            onClick = {
                open(
                    context,
                    Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$GOOGLE_SPEECH_PKG"))
                        .setPackage("com.android.vending"),
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$GOOGLE_SPEECH_PKG"))
                )
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.cn_guide_btn_store)) }

        if (isInstalled(context, GOOGLE_SPEECH_PKG)) {
            OutlinedButton(
                onClick = { open(context, appDetails(GOOGLE_SPEECH_PKG)) },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.cn_guide_btn_google_perm)) }
        }
        OutlinedButton(
            onClick = { open(context, appDetails(context.packageName)) },
            modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.cn_guide_btn_app_perm)) }
        OutlinedButton(
            onClick = {
                open(
                    context,
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                    appDetails(context.packageName)
                )
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.cn_guide_btn_battery)) }
    }
}

/** 陸版手機引導卡：第一次自動跳出說明，之後可從卡片重新打開。其他手機不顯示。 */
@Composable
fun ChinaRomGuideCard() {
    val context = LocalContext.current
    val app = context.applicationContext as PixelVoiceApp
    if (!remember { needsGoogleSpeechGuide(context) }) return

    var showDialog by remember { mutableStateOf(!app.prefs.config.value.chinaRomGuideSeen) }
    val close: () -> Unit = {
        showDialog = false
        app.prefs.update { it.copy(chinaRomGuideSeen = true) }
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.cn_guide_title), fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(stringResource(R.string.cn_guide_body), style = MaterialTheme.typography.bodySmall)
                    GuideActions(context)
                }
            },
            confirmButton = {
                TextButton(onClick = close) { Text(stringResource(R.string.floating_a11y_notice_ok)) }
            }
        )
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.cn_guide_title), fontWeight = FontWeight.SemiBold)
            OutlinedButton(onClick = { showDialog = true }) {
                Text(stringResource(R.string.cn_guide_open))
            }
        }
    }
}
