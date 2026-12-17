# Spendza

A premium-feeling, fully offline expense tracker for Android, built with Kotlin and Jetpack Compose.

- **No internet permission.** The manifest declares only `USE_BIOMETRIC`. `allowBackup` is off.
- **All data stays on the device** in a Room database. Preferences live in DataStore.
- Package `com.spendza.app` · version 1.0.0 (versionCode 1) · minSdk 26

## Download

Debug APKs are built by GitHub Actions and attached to pre-releases named `debug-build-N`:
<https://github.com/Shyamsundar-007/Spendza/releases>

The debug APK is signed with the standard Android debug key. Enable "install unknown apps" for your browser or file manager, open the APK and install it. It is a debug build, not a Play Store release.

## Features

Implemented and compiled in CI:

- **Home** overview with count-up amounts and staggered entrances
- **Transactions**: search, type / category / date filters (including a custom range), swipe to delete with undo, sticky day headers
- **Add / edit / detail sheets** with validation feedback
- **Analytics**: range presets, category donut, income by type, 6-month bars, trend line, daily / weekly / monthly summaries (custom Canvas charts)
- **Budgets**: overall and per-category limits, warnings and a daily allowance. Budgets repeat every month.
- **Categories**: defaults plus custom ones. Deleting a custom category moves its transactions to a default category.
- **Recurring transactions**, generated idempotently (a unique `(recurringId, epochDay)` index prevents duplicates)
- **Settings**: theme (light / dark / system), currency (Indian lakh grouping for INR), app lock (biometric / device credential), CSV export (with a formula-injection guard), JSON backup and restore with validation and optional AES-256-GCM password protection (PBKDF2), flagged and removable sample data
- **Onboarding** (start fresh or with sample data) and a **lock screen** (`FLAG_SECURE` while locked)

## Architecture

- Single-module app, Compose UI, Material 3 with a custom design system (`ui/Theme`, `ui/Components`, charts, sheets)
- `data/`: Room entities and DAOs (`AppDatabase` v1, explicit `MIGRATIONS`, no destructive fallback), repository, money and stats logic, DataStore preferences
- `AppViewModel` exposes StateFlows and one-shot events (undo, backup / restore)
- Navigation Compose with animated transitions
- Amounts are stored as integers in minor units, never floats

Stack: AGP 8.6.1 · Kotlin 2.0.20 · KSP · Compose BOM 2024.09.03 · Room 2.6.1 · DataStore 1.1.1 · Navigation 2.8.2 · biometric 1.1.0

## Build

`gradlew` and the wrapper jar are not committed. Either:

1. Open the project in Android Studio (JDK 17), which syncs and builds it, or
2. With Gradle 8.9+ and JDK 17 installed, run `gradle wrapper` once and then `./gradlew testDebugUnitTest assembleDebug`.

The APK is written to `app/build/outputs/apk/debug/`.

## Release signing

No release keystore exists in this repo and none is generated. The release build type signs only if a local `keystore.properties` file is present (it is git-ignored). To make a signed release, create your own keystore and add `keystore.properties` at the project root with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`, then run `./gradlew assembleRelease`. Keep the keystore and its passwords safe, because a lost key cannot be recovered.

## Verification status

- CI (`.github/workflows/build.yml`) verifies the logo checksum, then runs `testDebugUnitTest` and `assembleDebug` on every push. The latest run passed.
- **Not verified on a device or emulator:** UI behaviour, animations, haptics, biometric prompt, swipe gestures, backup / restore flow end to end. The code is written for these, but they have not been exercised.
- Unit tests cover money formatting / parsing, stats, and the repository layer (Robolectric).
- Fonts are the system serif and sans (nothing bundled).

## Known limitations

- Only the debug APK is signed; there is no release keystore.
- Budgets are one monthly limit per category, not different limits per month.
- Backups are only as private as the file location you choose; use the password option for encryption.
