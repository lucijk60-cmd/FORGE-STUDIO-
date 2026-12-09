#!/usr/bin/env bash
set -euo pipefail

# ==============================================================================
# Forge Studio - Termux & Local One-Command APK Builder
# Supports Android Termux (aarch64/ARM64) and standard Linux hosts.
# Usage:
#   bash termux-build.sh           -> Builds Debug APK (ForgeStudio-debug.apk)
#   bash termux-build.sh release   -> Builds Signed Release APK (needs env vars)
# ==============================================================================

MODE="${1:-debug}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

echo "==> [Forge Studio] Starting build setup (mode=$MODE)"

IS_TERMUX=false
if [[ "${PREFIX:-}" == *"com.termux"* ]] || [[ -d "/data/data/com.termux/files/usr" ]]; then
  IS_TERMUX=true
fi

# 1. Install Termux prerequisites automatically when running inside Termux
if [ "$IS_TERMUX" = true ]; then
  echo "==> Detected Termux environment ($(uname -m))"
  if ! command -v java >/dev/null 2>&1 || ! command -v aapt2 >/dev/null 2>&1 || ! command -v unzip >/dev/null 2>&1 || ! command -v wget >/dev/null 2>&1; then
    echo "==> Installing Termux packages (openjdk-21, aapt2, wget, unzip)..."
    pkg update -y
    pkg install -y openjdk-21 aapt2 wget unzip
  fi

  if [ -z "${JAVA_HOME:-}" ] && [ -d "${PREFIX}/lib/jvm/java-21-openjdk" ]; then
    export JAVA_HOME="${PREFIX}/lib/jvm/java-21-openjdk"
    export PATH="$JAVA_HOME/bin:$PATH"
  fi
fi

# 2. Ensure Android SDK & command-line tools are available
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"

if [ ! -d "$ANDROID_HOME/platforms/android-36" ]; then
  echo "==> Android SDK platform-36 not found at $ANDROID_HOME; provisioning SDK tools..."
  mkdir -p "$ANDROID_HOME/cmdline-tools"
  CMDLINE_ZIP="$ANDROID_HOME/cmdline-tools.zip"
  if [ ! -x "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" ]; then
    wget -q --show-progress -O "$CMDLINE_ZIP" \
      "https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip"
    TMP_EXTRACT="$ANDROID_HOME/cmdline-tools/_tmp"
    rm -rf "$TMP_EXTRACT"
    unzip -q "$CMDLINE_ZIP" -d "$TMP_EXTRACT"
    rm -rf "$ANDROID_HOME/cmdline-tools/latest"
    mv "$TMP_EXTRACT/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
    rm -rf "$TMP_EXTRACT" "$CMDLINE_ZIP"
  fi

  SDKMANAGER="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
  yes | "$SDKMANAGER" --sdk_root="$ANDROID_HOME" --licenses >/dev/null 2>&1 || true
  "$SDKMANAGER" --sdk_root="$ANDROID_HOME" "platform-tools" "platforms;android-36" "build-tools;35.0.0"
fi

# 3. Restore debug.keystore so Firebase Google Sign-In SHA-1/SHA-256 matches
if [ ! -f debug.keystore ]; then
  if [ -f debug.keystore.base64 ]; then
    echo "==> Restoring debug.keystore from debug.keystore.base64..."
    base64 -d debug.keystore.base64 > debug.keystore
  else
    echo "WARN: debug.keystore and debug.keystore.base64 missing; generating local debug.keystore..."
    keytool -genkeypair -v -keystore debug.keystore \
      -storepass android -alias androiddebugkey -keypass android \
      -keyalg RSA -keysize 2048 -validity 10000 \
      -dname "CN=Android Debug,O=Android,C=US"
  fi
fi

# 4. Check Firebase google-services.json
if [ ! -f app/google-services.json ]; then
  if [ -f app/google-services.json.example ]; then
    echo "WARN: app/google-services.json missing! Falling back to example file (Google Sign-In needs real google-services.json)."
    cp app/google-services.json.example app/google-services.json
  else
    echo "ERROR: app/google-services.json is missing." >&2
    exit 1
  fi
fi

# 5. Prepare ARM64/Termux native AAPT2 override & memory flags
GRADLE_ARGS=("--no-daemon")
ARCH="$(uname -m)"
if [ "$IS_TERMUX" = true ] || [ "$ARCH" = "aarch64" ] || [ "$ARCH" = "arm64" ]; then
  AAPT2_BIN="$(command -v aapt2 || true)"
  if [ -z "$AAPT2_BIN" ]; then
    echo "ERROR: Native 'aapt2' is required on ARM64/Termux. Run: pkg install aapt2" >&2
    exit 1
  fi
  echo "==> Using native ARM64 aapt2 override: $AAPT2_BIN"
  GRADLE_ARGS+=("-Pandroid.aapt2FromMavenOverride=$AAPT2_BIN")
  # Cap Gradle memory on mobile devices to avoid OOM kills
  GRADLE_ARGS+=("-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8")
fi

chmod +x ./gradlew

# 6. Run Gradle build
if [ "$MODE" = "release" ]; then
  for req_var in KEYSTORE_PATH STORE_PASSWORD KEY_PASSWORD; do
    if [ -z "${!req_var:-}" ]; then
      echo "ERROR: Release mode requires $req_var exported in environment." >&2
      exit 1
    fi
  done
  echo "==> Building Signed Release APK..."
  ./gradlew :app:assembleRelease "${GRADLE_ARGS[@]}"
  OUT_APK="$(find app/build/outputs/apk/release -name '*.apk' | head -n 1)"
  DEST_NAME="ForgeStudio-release.apk"
else
  echo "==> Building Debug APK..."
  ./gradlew :app:assembleDebug "${GRADLE_ARGS[@]}"
  OUT_APK="app/build/outputs/apk/debug/app-debug.apk"
  DEST_NAME="ForgeStudio-debug.apk"
fi

if [ ! -f "$OUT_APK" ]; then
  echo "ERROR: Expected APK not found at $OUT_APK" >&2
  exit 1
fi

mkdir -p app/build/outputs/apk/exported
cp "$OUT_APK" "app/build/outputs/apk/exported/$DEST_NAME"
echo "==> Build succeeded: app/build/outputs/apk/exported/$DEST_NAME"

# Copy directly to Android Downloads folder if Termux storage permission was granted
if [ "$IS_TERMUX" = true ] && [ -d "$HOME/storage/downloads" ]; then
  cp "$OUT_APK" "$HOME/storage/downloads/$DEST_NAME"
  echo "==> Copied APK to Phone Downloads: ~/storage/downloads/$DEST_NAME"
elif [ "$IS_TERMUX" = true ]; then
  echo "TIP: Run 'termux-setup-storage' once to copy built APKs directly to your Downloads folder."
fi

echo "==> Signing Certificate Info:"
keytool -list -v -keystore debug.keystore -alias androiddebugkey -storepass android 2>/dev/null | grep -E "SHA1:|SHA256:" || true
