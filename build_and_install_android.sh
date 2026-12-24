#!/usr/bin/env bash
set -euo pipefail

# Build and install FTD v2 Android APK via Gradle + ADB
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

APP_ID="com.ftd.downloader.android"
MAIN_ACTIVITY="${APP_ID}/.MainActivity"
APK_PATH="androidApp/build/outputs/apk/debug/androidApp-debug.apk"
GRADLE_VERSION="8.11.1"

# 1. Verify Android SDK and local.properties
SDK_DIR=""
if [ -f "local.properties" ]; then
  RAW_SDK=$(grep -E '^\s*sdk\.dir\s*=' local.properties | cut -d= -f2- | tr -d '\r' | sed 's/\\:/:/g' | sed 's/\\\\/\//g' | xargs || true)
  if [ -n "$RAW_SDK" ] && [ -d "$RAW_SDK" ]; then
    SDK_DIR="$RAW_SDK"
  fi
fi

if [ -z "$SDK_DIR" ]; then
  for candidate in \
    "${ANDROID_HOME:-}" \
    "${ANDROID_SDK_ROOT:-}" \
    "$HOME/Library/Android/sdk" \
    "$HOME/Android/Sdk" \
    "/usr/local/share/android-sdk"; do
    if [ -n "$candidate" ] && [ -d "$candidate" ]; then
      SDK_DIR="$candidate"
      break
    fi
  done

  if [ -z "$SDK_DIR" ] || [ ! -d "$SDK_DIR" ]; then
    echo "Error: Android SDK not found. Set ANDROID_HOME or create local.properties with sdk.dir=..." >&2
    exit 1
  fi

  echo "sdk.dir=$SDK_DIR" > local.properties
  echo "Configured local.properties -> sdk.dir=$SDK_DIR"
fi

# 2. Verify ADB and select connected Android device
if ! command -v adb >/dev/null 2>&1; then
  for pt in \
    "${SDK_DIR}/platform-tools" \
    "${ANDROID_HOME:-}/platform-tools" \
    "${ANDROID_SDK_ROOT:-}/platform-tools" \
    "$HOME/Library/Android/sdk/platform-tools" \
    "$HOME/Android/Sdk/platform-tools" \
    "/usr/local/share/android-sdk/platform-tools"; do
    if [ -n "$pt" ] && [ -x "$pt/adb" ]; then
      export PATH="$pt:$PATH"
      break
    fi
  done
fi

if ! command -v adb >/dev/null 2>&1; then
  echo "Error: 'adb' not found in PATH or Android SDK platform-tools." >&2
  exit 1
fi

UNAUTHORIZED_COUNT=$(adb devices | awk 'NR>1 && $2=="unauthorized" {count++} END {print count+0}')
DEVICE_COUNT=$(adb devices | awk 'NR>1 && $2=="device" {count++} END {print count+0}')

if [ "$DEVICE_COUNT" -eq 0 ]; then
  if [ "$UNAUTHORIZED_COUNT" -gt 0 ]; then
    echo "Error: Android device connected but unauthorized." >&2
    echo "Please check your phone screen and allow USB debugging (check 'Always allow from this computer')." >&2
  else
    echo "Error: No authorized Android device/emulator detected." >&2
    echo "Connect your device with USB Debugging enabled and run 'adb devices' to verify." >&2
  fi
  exit 1
fi

# Target specific device (handles multi-device or emulator + physical setups cleanly)
TARGET_DEVICE="${ANDROID_SERIAL:-}"
if [ -z "$TARGET_DEVICE" ]; then
  TARGET_DEVICE=$(adb devices | awk 'NR>1 && $2=="device" {print $1; exit}')
fi

DEVICE_MODEL=$(adb -s "$TARGET_DEVICE" shell getprop ro.product.model 2>/dev/null | tr -d '\r\n' || echo "$TARGET_DEVICE")
DEVICE_SDK=$(adb -s "$TARGET_DEVICE" shell getprop ro.build.version.sdk 2>/dev/null | tr -d '\r\n' || echo "unknown")
echo "Targeting Android device: $TARGET_DEVICE ($DEVICE_MODEL, SDK $DEVICE_SDK)"

# Wake up device display if sleeping
adb -s "$TARGET_DEVICE" shell input keyevent KEYCODE_WAKEUP 2>/dev/null || true

# 3. Ensure a Gradle-compatible JDK (17-23); overrides JDK 24-27+ which breaks Gradle 8.x
java_major_version() {
  local java_bin="$1"
  local ver
  ver=$("$java_bin" -version 2>&1 | awk -F '"' '/version/ {print $2; exit}')
  echo "${ver%%.*}"
}

is_supported_jdk() {
  local java_bin="$1"
  [ -x "$java_bin" ] || return 1
  local major
  major=$(java_major_version "$java_bin" 2>/dev/null || echo 0)
  [ "$major" -ge 17 ] && [ "$major" -le 23 ]
}

SELECTED_JDK=""
if [ -n "${JAVA_HOME:-}" ] && is_supported_jdk "${JAVA_HOME}/bin/java"; then
  SELECTED_JDK="$JAVA_HOME"
else
  CURRENT_JAVA=$(command -v java || true)
  if [ -n "$CURRENT_JAVA" ] && is_supported_jdk "$CURRENT_JAVA"; then
    SELECTED_JDK="$(dirname "$(dirname "$CURRENT_JAVA")")"
  fi
fi

if [ -z "$SELECTED_JDK" ]; then
  for j_candidate in \
    "/Applications/Android Studio.app/Contents/jbr/Contents/Home" \
    "$HOME/Applications/Android Studio.app/Contents/jbr/Contents/Home" \
    /Library/Java/JavaVirtualMachines/temurin-21*.jdk/Contents/Home \
    /Library/Java/JavaVirtualMachines/temurin-17*.jdk/Contents/Home \
    /Library/Java/JavaVirtualMachines/zulu-21*.jdk/Contents/Home \
    /Library/Java/JavaVirtualMachines/zulu-17*.jdk/Contents/Home \
    /Library/Java/JavaVirtualMachines/jdk-21*.jdk/Contents/Home \
    /Library/Java/JavaVirtualMachines/jdk-17*.jdk/Contents/Home \
    "/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home" \
    "/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home" \
    "/usr/local/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home" \
    "/usr/local/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home" \
    "/opt/android-studio/jbr" \
    "/usr/local/android-studio/jbr"; do
    if [ -d "$j_candidate" ] && is_supported_jdk "${j_candidate}/bin/java"; then
      SELECTED_JDK="$j_candidate"
      break
    fi
  done
fi

if [ -z "$SELECTED_JDK" ] && command -v /usr/libexec/java_home >/dev/null 2>&1; then
  for v in 21 17; do
    MAC_JDK=$(/usr/libexec/java_home -v "$v" 2>/dev/null || true)
    if [ -n "$MAC_JDK" ] && is_supported_jdk "${MAC_JDK}/bin/java"; then
      SELECTED_JDK="$MAC_JDK"
      break
    fi
  done
fi

if [ -z "$SELECTED_JDK" ]; then
  CURRENT_JAVA_VER=$(java_major_version "$(command -v java || echo /usr/bin/java)" 2>/dev/null || echo unknown)
  echo "Error: Compatible JDK (17-23) not found (detected JDK $CURRENT_JAVA_VER)." >&2
  echo "Install JDK 17/21 (e.g. 'brew install openjdk@21') or Android Studio." >&2
  exit 1
fi

export JAVA_HOME="$SELECTED_JDK"
export PATH="${JAVA_HOME}/bin:${PATH}"
echo "Using JDK $(java_major_version "$JAVA_HOME/bin/java") at $JAVA_HOME"

# 4. Verify Platform SDK matches installed SDKs
if [ -f "gradle/libs.versions.toml" ] && [ -d "$SDK_DIR/platforms" ]; then
  COMPILE_SDK=$(grep -E '^\s*android-compileSdk\s*=' gradle/libs.versions.toml | awk -F '"' '{print $2}' | tr -d ' ' || true)
  if [ -n "$COMPILE_SDK" ] && [ ! -d "$SDK_DIR/platforms/android-$COMPILE_SDK" ]; then
    echo "Warning: Platform SDK 'android-$COMPILE_SDK' is not installed in $SDK_DIR/platforms."
    
    # Fallback to the highest installed standard platform SDK (e.g. 36 or 35)
    FALLBACK_SDK=$(find "$SDK_DIR/platforms" -maxdepth 1 -name "android-[0-9][0-9]" 2>/dev/null | sed -E 's/.*android-([0-9]+)/\1/' | sort -n | tail -n 1 || true)
    if [ -n "$FALLBACK_SDK" ] && [ -d "$SDK_DIR/platforms/android-$FALLBACK_SDK" ]; then
      echo "Auto-adjusting android-compileSdk and android-targetSdk from $COMPILE_SDK to installed platform $FALLBACK_SDK..."
      sed -i.bak -E 's/(android-compileSdk[[:space:]]*=[[:space:]]*")[^"]+(")/\1'"$FALLBACK_SDK"'\2/' gradle/libs.versions.toml && rm -f gradle/libs.versions.toml.bak
      sed -i.bak -E 's/(android-targetSdk[[:space:]]*=[[:space:]]*")[^"]+(")/\1'"$FALLBACK_SDK"'\2/' gradle/libs.versions.toml && rm -f gradle/libs.versions.toml.bak
    else
      # If no standard platform found, try sdkmanager non-interactively
      SDKMANAGER=""
      for sm_cand in \
        "$SDK_DIR/cmdline-tools/latest/bin/sdkmanager" \
        "$SDK_DIR/cmdline-tools/*/bin/sdkmanager" \
        "$SDK_DIR/tools/bin/sdkmanager"; do
        if [ -x "$sm_cand" ]; then
          SDKMANAGER="$sm_cand"
          break
        fi
      done
      if [ -n "$SDKMANAGER" ]; then
        echo "Attempting to install 'platforms;android-$COMPILE_SDK' non-interactively..."
        yes 2>/dev/null | "$SDKMANAGER" "platforms;android-$COMPILE_SDK" >/dev/null 2>&1 || true
      fi
    fi
  fi
fi

# 5. Resolve Gradle runner (./gradlew -> system gradle -> cached 8.11+ -> auto-download 8.11.1)
if [ ! -x "./gradlew" ]; then
  if command -v gradle >/dev/null 2>&1; then
    echo "Generating Gradle wrapper (${GRADLE_VERSION})..."
    gradle wrapper --gradle-version "$GRADLE_VERSION"
  else
    FOUND_GRADLE=""
    for g_bin in \
      "$HOME/.gradle/wrapper/dists"/gradle-8.11*/*/gradle-8.11*/bin/gradle \
      "$HOME/.gradle/wrapper/dists"/gradle-9.*/*/gradle-9.*/bin/gradle \
      "$HOME/.gradle/wrapper/dists"/gradle-8.*/*/gradle-8.*/bin/gradle \
      "/Applications/Android Studio.app/Contents/gradle"/gradle-*/bin/gradle \
      ".gradle-bootstrap/gradle-${GRADLE_VERSION}/bin/gradle"; do
      if [ -x "$g_bin" ]; then
        FOUND_GRADLE="$g_bin"
        break
      fi
    done

    if [ -z "$FOUND_GRADLE" ]; then
      echo "Downloading Gradle ${GRADLE_VERSION} (one-time bootstrap)..."
      mkdir -p .gradle-bootstrap
      curl -fsSL "https://services.gradle.org/distributions/gradle-${GRADLE_VERSION}-bin.zip" -o ".gradle-bootstrap/gradle.zip"
      unzip -q -o ".gradle-bootstrap/gradle.zip" -d .gradle-bootstrap
      rm -f ".gradle-bootstrap/gradle.zip"
      FOUND_GRADLE=".gradle-bootstrap/gradle-${GRADLE_VERSION}/bin/gradle"
    fi

    echo "Generating Gradle wrapper using $FOUND_GRADLE..."
    "$FOUND_GRADLE" wrapper --gradle-version "$GRADLE_VERSION"
  fi
  chmod +x ./gradlew
fi

# Ensure wrapper targets Gradle 8.11.1 even if an older gradlew existed
if [ -f "gradle/wrapper/gradle-wrapper.properties" ] && ! grep -q "gradle-${GRADLE_VERSION}-" "gradle/wrapper/gradle-wrapper.properties"; then
  ./gradlew wrapper --gradle-version "$GRADLE_VERSION"
fi

GRADLE_CMD="./gradlew"

# 6. Build Debug APK (pin org.gradle.java.home so Gradle daemon uses JDK 17-23)
echo "Building Android debug APK..."
"$GRADLE_CMD" :androidApp:assembleDebug -Dorg.gradle.java.home="$JAVA_HOME"

if [ ! -f "$APK_PATH" ]; then
  FOUND_APK=$(find androidApp/build/outputs/apk/debug -type f -name "*.apk" 2>/dev/null | head -n 1 || true)
  if [ -n "$FOUND_APK" ] && [ -f "$FOUND_APK" ]; then
    APK_PATH="$FOUND_APK"
  fi
fi

if [ ! -f "$APK_PATH" ]; then
  echo "Error: Expected APK not found at $APK_PATH" >&2
  exit 1
fi

# 7. Install via ADB and launch app
echo "Installing $APK_PATH on $TARGET_DEVICE..."
INSTALL_OUTPUT=$(adb -s "$TARGET_DEVICE" install -r -d -t "$APK_PATH" 2>&1 || true)
echo "$INSTALL_OUTPUT"

if echo "$INSTALL_OUTPUT" | grep -q "INSTALL_FAILED_UPDATE_INCOMPATIBLE"; then
  echo "Detected signature mismatch with existing installed version. Performing clean re-install..."
  adb -s "$TARGET_DEVICE" uninstall "$APP_ID" || true
  adb -s "$TARGET_DEVICE" install -r -d -t "$APK_PATH"
elif ! echo "$INSTALL_OUTPUT" | grep -q "Success"; then
  echo "Standard installation encountered issues. Retrying clean re-install..."
  adb -s "$TARGET_DEVICE" uninstall "$APP_ID" || true
  adb -s "$TARGET_DEVICE" install -r -d -t "$APK_PATH"
fi

echo "Launching $MAIN_ACTIVITY..."
adb -s "$TARGET_DEVICE" shell am start -S -n "$MAIN_ACTIVITY" -a android.intent.action.MAIN -c android.intent.category.LAUNCHER

echo "Done! FTD v2 successfully built, installed, and launched on $DEVICE_MODEL ($TARGET_DEVICE)."
