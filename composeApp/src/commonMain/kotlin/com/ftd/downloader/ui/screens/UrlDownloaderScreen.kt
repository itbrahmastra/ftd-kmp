package com.ftd.downloader.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ftd.downloader.domain.model.AppUiState
import com.ftd.downloader.domain.model.AudioBitrate
import com.ftd.downloader.domain.model.DownloadFormat
import com.ftd.downloader.ui.components.BitrateSelectorRow
import com.ftd.downloader.ui.components.DestinationFolderCard
import com.ftd.downloader.ui.components.SectionCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UrlDownloaderScreen(
    state: AppUiState,
    onUrlTextChange: (String) -> Unit,
    onBrowseTxt: () -> Unit,
    onPreviewPlaylist: () -> Unit,
    onPaste: () -> Unit,
    onClear: () -> Unit,
    onBrowseOutputDir: () -> Unit,
    onOpenOutputDir: () -> Unit,
    onSelectFormat: (DownloadFormat) -> Unit,
    onSelectBitrate: (AudioBitrate) -> Unit,
    onToggleEntirePlaylist: (Boolean) -> Unit,
    onToggleSubfolder: (Boolean) -> Unit,
    onPlaylistRangeChange: (String) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onShowProgressDetails: () -> Unit,
    onStartDownload: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    val urlCount = state.detectedUrls.size
    val playlistCount = state.playlistUrls.size

    val countSummary = when {
        urlCount == 0 -> "0 URLs detected"
        urlCount == 1 && playlistCount == 1 -> "1 Playlist detected"
        urlCount == 1 -> "1 URL ready"
        playlistCount > 0 -> "$urlCount URLs · $playlistCount playlist(s)"
        else -> "$urlCount URLs ready (Batch)"
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. URL & Playlist Input Card
        SectionCard(
            title = "URLs, Playlists or .txt List",
            trailing = {
                Text(
                    text = countSummary,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (urlCount > 0) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        ) {
            OutlinedTextField(
                value = state.urlInputText,
                onValueChange = onUrlTextChange,
                enabled = !state.isProcessingUrl,
                placeholder = {
                    Text("Paste one or more video / playlist URLs (or load a .txt file)...")
                },
                minLines = 3,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth()
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onBrowseTxt,
                    enabled = !state.isProcessingUrl
                ) {
                    Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Load .txt")
                }

                OutlinedButton(
                    onClick = onPreviewPlaylist,
                    enabled = !state.isProcessingUrl && !state.previewLoading
                ) {
                    if (state.previewLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("Preview")
                }

                OutlinedButton(
                    onClick = onPaste,
                    enabled = !state.isProcessingUrl
                ) {
                    Icon(Icons.Outlined.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Paste")
                }

                OutlinedButton(
                    onClick = onClear,
                    enabled = !state.isProcessingUrl && state.urlInputText.isNotEmpty()
                ) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Clear")
                }
            }

            AnimatedVisibility(visible = playlistCount > 0) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlaylistPlay,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = if (playlistCount == 1) {
                                "Playlist detected. Options below apply to all playlist items."
                            } else {
                                "$playlistCount playlists in queue. Options below apply to all items."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }

        // 2. Destination Folder Card
        DestinationFolderCard(
            outputDirDisplay = state.outputDirDisplay,
            onBrowseClick = onBrowseOutputDir,
            onOpenClick = onOpenOutputDir,
            enabled = !state.isProcessingUrl
        )

        // 3. Format & Audio Quality Card
        SectionCard(title = "Format & Quality") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DownloadFormat.entries.forEach { fmt ->
                    val icon = when (fmt) {
                        DownloadFormat.VIDEO_MP4 -> Icons.Outlined.VideoFile
                        DownloadFormat.AUDIO_MP3 -> Icons.Outlined.AudioFile
                        DownloadFormat.BOTH_MP4_MP3 -> Icons.Outlined.Inventory2
                        DownloadFormat.ORIGINAL -> Icons.Outlined.Bolt
                    }
                    FilterChip(
                        selected = state.downloadFormat == fmt,
                        onClick = { onSelectFormat(fmt) },
                        enabled = !state.isProcessingUrl,
                        leadingIcon = {
                            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        label = { Text(fmt.label) }
                    )
                }
            }

            BitrateSelectorRow(
                selectedBitrate = state.urlBitrate,
                onSelectBitrate = onSelectBitrate,
                caption = "Applies to MP3 audio extraction",
                enabled = !state.isProcessingUrl &&
                    (state.downloadFormat == DownloadFormat.AUDIO_MP3 ||
                        state.downloadFormat == DownloadFormat.BOTH_MP4_MP3)
            )
        }

        // 4. Playlist Settings Card
        SectionCard(title = "Playlist Settings") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Download / convert entire playlist",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Process all entries when a playlist link is supplied",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = state.downloadEntirePlaylist,
                    onCheckedChange = onToggleEntirePlaylist,
                    enabled = !state.isProcessingUrl
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Create subfolder per playlist",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Group playlist tracks cleanly into their own directory",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = state.createPlaylistSubfolder,
                    onCheckedChange = onToggleSubfolder,
                    enabled = !state.isProcessingUrl && state.downloadEntirePlaylist
                )
            }

            OutlinedTextField(
                value = state.playlistRange,
                onValueChange = onPlaylistRangeChange,
                enabled = !state.isProcessingUrl && state.downloadEntirePlaylist,
                singleLine = true,
                label = { Text("Playlist range / items") },
                placeholder = { Text("All (or e.g. 1-20)") },
                modifier = Modifier.fillMaxWidth()
            )
        }

        // 4b. Download & Network Settings Card
        SectionCard(title = "Download & Network Settings") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (state.isWifiConnected) Icons.Outlined.Wifi else Icons.Outlined.WifiOff,
                        contentDescription = null,
                        tint = if (state.isWifiConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                    Column {
                        Text(
                            text = "Download only on Wi-Fi",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (state.isWifiConnected) {
                                "Wi-Fi connected · Auto-pauses if Wi-Fi disconnects"
                            } else {
                                "Wi-Fi not connected (Cellular/Offline)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.isWifiConnected) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                        )
                    }
                }
                Switch(
                    checked = state.downloadOnlyOnWifi,
                    onCheckedChange = onToggleWifiOnly
                )
            }
        }

        // 5. Primary Action & Cancel Row
        if (state.isPaused) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.WifiOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = state.pauseReason ?: "Download paused: waiting for Wi-Fi",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.isPaused) {
                Button(
                    onClick = onResume,
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Resume Download")
                }
            } else {
                Button(
                    onClick = onStartDownload,
                    enabled = !state.isProcessingUrl && !state.isConvertingLocal,
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = state.downloadFormat.actionButtonText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (state.isProcessingUrl || state.isPaused) {
                Button(
                    onClick = onCancel,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.height(50.dp),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(Icons.Outlined.Stop, contentDescription = "Cancel", modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Cancel")
                }
            }
        }

        // 6. Queue & Item Progress Card
        SectionCard(
            title = "Progress & Status",
            trailing = {
                TextButton(onClick = onShowProgressDetails) {
                    Icon(
                        imageVector = Icons.Outlined.Visibility,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Details")
                }
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onShowProgressDetails() },
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = state.urlStatusMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = state.urlProgress.batchLabel.ifEmpty { "Queue progress" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${(state.urlProgress.batchFraction * 100).toInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    LinearProgressIndicator(
                        progress = { state.urlProgress.batchFraction.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(8.dp)
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = state.urlProgress.itemLabel.ifEmpty { "Current file progress" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${(state.urlProgress.itemFraction * 100).toInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    LinearProgressIndicator(
                        progress = { state.urlProgress.itemFraction.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(8.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (state.urlProgress.currentSpeed.isNotBlank() || state.urlProgress.currentEta.isNotBlank()) {
                        Text(
                            text = listOfNotNull(
                                state.urlProgress.currentSpeed.takeIf { it.isNotBlank() },
                                state.urlProgress.currentEta.takeIf { it.isNotBlank() }?.let { "ETA $it" }
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }

                    Text(
                        text = "Tap to view progress details & logs",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}
