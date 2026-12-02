# Security & Privacy Policy

## Local-First Credentials & Data
- **Android**: API keys (`Engine 1`, `Engine 2`, `Engine 3`), OAuth Client IDs, and tokens stay local on-device in private app `SharedPreferences` and Room SQLite storage (`ScatterDatabase`).
- **macOS (`ScatterMasterMac`)**: Sensitive OAuth tokens and API keys are stored outside `UserDefaults` in owner-only (`0700` directory / `0600` file) files inside `~/Library/Application Support/ScatterMasterMac/.credentials/`.
- **Drive AppData Isolation**: When Google Sync is enabled, state is written only to your Google account's hidden `appDataFolder` (`scattermaster_sync_v1.json`) — never to shared Drive folders.
- **Repository Hygiene**: Never commit API keys, `local.properties`, `oauth.local.json`, `*.jks`, `*.keystore`, or `keystore.properties` files.

## Reporting Vulnerabilities
If you discover a security issue in ScatterMaster, please open a private security advisory on GitHub rather than posting credentials or exploit details in public issues.
