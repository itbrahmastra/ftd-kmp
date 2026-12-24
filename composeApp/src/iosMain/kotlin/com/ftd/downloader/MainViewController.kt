package com.ftd.downloader

import androidx.compose.ui.window.ComposeUIViewController
import com.ftd.downloader.platform.IosMediaEngineDelegate
import com.ftd.downloader.platform.IosPlatformBridge
import com.ftd.downloader.ui.FtdApp
import platform.UIKit.UIViewController

fun MainViewController(
    mediaEngineDelegate: IosMediaEngineDelegate? = null
): UIViewController {
    val bridge = IosPlatformBridge(mediaEngineDelegate)
    return ComposeUIViewController {
        FtdApp(bridge = bridge)
    }
}
