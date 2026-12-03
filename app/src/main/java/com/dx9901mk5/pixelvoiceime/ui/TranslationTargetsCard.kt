package com.dx9901mk5.pixelvoiceime.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dx9901mk5.pixelvoiceime.R
import com.dx9901mk5.pixelvoiceime.ai.LocalTranslator
import com.dx9901mk5.pixelvoiceime.data.VoiceImePrefs
import kotlinx.coroutines.launch

/** 翻譯目標語言：勾選要出現在鍵盤「譯」按鈕循環中的語言，並可預先下載離線語言包。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TranslationTargetsCard(prefs: VoiceImePrefs) {
    val config by prefs.config.collectAsState()
    val scope = rememberCoroutineScope()
    val enabled = LocalTranslator.parseEnabled(config.enabledTranslationTargets)
    var downloaded by remember { mutableStateOf<Set<String>>(emptySet()) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { downloaded = LocalTranslator.downloadedPacks() }

    fun isReady(code: String): Boolean {
        if (code.startsWith("zh")) return true
        val ml = LocalTranslator.mlKitLangFor(code) ?: return false
        return ml in downloaded
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = stringResource(R.string.trans_targets_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.trans_targets_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                LocalTranslator.allTargets.forEach { opt ->
                    val on = opt.code in enabled
                    FilterChip(
                        selected = on,
                        onClick = {
                            val next = if (on) enabled - opt.code else enabled + opt.code
                            prefs.update { cfg ->
                                // 取消勾選正在使用的語言時，回到「原文」
                                val cur = LocalTranslator.normalizeCode(cfg.targetTranslationLang)
                                cfg.copy(
                                    enabledTranslationTargets = next.joinToString(","),
                                    targetTranslationLang = if (cur == opt.code && on) "" else cfg.targetTranslationLang
                                )
                            }
                        },
                        label = {
                            Text(if (on && isReady(opt.code)) "${opt.fullName} ✓" else opt.fullName)
                        }
                    )
                }
            }
            if (enabled.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.trans_online_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.trans_online_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    enabled.forEach { code ->
                        val online = LocalTranslator.prefersOnlinePolish(code, config.onlinePolishOverrides)
                        FilterChip(
                            selected = online,
                            onClick = {
                                prefs.update { cfg ->
                                    cfg.copy(onlinePolishOverrides = LocalTranslator.setOnlinePolish(cfg.onlinePolishOverrides, code, !online))
                                }
                            },
                            label = {
                                Text(LocalTranslator.findTarget(code).fullName + if (online) " ☁" else "")
                            }
                        )
                    }
                }
            }
            val missing = enabled.count { !isReady(it) }
            if (missing > 0 && status == null) {
                Text(
                    text = stringResource(R.string.trans_targets_missing, missing),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            OutlinedButton(
                enabled = !busy && enabled.isNotEmpty(),
                onClick = {
                    busy = true
                    status = null
                    scope.launch {
                        var failed = 0
                        enabled.filter { !it.startsWith("zh") }.forEach { code ->
                            if (LocalTranslator.downloadPack(code).isFailure) failed++
                        }
                        // 中英互譯一律需要英文語言包當中介，確保它也下載好
                        if (enabled.any { it.startsWith("zh") } && LocalTranslator.downloadPack("en").isFailure) failed++
                        downloaded = LocalTranslator.downloadedPacks()
                        busy = false
                        status = if (failed == 0) "OK" else "FAIL:$failed"
                    }
                }
            ) {
                Text(stringResource(if (busy) R.string.trans_targets_downloading else R.string.trans_targets_download))
            }
            status?.let { s ->
                Text(
                    text = if (s == "OK") {
                        stringResource(R.string.trans_targets_done)
                    } else {
                        stringResource(R.string.trans_targets_fail, s.removePrefix("FAIL:"))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
