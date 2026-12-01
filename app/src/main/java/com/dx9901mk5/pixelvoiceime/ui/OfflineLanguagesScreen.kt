package com.dx9901mk5.pixelvoiceime.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dx9901mk5.pixelvoiceime.R
import com.dx9901mk5.pixelvoiceime.data.VoiceImePrefs
import com.dx9901mk5.pixelvoiceime.models.OfflineModelManager
import com.dx9901mk5.pixelvoiceime.models.PackDownloadState
import com.dx9901mk5.pixelvoiceime.models.VoiceLanguageCatalog
import com.dx9901mk5.pixelvoiceime.models.VoiceLanguageItem
import kotlinx.coroutines.launch

@Composable
fun OfflineLanguagesScreen(
    modelManager: OfflineModelManager,
    prefs: VoiceImePrefs,
    onBeforePackChange: () -> Unit = {}
) {
    val packStates by modelManager.packStates.collectAsState()
    val config by prefs.config.collectAsState()
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }

    val filtered = remember(query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            VoiceLanguageCatalog.languages
        } else {
            VoiceLanguageCatalog.languages.filter {
                it.displayName.lowercase().contains(q) ||
                    it.nativeName.lowercase().contains(q) ||
                    it.bcp47.lowercase().contains(q) ||
                    it.regionGroup.lowercase().contains(q)
            }
        }
    }
    val grouped = remember(filtered) { filtered.groupBy { it.regionGroup } }
    val installedPacksCount = packStates.values.count { it is PackDownloadState.Installed }
    val installedMb = modelManager.totalInstalledBytes() / (1024f * 1024f)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Spacer(Modifier.height(4.dp))
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                ),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.offline_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.offline_desc, VoiceLanguageCatalog.languages.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(
                            R.string.offline_stats,
                            installedPacksCount,
                            installedMb,
                            VoiceLanguageCatalog.findByTag(config.activeLanguageTag).displayName
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }

        item {
            val xasrState = packStates[VoiceLanguageCatalog.PACK_STREAMING_XASR_ZH_EN] ?: PackDownloadState.NotInstalled
            if (xasrState !is PackDownloadState.Installed) {
                val hasLegacySenseVoice = packStates[VoiceLanguageCatalog.PACK_SENSEVOICE_CJK] is PackDownloadState.Installed
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer
                    ),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.offline_xasr_banner_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Text(
                            text = stringResource(
                                if (hasLegacySenseVoice) {
                                    R.string.offline_xasr_prompt_body_upgrade
                                } else {
                                    R.string.offline_xasr_prompt_body_fresh
                                }
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        when (xasrState) {
                            is PackDownloadState.Downloading -> {
                                LinearProgressIndicator(
                                    progress = { xasrState.progress },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    text = "${(xasrState.progress * 100).toInt()}% • ${xasrState.statusLabel}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                            else -> {
                                if (xasrState is PackDownloadState.Error) {
                                    Text(
                                        text = stringResource(R.string.offline_download_failed, xasrState.message),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                Button(
                                    onClick = {
                                        prefs.update { it.copy(dismissedXasrUpgradePrompt = true) }
                                        onBeforePackChange()
                                        scope.launch {
                                            val activeItem = VoiceLanguageCatalog.findByTag(config.activeLanguageTag)
                                            val targetTag = if (activeItem.packId == VoiceLanguageCatalog.PACK_STREAMING_XASR_ZH_EN) {
                                                activeItem.bcp47
                                            } else {
                                                "zh-TW"
                                            }
                                            modelManager.downloadLanguage(targetTag)
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.offline_xasr_banner_btn))
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text(stringResource(R.string.offline_search_placeholder)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                shape = RoundedCornerShape(16.dp)
            )
        }

        grouped.forEach { (region, itemsInRegion) ->
            item(key = "header_$region") {
                Text(
                    text = "$region (${itemsInRegion.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                )
            }
            items(itemsInRegion, key = { it.bcp47 }) { lang ->
                val state = packStates[lang.packId] ?: PackDownloadState.NotInstalled
                val pack = VoiceLanguageCatalog.modelPacks[lang.packId]
                val isSelected = config.activeLanguageTag.equals(lang.bcp47, ignoreCase = true)

                LanguageRowCard(
                    lang = lang,
                    packSizeMb = pack?.approxSizeMb ?: 100,
                    state = state,
                    isActive = isSelected,
                    onSelectActive = {
                        modelManager.enableLanguage(lang.bcp47)
                        prefs.update { it.copy(activeLanguageTag = lang.bcp47) }
                    },
                    onDownload = {
                        scope.launch { modelManager.downloadLanguage(lang.bcp47) }
                    },
                    onRedownloadPack = {
                        onBeforePackChange()
                        scope.launch { modelManager.redownloadLanguage(lang.bcp47) }
                    },
                    onDeletePack = {
                        onBeforePackChange()
                        scope.launch { modelManager.deletePack(lang.packId) }
                    }
                )
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun LanguageRowCard(
    lang: VoiceLanguageItem,
    packSizeMb: Int,
    state: PackDownloadState,
    isActive: Boolean,
    onSelectActive: () -> Unit,
    onDownload: () -> Unit,
    onRedownloadPack: () -> Unit,
    onDeletePack: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (isActive) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onSelectActive) {
                    Icon(
                        imageVector = if (isActive) {
                            Icons.Rounded.RadioButtonChecked
                        } else {
                            Icons.Rounded.RadioButtonUnchecked
                        },
                        contentDescription = stringResource(R.string.offline_set_active),
                        tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = lang.displayName,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
                    )
                    Text(
                        text = "${lang.nativeName} • ${lang.bcp47}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                when (state) {
                    is PackDownloadState.Installed -> Unit

                    is PackDownloadState.Downloading -> {
                        Text(
                            text = "${(state.progress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    is PackDownloadState.Error,
                    PackDownloadState.NotInstalled -> {
                        FilledTonalIconButton(onClick = onDownload) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = stringResource(R.string.offline_download_pack, packSizeMb)
                            )
                        }
                    }
                }
            }

            if (state is PackDownloadState.Installed) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = stringResource(R.string.offline_installed),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.offline_installed),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            IconButton(onClick = onRedownloadPack) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.offline_redownload_pack),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(onClick = onDeletePack) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(R.string.offline_delete_pack),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                }
            }

            if (state is PackDownloadState.Downloading) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { state.progress },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = state.statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (state is PackDownloadState.Error) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.offline_download_failed, state.message),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
