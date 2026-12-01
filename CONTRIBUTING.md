# Contributing to DSH Dot for Android

Thank you for helping improve **DSH Dot for Android**! Issues, security audits, bug fixes, and pull requests are all welcome (Chinese or English).

## Before You Start

- For significant features, protocol changes, or UI redesigns, please open an [Issue](https://github.com/oxmumu3/dot-android-mobile/issues) first so we can align on design and compatibility with the desktop bridge (`dsh-project-companion` / `dot-iphone-mcp`).
- Keep the app **100% Zero-GMS** (no hard dependency on Google Play Services, Firebase, or third-party analytics SDKs) so it works out of the box on domestic Android ROMs.
- Follow the Xuan/Night editorial design aesthetic (see [AGENTS.md](AGENTS.md)).

## Local Development & Testing

Requirements:
- **JDK 21**
- **Android SDK** (`compileSdk 36`, `minSdk 28`, `targetSdk 36`)

```bash
# Run unit tests, Android Lint, and build a debug APK
./gradlew testDebugUnitTest lintDebug assembleDebug

# Run release script unit tests (Node.js 20+)
node --test scripts/publish-apk-release.test.mjs
```

## Pull Request Checklist

1. `./gradlew testDebugUnitTest lintDebug assembleDebug` passes with zero errors.
2. Any new permissions or network endpoints are documented in [SECURITY.md](SECURITY.md) and [README.md](README.md).
3. Any newly added third-party library or asset has a license compatible with `AGPL-3.0` and is recorded in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and the in-app open-source notices dialog.
4. **Contributor License Agreement (CLA)**: By submitting a Pull Request to this repository, you confirm that you have read and agree to [CLA.md](CLA.md).

## Licensing & Brand Reminder

- Code in this repository is licensed under **GNU AGPL-3.0** ([LICENSE](LICENSE)).
- Brand names, launcher icons, and official release identities are reserved under [ASSETS.md](ASSETS.md).
- For commercial licensing inquiries (closed-source redistribution or enterprise OEM builds), please contact `TECHBOOKS LTD` via a GitHub issue on this repository.
