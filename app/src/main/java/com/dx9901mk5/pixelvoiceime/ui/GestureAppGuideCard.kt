package com.dx9901mk5.pixelvoiceime.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dx9901mk5.pixelvoiceime.R

private val FAN_PACKAGES = listOf("com.fanrecent.switcher", "com.fanrecent.switcher.github")

private fun openFanApp(context: Context) {
    val pm = context.packageManager
    val intent = FAN_PACKAGES.firstNotNullOfOrNull { pm.getLaunchIntentForPackage(it) }
    if (intent != null) {
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    } else {
        Toast.makeText(context, context.getString(R.string.gesture_guide_not_installed), Toast.LENGTH_LONG).show()
    }
}

private fun openAccessibility(context: Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * 「扇形多工手勢」在本 App 設定頁沒反應的說明：
 * 扇形預設把所有輸入法 App 放進排除清單，這張心智圖帶使用者一步步改，每個節點附連結按鈕。
 */
@Composable
fun GestureAppGuideCard() {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val lineColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = stringResource(if (expanded) R.string.gesture_guide_title_open else R.string.gesture_guide_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
            )
            if (expanded) {
                // 根節點
                MindNode(
                    text = stringResource(R.string.gesture_guide_root),
                    strong = true,
                    modifier = Modifier.fillMaxWidth()
                )
                // 分支：左側主幹線 + 每個節點一條橫線
                Column(
                    modifier = Modifier
                        .padding(start = 10.dp)
                        .drawBehind {
                            drawLine(
                                color = lineColor,
                                start = Offset(0f, 0f),
                                end = Offset(0f, size.height - 28.dp.toPx()),
                                strokeWidth = 2.dp.toPx()
                            )
                        },
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Branch(lineColor) {
                        MindNode(text = stringResource(R.string.gesture_guide_cause))
                    }
                    Branch(lineColor) {
                        MindNode(
                            text = stringResource(R.string.gesture_guide_step1),
                            actionLabel = stringResource(R.string.gesture_guide_open_fan),
                            onAction = { openFanApp(context) }
                        )
                    }
                    Branch(lineColor) {
                        MindNode(
                            text = stringResource(R.string.gesture_guide_step2),
                            actionLabel = stringResource(R.string.gesture_guide_open_fan),
                            onAction = { openFanApp(context) }
                        )
                    }
                    Branch(lineColor) {
                        MindNode(
                            text = stringResource(R.string.gesture_guide_step3),
                            actionLabel = stringResource(R.string.gesture_guide_open_acc),
                            onAction = { openAccessibility(context) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Branch(lineColor: Color, content: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .width(14.dp)
                .height(2.dp)
                .drawBehind { drawRect(lineColor) }
        )
        Box(modifier = Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun MindNode(
    text: String,
    modifier: Modifier = Modifier,
    strong: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = if (strong) 0.9f else 0.4f)),
        colors = CardDefaults.cardColors(
            containerColor = if (strong) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            }
        )
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal
            )
            if (actionLabel != null && onAction != null) {
                OutlinedButton(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}
