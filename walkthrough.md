# Security Summary

Forge Studio underwent a security audit and hardening pass across secret storage, network/SSRF validation, WebView preview isolation, Firestore multi-tenancy rules, log privacy, and concurrent agent execution:

1. **On-Device Key Vault Integrity (`EncryptedKeyVault.kt` & Android Backup Rules)**
   - API keys for external AI providers and remote Gradle runner tokens are encrypted at rest with **Android Keystore AES-256-GCM** (`forge_studio_vault_aes_key`).
   - Hardened vault writes to use atomic temporary-file staging + rename (`provider_secrets.enc.tmp` -> `provider_secrets.enc`), explicit 12–16 byte GCM IV validation, explicit `AEADBadTagException` integrity handling, and a `clearAll()` revocation method.
   - Configured `android:allowBackup="false"` and explicitly excluded `vault/`, `workspaces/`, `exports/`, and `sharedpref` in both `backup_rules.xml` and `data_extraction_rules.xml`.

2. **SSRF & Endpoint Validation (`EncryptedKeyVault.kt`, `AndroidBuildPipeline.kt`, `ProviderConfigRepository.kt`)**
   - Enforced HTTPS-only validation (`validateExternalHttpsUrl`) for external provider endpoints and remote Gradle build runners.
   - Blocked embedded credentials (`user:pass@host`), `.localhost`/`.local`/`.internal` domains, IPv4 private/loopback/link-local/CGNAT ranges (`10/8`, `172.16/12`, `192.168/16`, `100.64/10`, `127/8`, `169.254/16`, `0/8`), and IPv6 loopback/ULA/link-local addresses (`::1`, `fc00::/7`, `fe80::/10`, bracketed notation).

3. **Isolated Preview Sandbox (`PreviewSandboxTab.kt`)**
   - Restricted WebView settings (`allowFileAccess = false`, `allowContentAccess = false`, `allowFileAccessFromFileURLs = false`, `allowUniversalAccessFromFileURLs = false`, `MIXED_CONTENT_NEVER_ALLOW`, `setSupportMultipleWindows(false)`, `javaScriptCanOpenWindowsAutomatically = false`, and Safe Browsing enabled).
   - Implemented `shouldOverrideUrlLoading` to block non-HTTPS schemes (`file://`, `content://`, `javascript:`, `intent://`) and private/internal hosts.
   - Hardened `shouldInterceptRequest` file path containment with a trailing `File.separator` on `sandboxDir.canonicalPath` so sibling directory names cannot bypass prefix checks, and added WebView teardown (`stopLoading()`, `clearHistory()`, `destroy()`) on `onRelease`.

4. **Secret Leak Prevention & PII Log Masking (`MasterOrchestrator.kt`, `AndroidBuildPipeline.kt`, `LocalWorkspaceManager.kt`, `FirestoreErrorHandler.kt`)**
   - Workspace validation and APK pre-flight packaging reject files matching Gemini (`AIzaSy...`), OpenAI/OpenRouter (`sk-...`), Groq (`gsk_...`), NVIDIA NIM (`nvapi-...`), or PEM private key signatures.
   - ZIP exports strip `.env*` files and redact any active secrets from files and build logs using `[REDACTED_SECRET]`.
   - `FirestoreErrorHandler` masks signed-in email addresses (`***@domain`) in release builds (`!BuildConfig.DEBUG`) while preserving Firestore diagnostic telemetry.

5. **Firebase Authentication & Zero-Trust Firestore Rules (`AuthScreen.kt`, `firestore.rules`, `firestore.test.js`)**
   - Enforced Google Sign-In via Jetpack Credential Manager and named Firestore database isolation (`/users/{userId}/projects/{projectId}/...`) with parent-existence checks, `createdAt` immutability, terminal task-state locking, and append-only build/audit logs.

---

## PoC Verification

All security and isolation controls were verified locally against real JVM, Robolectric, Android Lint, and Firebase Emulator targets:

| Verification Check | Target & Conditions | Command Executed | Verified Result |
| --- | --- | --- | --- |
| SSRF & Secret Masking Unit Tests | `StudioCoreUnitTest` (JVM): HTTPS enforcement, `user:pass@`, IPv4 loopback/private/CGNAT/metadata, IPv6 `[::1]`/`[fd...]`/`[fe80::1]`, secret masking & log redaction | `./gradlew :app:testDebugUnitTest --no-daemon` | **PASS** (4/4 tests in `StudioCoreUnitTest`) |
| Sandbox Export, Secret Scan & Router Failover | `ExampleRobolectricTest` (Robolectric SDK 36): `.env` stripping & secret redaction in ZIP export, validator secret leak & malformed JSON detection, 429 cooldown + failover handoff | `./gradlew :app:testDebugUnitTest --no-daemon` | **PASS** (5/5 tests in `ExampleRobolectricTest`, 10/10 total suite) |
| Firestore Zero-Trust Rules | `firestore.test.js` against Firebase Firestore Emulator (`127.0.0.1:8085`): unauthenticated denial, cross-user isolation, ghost-field/immutability rejection, terminal task lock | `FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js` | **PASS** (3/3 subtests passed) |
| Auth & Key Safety Scan | Static check on `app/src/main/` ensuring no anonymous auth, email/password auth, or hardcoded OAuth web client ID literals | `grep -rnE "signInAnonymously\|signInWithEmailAndPassword\|\.apps\.googleusercontent\.com" app/src/main/` | **PASS** (0 matches) |
| Android Lint & Debug APK Build | Static security/manifest/Compose checks + full debug APK packaging (`31 MB` APK generated) | `./gradlew :app:lintDebug :app:assembleDebug --no-daemon` | **PASS** (`0` errors, `app/build/outputs/apk/debug/app-debug.apk` built) |
