# Forge Studio — Architecture, Build & Deployment Guide

## 1. System Architecture
Forge Studio is an Android-native Multi-Model AI App & Web Builder built with Kotlin, Jetpack Compose, Cloud Firestore, Firebase Auth (Google Sign-In via Jetpack Credential Manager), and Firebase AI Logic + App Check.

- **Authentication & Multi-Tenancy**: Users authenticate via Google Sign-In (`GetSignInWithGoogleOption`). All projects, workspace files, DAG tasks, project memory documents, build logs, and audit logs are isolated per signed-in user under `/users/{userId}/projects/{projectId}/...` on the named Firestore database (`ai-studio-android-forgestu-fbe396eb-e5d5-45f0-b1d0-f650e59d0a83`) enforced by zero-trust `firestore.rules`.
- **On-Device Encrypted Vault**: Provider API keys and Remote Build Runner tokens are encrypted locally via **Android Keystore AES-256-GCM** (`EncryptedKeyVault`). Secrets never enter Firestore, logs, Android backups, or exported ZIP archives.
- **Multi-Provider Gateway & Intelligent Router**: `IntelligentModelRouter` scores ready providers per task (`PLANNING`, `ARCHITECTURE`, `CODING`, `UI_DESIGN`, `DEBUGGING`, `REVIEW`, `SUMMARIZATION`), honors `Retry-After` and exponential backoff, isolates degraded providers into cooldowns, and performs failover with structured project-memory handoffs.
- **Master Orchestrator**: Decomposes prompts into a dependency-aware DAG, acquires file locks via `FileLockManager`, executes independent tasks concurrently, validates outputs, and supports bounded Repair Agent passes.
- **Isolated Preview Sandbox**: Renders generated web workspaces inside a locked-down Android `WebView` with strict path containment, `MIXED_CONTENT_NEVER_ALLOW`, non-HTTPS navigation blocking, and SSRF filtering.

## 2. Google Sign-In & Firebase Console Checklist (`com.aistudio.forgestudio.mvwxqp`)
If selecting a Gmail account fails during Google Sign-In, verify these items in **Firebase Console**:
1. **Authentication → Sign-in method**: Ensure **Google** provider is **Enabled** and has a valid Support Email selected.
2. **Project Settings → Your apps → Android app (`com.aistudio.forgestudio.mvwxqp`)**:
   - Every signing key used to build the APK (local `debug.keystore`, GitHub Actions `debug.keystore.base64`, Release Upload Key, and Google Play App Signing Key) must have **BOTH its SHA-1 and SHA-256** registered under **SHA certificate fingerprints**.
   - You cannot derive SHA-1 from SHA-256; extract the exact pair from your keystore or APK:
     ```bash
     keytool -list -v -keystore <your-keystore>.jks -alias <your-alias>
     apksigner verify --print-certs <your-app>.apk
     ```
3. **Download Updated `google-services.json`**:
   - After adding any new SHA-1 / SHA-256 fingerprint, click **Download google-services.json** and replace `app/google-services.json` (and update your GitHub Actions `GOOGLE_SERVICES_JSON_BASE64` secret if building in CI).
   - Never leave placeholder values from `app/google-services.json.example` (`000000000000-...`) in a real build.

## 3. AI Provider Setup
1. **Built-in Gemini (Firebase AI Logic)**: Enabled automatically via Firebase App Check (no user API key required).
2. **External Providers**: Open **Providers** → **Configure** (or **Add**) → supply your HTTPS API key for Groq, OpenRouter, NVIDIA NIM, Cloudflare Workers AI, Cohere, Google Gemini REST, or an OpenAI-compatible gateway → tap **Test** to validate connectivity, latency, and discovered models.

## 4. Automated APK Builds (GitHub Actions CI/CD)
The repository ships `.github/workflows/android-build.yml`, which automatically runs on every push/PR to `main` or `master` (and manual `workflow_dispatch`):

1. Sets up JDK 21 (Temurin), Android SDK, Gradle caching, and `./gradlew`.
2. Restores `debug.keystore` from `debug.keystore.base64` (or generates an ephemeral CI debug keystore if absent — no release keystore needed for debug builds).
3. Loads `GOOGLE_SERVICES_JSON_BASE64` (or `app/google-services.json` if present; emits a CI warning if falling back to `app/google-services.json.example`).
4. Runs `:app:compileDebugKotlin`, `:app:testDebugUnitTest`, `:app:lintDebug`, and `:app:assembleDebug`.
5. Verifies the APK signing certificate (`apksigner verify --print-certs`) and prints **SHA-1 & SHA-256** to the GitHub Actions job summary plus `signing-cert-info.txt` in the **`ForgeStudio-debug-apk`** artifact.

### Optional Signed Release Builds in GitHub Actions
Configure the following repository secrets in GitHub Settings → Secrets and variables → Actions (using key alias `upload` matching `app/build.gradle.kts`), then trigger **Run workflow** with `build_release: true`:
- `ANDROID_KEYSTORE_BASE64`: Base64-encoded JKS upload keystore (`upload` alias)
- `ANDROID_KEYSTORE_PASSWORD`: Keystore password (`STORE_PASSWORD`)
- `ANDROID_KEY_PASSWORD`: `upload` key password (`KEY_PASSWORD`)
- `GOOGLE_SERVICES_JSON_BASE64`: Base64-encoded `app/google-services.json` downloaded after registering release & play signing SHA-1/SHA-256 fingerprints

## 5. Local Verification Commands
```bash
# Verify Gradle wrapper & versions
./gradlew --version

# Compile, run JVM + Robolectric tests, run Lint, and build Debug APK
./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --no-daemon

# Run Firestore security rules tests against local emulator
FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js
```
