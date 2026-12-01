# Security & Privacy Architecture

**DSH Dot for Android** is built as a **local-first, Zero-GMS, zero-telemetry** mobile companion. There is **no central backend server**, **no third-party analytics/ad SDK**, and **no cloud logging** of your chats, contacts, calendars, or credentials.

## 1. Reporting a Vulnerability

If you discover a security vulnerability (for example, credential leakage, SSRF bypass in `DotSecretVault`, or pairing/auth flaws), please **do not** disclose exploit details or secrets in a public issue.

- Open a **GitHub Security Advisory** (`Security` → `Advisories` → `Report a vulnerability`) on `oxmumu3/dot-android-mobile`.
- We aim to acknowledge reports within 48 hours and publish a verified fix promptly.

## 2. Official APK Signature Verification

All official release APKs distributed via GitHub Releases are signed with the same `TECHBOOKS LTD` release certificate:

- **Signer #1 SHA-256**: `ae67d8797124c01c437822a2c7918701ce1019f98c80ed337bd25bbcc40e448f`

You can verify any downloaded APK locally using Android `apksigner`:

```bash
apksigner verify --print-certs DSH-Dot-android.apk
```

## 3. Complete Android Permission Audit Map

Every permission declared in [`AndroidManifest.xml`](app/src/main/AndroidManifest.xml) maps directly to an explicit user-facing feature. You can audit every call site in this repository:

| Permission | Purpose | Exact Source Files |
| :--- | :--- | :--- |
| `INTERNET` / `ACCESS_NETWORK_STATE` / `ACCESS_WIFI_STATE` | Connect to your own desktop bridge (LAN `http://` or your personal HTTPS/Tailscale endpoint), optional encrypted `ntfy.sh` PIN bootstrap beacon, or your own user-configured standalone HTTPS model endpoint & personal service presets | [`DotApiClient.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/core/DotApiClient.kt), [`DotStandaloneEngine.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/core/DotStandaloneEngine.kt), [`DotSecretVault.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/core/DotSecretVault.kt) |
| `CHANGE_WIFI_MULTICAST_STATE` | Acquire `WifiManager.MulticastLock` during pairing/LAN discovery so Android NSD (`_dotmobile._tcp.`) can discover your desktop on the same Wi-Fi (especially on domestic Android ROMs) | [`DotNsdDiscovery.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/system/DotNsdDiscovery.kt) |
| `READ_CALENDAR` / `WRITE_CALENDAR` | Sync upcoming schedule cards into the Today view and create calendar events **only after explicit user confirmation (Sentinel card)** | [`AndroidCalendarSyncManager.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/system/AndroidCalendarSyncManager.kt), [`DeviceConnectorHub.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/system/DeviceConnectorHub.kt) |
| `READ_CONTACTS` | On-demand contact lookup when your Agent needs a phone/email address (read-only, never bulk-uploaded) | [`DeviceConnectorHub.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/system/DeviceConnectorHub.kt) |
| `com.android.alarm.permission.SET_ALARM` | Set system alarms and timers via Android `AlarmClock` intents | [`DeviceConnectorHub.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/system/DeviceConnectorHub.kt) |
| `CAMERA` (`required="false"`) | Scan pairing QR codes on your computer screen and capture photos/document scans when you initiate them | [`QRScannerSheet.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/ui/QRScannerSheet.kt), [`DotLocalPdfFactory.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/core/DotLocalPdfFactory.kt) |
| `RECORD_AUDIO` | Voice input / dictation when you tap the mic button | [`MuseChatDrawerSheet.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/ui/MuseChatDrawerSheet.kt) |
| `POST_NOTIFICATIONS` / `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC` | Keep live SSE streaming / approval cards alive in the foreground notification when you opt into Live Guard or during long standalone responses | [`DotLiveGuardService.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/system/DotLiveGuardService.kt), [`DotNotificationHelper.kt`](app/src/main/kotlin/ai/finvo/dot/mobile/system/DotNotificationHelper.kt) |

## 4. Credential & Write-Action Safeguards

- **Sentinel Confirmation Gate**: Destructive or external write actions (creating calendar events, multi-step combo plans, external API/MCP write calls) require an explicit in-app confirmation card outside the model loop.
- **Zero-Exposure Personal Vault (`DotSecretVault.kt`)**: User-stored personal service tokens (Slack, flomo, GitHub, Notion, TickTick/Dida365, Linear, Feishu, etc.) are encrypted on-device; only non-secret summaries enter model context; outbound calls enforce strict `https://`, SSRF private-IP blocking, exact domain allowlists, no cross-domain redirects, and raw/URL/Base64 token redaction on responses.
- **Zero Cloud Backup**: `android:allowBackup="false"` is set in `AndroidManifest.xml` so pairing tokens and local credentials are never auto-backed-up to third-party cloud storage.
- **Cleartext Traffic Scope**: `usesCleartextTraffic="true"` is enabled strictly for local LAN `http://192.168.x.x:58471` pairing with your own desktop bridge; standalone LLM endpoints and personal vault API calls enforce `https://` in code.
