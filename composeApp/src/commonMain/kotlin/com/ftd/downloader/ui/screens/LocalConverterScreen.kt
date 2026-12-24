package com.ftd.downloader.ui.screens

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
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ftd.downloader.domain.model.AppUiState
import com.ftd.downloader.domain.model.AudioBitrate
import com.ftd.downloader.domain.model.LocalTargetFormat
import com.ftd.downloader.ui.components.BitrateSelectorRow
import com.ftd.downloader.ui.components.DestinationFolderCard
import com.ftd.downloader.ui.components.SectionCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LocalConverterScreen(
    state: AppUiState,
    onSelectFiles: () -> Unit,
    onClearFiles: () -> Unit,
    onSelectTargetFormat: (LocalTargetFormat) -> Unit,
    onSelectBitrate: (AudioBitrate) -> Unit,
    onBrowseOutputDir: () -> Unit,
    onOpenOutputDir: () -> Unit,
    onStartConvert: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    val fileCount = state.selectedLocalFiles.size

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. File Selection Card
        SectionCard(
            title = "Local Media Files",
            trailing = {
                Text(
                    text = "$fileCount file(s) selected",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (fileCount > 0) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        ) {
            Text(
                text = "Convert downloaded media (.webm, .mkv, .mp4, .mov, .m4a, .opus, .wav) using FFmpeg.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onSelectFiles,
                    enabled = !state.isConvertingLocal
                ) {
                    Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Select Media Files")
                }

                OutlinedButton(
                    onClick = onClearFiles,
                    enabled = !state.isConvertingLocal && fileCount > 0
                ) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Clear List")
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (state.selectedLocalFiles.isEmpty()) {
                    Text(
                        text = "No files selected. Tap 'Select Media Files' to choose audio or video files.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                } else {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        state.selectedLocalFiles.forEachIndexed { index, file ->
                            if (index > 0) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                    modifier = Modifier.padding(vertical = 6.dp)
                                )
                            }
                            Text(
                                text = file.name,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // 2. Output Format & Bitrate Card
        SectionCard(title = "Target Output Format") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LocalTargetFormat.entries.forEach { fmt ->
                    val icon = when (fmt) {
                        LocalTargetFormat.MP3 -> Icons.Outlined.AudioFile
                        LocalTargetFormat.MP4 -> Icons.Outlined.VideoFile
                        LocalTargetFormat.WAV -> Icons.Outlined.GraphicEq
                    }
                    FilterChip(
                        selected = state.localTargetFormat == fmt,
                        onClick = { onSelectTargetFormat(fmt) },
                        enabled = !state.isConvertingLocal,
                        leadingIcon = {
                            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        label = { Text(fmt.label) }
                    )
                }
            }

            BitrateSelectorRow(
                selectedBitrate = state.localBitrate,
                onSelectBitrate = onSelectBitrate,
                caption = "Applies when converting to MP3",
                enabled = !state.isConvertingLocal && state.localTargetFormat == LocalTargetFormat.MP3
            )
        }

        // 3. Destination Folder Card
        DestinationFolderCard(
            outputDirDisplay = state.outputDirDisplay,
            onBrowseClick = onBrowseOutputDir,
            onOpenClick = onOpenOutputDir,
            enabled = !state.isConvertingLocal
        )

        // 4. Convert & Cancel Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onStartConvert,
                enabled = !state.isConvertingLocal && !state.isProcessingUrl,
                modifier = Modifier.weight(1f).height(50.dp),
                shape = MaterialTheme.shapes.medium
            ) {
                Icon(Icons.Outlined.Autorenew, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Convert Local Files")
            }

            if (state.isConvertingLocal) {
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

        // 5. Conversion Progress Card
        SectionCard(title = "Conversion Status") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = state.localStatusMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (state.isConvertingLocal) {
                    Text(
                        text = "${(state.localProgressFraction * 100).toInt()}%",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            LinearProgressIndicator(
                progress = { state.localProgressFraction.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(8.dp)
            )
        }

        Spacer(Modifier.height(12.dp))
    }
}
