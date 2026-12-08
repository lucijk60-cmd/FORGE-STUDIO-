# Security Policy & Architecture — Forge Studio

## Secret Storage & Cryptographic Isolation
- **On-Device Key Vault**: External AI provider API keys and remote build runner tokens are encrypted at rest using **Android Keystore AES-256-GCM** (`EncryptedKeyVault`).
- **Atomic Persistence & Integrity**: Vault updates write through a staging file and validate 12–16 byte GCM IVs plus authentication tags (`AEADBadTagException` handling).
- **Backup Exclusion**: `android:allowBackup="false"` and explicit exclusions in `backup_rules.xml` and `data_extraction_rules.xml` prevent encrypted vault files, workspaces, exports, and preferences from leaving the device via cloud backups or ADB transfers.
- **No Cloud Secret Persistence**: API keys are never written to Firestore, Crash/Build logs, or exported ZIP archives.

## Network & SSRF Protections
- External provider base URLs and remote Gradle runner URLs are validated by `EncryptedKeyVault.validateExternalHttpsUrl`:
  - Strictly enforces `https://` for external endpoints.
  - Rejects embedded URI credentials (`user:pass@host`).
  - Blocks loopback, link-local/cloud metadata (`169.254.169.254`), private IPv4 (`10/8`, `172.16/12`, `192.168/16`), CGNAT (`100.64/10`), `.local`/`.internal`/`.localhost` hostnames, and IPv6 local/ULA/link-local addresses (`::1`, `fc00::/7`, `fe80::/10`).

## Preview Sandbox Containment
- The embedded Android `WebView` sets `allowFileAccess = false`, `allowContentAccess = false`, `allowFileAccessFromFileURLs = false`, `allowUniversalAccessFromFileURLs = false`, `MIXED_CONTENT_NEVER_ALLOW`, `setSupportMultipleWindows(false)`, and `javaScriptCanOpenWindowsAutomatically = false`.
- Navigation and asset requests are filtered through `shouldOverrideUrlLoading` and `shouldInterceptRequest`, enforcing canonical directory boundary checks with trailing path separators and blocking private network access.

## Multi-Tenant Firestore Isolation
- Every document lives beneath `/users/{userId}/projects/{projectId}/...` scoped to `request.auth.uid == userId`.
- Rules enforce strict field allowlists, immutable `createdAt` and identity keys, parent-project existence verification, terminal task state locking, and append-only build/audit logs.

## Reporting a Vulnerability
Please open a private security advisory in the repository or remove any sensitive keys/tokens immediately via **Providers → Configure → Revoke Stored Key**.
