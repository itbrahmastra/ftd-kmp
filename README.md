# FTD v2 — Kotlin Multiplatform & Compose Multiplatform

This project converts **FTD v2 (Media Downloader & Converter)** from Python (`customtkinter` + `yt-dlp` + `ffmpeg`) into a **Kotlin Multiplatform + Jetpack Compose Material 3** application targeting **Android** natively while sharing 100% of the UI, state management, URL/playlist parsing, and batch orchestration with **Apple iOS** via Compose Multiplatform.

## Architecture for Zero-Rewrite Apple Portability

| Layer | Location | Shared on Android & Apple? |
| :--- | :--- | :--- |
| Domain Models & Enums | `composeApp/src/commonMain/.../domain/model/MediaModels.kt` | Yes (100% shared Kotlin) |
| URL & Playlist Parser | `composeApp/src/commonMain/.../domain/util/UrlUtils.kt` | Yes (100% shared Kotlin) |
| State Holder / ViewModel | `composeApp/src/commonMain/.../state/FtdStateHolder.kt` | Yes (100% shared Coroutines + StateFlow) |
| Material 3 Compose UI | `composeApp/src/commonMain/.../ui/` | Yes (100% shared Jetpack Compose / Compose Multiplatform) |
| Platform Bridge Contract | `composeApp/src/commonMain/.../platform/PlatformBridge.kt` | Shared interface + `expect/actual` |
| Android Engine & SAF | `composeApp/src/androidMain/.../PlatformBridge.android.kt` | Android (`youtubedl-android` + `ffmpeg` + SAF) |
| Apple iOS Engine & Files | `composeApp/src/iosMain/.../PlatformBridge.ios.kt` | Apple iOS (`UIDocumentPicker`, `UIPasteboard`, `AVAssetExportSession` / FFmpegKit) |

## Building

### Android
You can use the automated build and install script, which resolves compatible JDK/SDK environments, builds the debug APK, and automatically installs & launches it on a connected device/emulator via ADB:
```bash
./build_and_install_android.sh
```

Alternatively, build directly via Gradle:
```bash
./gradlew :androidApp:assembleDebug
```
Or open `/ftd-kmp` in Android Studio Ladybug+ and run the `androidApp` configuration.

### Apple iOS
1. Build the shared `ComposeApp.framework` via Gradle (`./gradlew :composeApp:linkDebugFrameworkIosSimulatorArm64`).
2. Open `iosApp/iosApp.xcodeproj` in Xcode (add the `composeApp` framework build phase) and run on an iOS Simulator or iPhone.
3. No UI or business-logic rewrite is required—`ContentView.swift` hosts `MainViewControllerKt.MainViewController()` directly.
