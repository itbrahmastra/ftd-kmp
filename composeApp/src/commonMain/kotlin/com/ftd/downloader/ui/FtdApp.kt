package com.ftd.downloader.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Transform
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.ftd.downloader.domain.model.MainTab
import com.ftd.downloader.platform.PlatformBridge
import com.ftd.downloader.state.FtdStateHolder
import com.ftd.downloader.ui.components.ErrorNoticeDialog
import com.ftd.downloader.ui.components.PlaylistPreviewDialog
import com.ftd.downloader.ui.components.ProgressDetailsDialog
import com.ftd.downloader.ui.screens.LocalConverterScreen
import com.ftd.downloader.ui.screens.UrlDownloaderScreen
import com.ftd.downloader.ui.theme.FtdTheme
import ftdv2.composeapp.generated.resources.Res
import ftdv2.composeapp.generated.resources.ftd_icon
import org.jetbrains.compose.resources.painterResource

/**
 * Shared root Compose Multiplatform entry point rendered identically on
 * Android (Jetpack Compose) and Apple iOS (ComposeUIViewController).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FtdApp(bridge: PlatformBridge) {
    val stateHolder = remember(bridge) { FtdStateHolder(bridge) }
    val state by stateHolder.uiState.collectAsState()
    val systemDark = isSystemInDarkTheme()
    var darkThemeOverride by remember { mutableStateOf<Boolean?>(null) }
    val isDark = darkThemeOverride ?: systemDark

    FtdTheme(darkTheme = isDark) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Image(
                                painter = painterResource(Res.drawable.ftd_icon),
                                contentDescription = "FTD v2 App Icon",
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                            Column {
                                Text(
                                    text = "FTD v2",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = "Media Downloader & Converter",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { darkThemeOverride = !isDark }) {
                            Icon(
                                imageVector = if (isDark) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                                contentDescription = if (isDark) "Switch to light mode" else "Switch to dark mode"
                            )
                        }
                    }
                )
            },
            bottomBar = {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    NavigationBarItem(
                        selected = state.activeTab == MainTab.URL_DOWNLOADER,
                        onClick = { stateHolder.selectTab(MainTab.URL_DOWNLOADER) },
                        icon = {
                            Icon(Icons.Outlined.CloudDownload, contentDescription = null)
                        },
                        label = { Text(MainTab.URL_DOWNLOADER.title) }
                    )
                    NavigationBarItem(
                        selected = state.activeTab == MainTab.LOCAL_CONVERTER,
                        onClick = { stateHolder.selectTab(MainTab.LOCAL_CONVERTER) },
                        icon = {
                            Icon(Icons.Outlined.Transform, contentDescription = null)
                        },
                        label = { Text(MainTab.LOCAL_CONVERTER.title) }
                    )
                }
            }
        ) { innerPadding ->
            when (state.activeTab) {
                MainTab.URL_DOWNLOADER -> UrlDownloaderScreen(
                    state = state,
                    onUrlTextChange = stateHolder::onUrlInputChanged,
                    onBrowseTxt = stateHolder::browseTxtFile,
                    onPreviewPlaylist = stateHolder::previewPlaylist,
                    onPaste = stateHolder::pasteFromClipboard,
                    onClear = stateHolder::clearUrls,
                    onBrowseOutputDir = stateHolder::browseOutputDirectory,
                    onOpenOutputDir = stateHolder::openOutputDirectory,
                    onSelectFormat = stateHolder::selectDownloadFormat,
                    onSelectBitrate = stateHolder::selectUrlBitrate,
                    onToggleEntirePlaylist = stateHolder::setDownloadEntirePlaylist,
                    onToggleSubfolder = stateHolder::setCreatePlaylistSubfolder,
                    onPlaylistRangeChange = stateHolder::onPlaylistRangeChanged,
                    onToggleWifiOnly = stateHolder::setDownloadOnlyOnWifi,
                    onShowProgressDetails = stateHolder::openProgressDetails,
                    onStartDownload = stateHolder::startUrlDownload,
                    onResume = stateHolder::resumeDownload,
                    onCancel = stateHolder::requestCancel,
                    modifier = Modifier.padding(innerPadding)
                )

                MainTab.LOCAL_CONVERTER -> LocalConverterScreen(
                    state = state,
                    onSelectFiles = stateHolder::selectLocalMediaFiles,
                    onClearFiles = stateHolder::clearLocalMediaFiles,
                    onSelectTargetFormat = stateHolder::selectLocalTargetFormat,
                    onSelectBitrate = stateHolder::selectLocalBitrate,
                    onBrowseOutputDir = stateHolder::browseOutputDirectory,
                    onOpenOutputDir = stateHolder::openOutputDirectory,
                    onStartConvert = stateHolder::startLocalConversion,
                    onCancel = stateHolder::requestCancel,
                    modifier = Modifier.padding(innerPadding)
                )
            }
        }

        if (state.showProgressDetails) {
            ProgressDetailsDialog(
                status = state.urlStatusMessage,
                progress = state.urlProgress,
                logs = state.urlDetailedLogs,
                onCopyLogs = stateHolder::copyDetailedLogs,
                onDismiss = stateHolder::dismissProgressDetails
            )
        }

        state.playlistPreview?.let { previewInfo ->
            PlaylistPreviewDialog(
                info = previewInfo,
                onDismiss = stateHolder::dismissPlaylistPreview
            )
        }

        state.errorDialogMessage?.let { errorMsg ->
            ErrorNoticeDialog(
                message = errorMsg,
                onDismiss = stateHolder::dismissErrorDialog
            )
        }
    }
}
