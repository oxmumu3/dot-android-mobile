# DSH Dot Android (`dot-android-mobile`) Engineering Guidelines

Guidelines for contributors and coding agents working in this repository:

1. **Zero-GMS Hard Requirement**: Keep all QR scanning (`CameraX` + `ZXing Core`), LAN discovery (`NsdManager` + `WifiManager.MulticastLock`), background scheduling (`WorkManager`), and system capabilities (`CalendarContract`, `ContactsContract`, `AlarmClock`, SAF) 100% free of Google Play Services / Firebase hard dependencies so domestic Android ROMs work out of the box.
2. **Editorial Xuan/Night Visual Discipline**:
   - Use editorial regular serif (`dot_editorial_serif_regular.otf` / Noto Serif CJK SC) for greetings and card titles, paired with system sans-serif `tabular-nums` for metadata and times.
   - Never introduce `FontFamily.Monospace` in prose/chat UI or leak internal developer jargon into user-facing strings.
3. **Security & Privacy First**:
   - External write actions (calendar creation, combo execution, vault HTTP/MCP writes) must stay behind the explicit Sentinel confirmation gate.
   - Never log raw API keys, pairing tokens, or `DotSecretVault` secrets.
   - Keep `android:allowBackup="false"` and document any new permission or network endpoint in [SECURITY.md](SECURITY.md).
4. **Verification Before Opening a PR**:
   - Run `./gradlew testDebugUnitTest lintDebug assembleDebug` (JDK 21, `compileSdk 36`).
   - If modifying release scripts, also run `node --test scripts/publish-apk-release.test.mjs`.
5. **Licensing & Brand Boundaries**:
   - Source code is licensed under **GNU AGPL-3.0** ([LICENSE](LICENSE)).
   - Official brand names, icons, and release signing identities are reserved under [ASSETS.md](ASSETS.md).
   - Contributions require agreement to [CLA.md](CLA.md).
