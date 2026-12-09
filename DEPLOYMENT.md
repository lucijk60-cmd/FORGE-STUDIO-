# Forge Studio — Architecture, API Keys, Termux & Deployment Guide

## 1. System Architecture
Forge Studio is an Android-native Multi-Model AI App & Web Builder built with Kotlin, Jetpack Compose (Earth Tones & Greens biophilic Material 3 theme with rounded Material symbols), Cloud Firestore, Firebase Auth (Google Sign-In via Jetpack Credential Manager), and Firebase AI Logic + App Check.

- **Authentication & Multi-Tenancy**: Users authenticate via Google Sign-In (`GetSignInWithGoogleOption`). All projects, workspace files, DAG tasks, project memory documents, build logs, and audit logs are isolated per signed-in user under `/users/{userId}/projects/{projectId}/...` on the named Firestore database (`ai-studio-android-forgestu-fbe396eb-e5d5-45f0-b1d0-f650e59d0a83`) enforced by zero-trust `firestore.rules`.
- **On-Device Encrypted Vault**: Provider API keys and Remote Build Runner tokens are encrypted locally via **Android Keystore AES-256-GCM** (`EncryptedKeyVault`). Secrets never enter Firestore, logs, Android backups, or exported ZIP archives.
- **Multi-Provider Gateway & Intelligent Router**: `IntelligentModelRouter` scores ready providers per task (`PLANNING`, `ARCHITECTURE`, `CODING`, `UI_DESIGN`, `DEBUGGING`, `REVIEW`, `SUMMARIZATION`), honors `Retry-After` and exponential backoff, isolates degraded providers into cooldowns, and performs failover with structured project-memory handoffs.
- **Master Orchestrator**: Decomposes prompts into a dependency-aware DAG, acquires file locks via `FileLockManager`, executes independent tasks concurrently, validates outputs, and supports bounded Repair Agent passes.
- **Isolated Preview Sandbox**: Renders generated web workspaces inside a locked-down Android `WebView` with strict path containment, `MIXED_CONTENT_NEVER_ALLOW`, non-HTTPS navigation blocking, and SSRF filtering.

## 2. Where API Keys Go (Important!)
1. **Built-in Gemini (`Firebase AI Logic`) — NO API Key Needed**:
   - Uses Firebase AI Logic + App Check automatically (`app/google-services.json`). Do NOT put a `GEMINI_API_KEY` in `.env` or source code.
2. **External AI Providers (`Groq`, `OpenRouter`, `NVIDIA NIM`, `Cloudflare Workers AI`, `Cohere`, `Google Gemini REST`, or Custom OpenAI-Compatible)**:
   - Open the app → sign in with Google → open the **Providers** tab → tap **Configure** on a provider (or **Add**) → paste your API key and tap **Save**, then **Test**.
   - Keys are stored locally inside **Android Keystore AES-256-GCM** (`EncryptedKeyVault`), never uploaded to Firestore or ZIP exports.
3. **Remote Gradle Build Runner Token (Optional)**:
   - Open the **Build** tab → enter your HTTPS Gradle Runner URL + Bearer Token → tap **Save Runner**.
4. **GitHub Actions Release Signing Secrets (CI Only)**:
   - Stored in **GitHub Repository → Settings → Secrets and variables → Actions** (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_PASSWORD`, `GOOGLE_SERVICES_JSON_BASE64`).

## 3. Easy One-Command Build on Android via Termux
This repository includes **`termux-build.sh`** pre-configured for **Termux (ARM64/aarch64)** so you can build an installable APK directly on your Android phone:

```bash
# 1. One-time storage permission (optional, copies APK directly to Phone Downloads)
termux-setup-storage

# 2. Install base tools & clone/enter project folder
pkg update -y && pkg install -y git openjdk-21 aapt2 wget unzip

# 3. Build Debug APK (automatically sets up Android SDK 36, ARM64 aapt2 override, and debug keystore)
bash termux-build.sh
```

- Output APK path: `app/build/outputs/apk/exported/ForgeStudio-debug.apk` (and automatically copied to `~/storage/downloads/ForgeStudio-debug.apk` if `termux-setup-storage` was granted).
- Because `termux-build.sh` restores the repository's `debug.keystore` from `debug.keystore.base64`, your Termux-built APK keeps the exact same SHA-1 / SHA-256 certificate registered in Firebase so Google Sign-In works immediately.

## 4. Google Sign-In & Firebase Console Checklist (`com.aistudio.forgestudio.mvwxqp`)
If selecting a Gmail account fails during Google Sign-In, verify these items in **Firebase Console**:
1. **Authentication → Sign-in method**: Ensure **Google** provider is **Enabled** and has a valid Support Email selected.
2. **Project Settings → Your apps → Android app (`com.aistudio.forgestudio.mvwxqp`)**:
   - Every signing key used to build the APK (`debug.keystore`, GitHub Actions, Release Upload Key, and Google Play App Signing Key) must have **BOTH its SHA-1 and SHA-256** registered under **SHA certificate fingerprints**.
3. **Updated `app/google-services.json`**: Both signing fingerprints (`75:6F:94:CC...` and `BC:E3:A9:DA...`) + Web Client ID are configured in `app/google-services.json`.

## 5. Automated APK Builds (GitHub Actions CI/CD)
`.github/workflows/android-build.yml` runs `:app:compileDebugKotlin`, `:app:testDebugUnitTest`, `:app:lintDebug`, and `:app:assembleDebug` on every push/PR, and uploads **`ForgeStudio-debug-apk`**.

## 6. Local Verification Commands
```bash
# Compile, run JVM + Robolectric tests, run Lint, and build Debug APK
./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --no-daemon

# Run Firestore security rules tests against local emulator
FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js
```
