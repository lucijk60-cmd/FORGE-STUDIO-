# Contributing to Forge Studio

Thank you for contributing to Forge Studio!

## Development Requirements
- JDK 21 (Temurin recommended)
- Android SDK 36 (Compile SDK 36.1, Min SDK 24)
- Node.js 20+ (optional, for running `firestore.test.js` against the Firebase Firestore Emulator)

## Code Standards
1. **Language & UI**: Kotlin and Jetpack Compose with Material Design 3.
2. **Theming**: Always consume colors via `LocalStudioColors.current` or `MaterialTheme.colorScheme` so Light, Dark, and System themes render cleanly with zero hardcoded screen hex literals.
3. **Concurrency & State**: Use `StateFlow`, `collectAsStateWithLifecycle()`, `Dispatchers.IO` for disk/network work, and cancellation-safe coroutines (`rethrow CancellationException`, use `NonCancellable` only for cleanup).
4. **Security**:
   - Never commit `app/google-services.json`, `.env`, `*.jks`, or real API keys.
   - Validate all external HTTPS endpoints via `EncryptedKeyVault.validateExternalHttpsUrl`.
   - Maintain test coverage for any changes to routing, orchestration, workspace validation, or security controls.

## Pull Request Checklist
Before opening a pull request, ensure all checks pass locally:
```bash
./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --no-daemon
```
If modifying `firestore.rules`, also run:
```bash
FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js
```
