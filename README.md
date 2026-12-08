# Forge Studio

**Forge Studio** is an Android-native Multi-Model AI App & Web Builder built with Kotlin, Jetpack Compose, Cloud Firestore, Google Sign-In (`CredentialManager`), Firebase AI Logic + App Check, and a hardware-backed Android Keystore secret vault.

## Key Capabilities

- **Multi-Provider AI Gateway**: Built-in Gemini via Firebase AI Logic plus configurable integrations for Groq, OpenRouter, Google Gemini REST API, NVIDIA NIM, Cloudflare Workers AI, Cohere, and custom OpenAI-compatible HTTPS endpoints.
- **Intelligent Model Router**: Task-aware scoring (`PLANNING`, `ARCHITECTURE`, `CODING`, `UI_DESIGN`, `DEBUGGING`, `REVIEW`, `SUMMARIZATION`), `AUTO` vs `MANUAL` routing, `Retry-After` & exponential backoff, cooldown tracking, and multi-provider failover with structured project-memory handoffs.
- **Multi-Agent Orchestrator**: Dependency-ordered task execution graph with `FileLockManager` mutexes, concurrent independent tasks, cancellation-safe Firestore persistence, output validation, and automated repair passes.
- **Workspace Editor & Versioning**: Multi-file editor preserving unsaved edits across live syncs, copy-to-clipboard, revert, undo/redo history, line-by-line diff viewer, and workspace snapshots.
- **Isolated Live Preview Sandbox**: Sandboxed Android `WebView` with mobile/tablet/full viewports, strict path containment, SSRF & non-HTTPS blocking, progress tracking, and one-tap console error repair.
- **Export & Android Build Pipeline**: Sanitized source ZIP export/import, local Capacitor & Android Gradle wrapper scaffolding, optional remote HTTPS Gradle runner integration, and automated GitHub Actions APK builds.
- **Adaptive Light & Dark Studio Theme**: Material 3 `Light`, `Dark`, and `System` theme switcher persisted across sessions, with `NavigationBar` on phones and `NavigationRail` + dual-pane IDE layout on tablets.

## Project Structure

- `app/src/main/java/com/example/MainActivity.kt` — App entry point, App Check initialization, auth gating, and theme wiring
- `app/src/main/java/com/example/ai/gateway/` — Provider adapters (`FirebaseAiLogicAdapter`, `GeminiRestAdapter`, `OpenAiCompatibleAdapter`, `CohereAdapter`) & `ProviderConfigRepository`
- `app/src/main/java/com/example/ai/router/` — `IntelligentModelRouter` & `ProjectMemoryHandoffBuilder`
- `app/src/main/java/com/example/ai/agents/` — `MasterOrchestrator` & `FileLockManager`
- `app/src/main/java/com/example/security/` — `EncryptedKeyVault` (Android Keystore AES-256-GCM + SSRF validation) & `AppCheckInit`
- `app/src/main/java/com/example/data/` — Firestore repository, models, and diagnostic error handling
- `app/src/main/java/com/example/workspace/` — `LocalWorkspaceManager` (ZIP export/import, revisions, diffs, snapshots)
- `app/src/main/java/com/example/build/` — `AndroidBuildPipeline`
- `app/src/main/java/com/example/ui/` — Theme tokens (`Theme`, `Color`, `Type`, `ThemePreferences`) & Compose screens (`AuthScreen`, `StudioShellScreen`, `StudioPromptTab`, `WorkspaceFilesTab`, `PreviewSandboxTab`, `BuildExportTab`, `ProviderSettingsTab`)
- `.github/workflows/android-build.yml` — Automated CI/CD workflow for compilation, unit tests, Android Lint, and APK artifact builds

## Quick Start (Local Build)

1. Ensure JDK 21 and Android SDK (API 36) are installed.
2. Provide Firebase config at `app/google-services.json` (or copy `app/google-services.json.example` for offline/CI test builds).
3. Run tests and build the debug APK:
   ```bash
   ./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
   ```
   Output APK: `app/build/outputs/apk/debug/app-debug.apk`.

## Documentation

- [Deployment & CI/CD Guide](DEPLOYMENT.md)
- [Security Architecture & Threat Model](SECURITY.md)
- [Contributing Guidelines](CONTRIBUTING.md)
- [Security Summary & PoC Verification](walkthrough.md)
