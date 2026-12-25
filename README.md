# Spendza

A fully offline expense, subscription and EMI tracker for Android, built with Kotlin and Jetpack Compose. Indian Rupees only, with lakh and crore grouping.

- **No internet permission and no AI.** Everything, including Intelligence and the Assistant, is plain rule-based arithmetic running on the phone. The manifest declares only `USE_BIOMETRIC`, `POST_NOTIFICATIONS` and `RECEIVE_BOOT_COMPLETED`. `allowBackup` is off.
- **All data stays on the device** in a Room database (schema v2). Preferences live in DataStore.
- Package `com.spendza.app` · version 1.0.0 (versionCode set by CI) · minSdk 26

## Download

Debug APKs are built by GitHub Actions and attached to pre-releases named `debug-build-N`:
<https://github.com/Shyamsundar-007/Spendza/releases>

The debug APK is signed with the standard Android debug key. Enable "install unknown apps" for your browser or file manager, open the APK and install it. It is a debug build, not a Play Store release.

Privacy policy: [docs/privacy-policy.md](docs/privacy-policy.md). Play Console text and graphics: [docs/play](docs/play/listing.md).

## Features

Implemented, unit-tested and compiled in CI (see "Verification status" for what that does not cover):

- **Home**: balance, income and spending, remaining budget, safe daily limit, one insight, Subscriptions and EMI shortcuts, recent transactions. Settings is behind the gear icon.
- **Transactions**: search, type / category / date filters (including a custom range), swipe to delete with undo, sticky day headers, and a guard against double-tap duplicate saves
- **Analytics**: range presets, spending by category (stacked bar and horizontal bars, no donut), income by type, 6-month bars, trend line, summaries
- **Budgets**: overall and per-category limits, spent vs limit, remaining, warnings at the threshold chosen in Intelligence
- **Subscriptions** and **EMIs / loans**, kept in separate tables. Only loans count as debt. Marking a payment paid creates exactly one expense. Reducing-balance and flat interest, extra-payment scenarios and a debt-free estimate.
- **Reminders**: one daily 09:00 notification pass for items due tomorrow (and overdue ones). Rescheduled after reboot, app update, and time or timezone changes.
- **Intelligence** tab: financial health score (never called a credit score), safe daily limit, month-end forecast, budget warnings with a 70 / 80 / 90% threshold, unusual spending, detected subscriptions (add or dismiss), savings tips, category insights, weekly and monthly summaries and the debt-free estimate. Each card shows how its numbers were reached and says when there is not enough data.
- **Assistant**: a chat screen that answers a fixed set of questions about debt, EMIs, interest and money left, with suggestion chips, shown assumptions and follow-ups. It is keyword based, not AI, and says so when it cannot answer.
- **Categories**, **recurring transactions** (idempotent generation)
- **Settings**: theme, app lock (BiometricPrompt), CSV export (transactions, subscriptions and loans, with a formula-injection guard), JSON backup (v2) and restore with validation and optional AES-256-GCM password protection (PBKDF2). Version 1 backups still restore.
- **Onboarding** and a **lock screen** (`FLAG_SECURE` while locked)

## Architecture

- Single-module app, Compose UI, Material 3 with a custom design system (`ui/Theme`, `ui/Components`, charts, sheets). Palette: forest green, cream and a dark variant.
- `data/`: Room entities and DAOs (`AppDatabase` v2, explicit `MIGRATIONS`, no destructive fallback), repositories, money, schedule, loan and debt-planner math, `Intelligence`, `Assistant`, backup codec, DataStore preferences
- `AppViewModel` exposes StateFlows and one-shot events. Intelligence is computed off the main thread.
- Navigation Compose with animated transitions. Tabs: Home, Transactions, Analytics, Budgets, Intelligence.
- Amounts are stored as integers in minor units, never floats

Stack: AGP 8.6.1 · Kotlin 2.0.20 · KSP · Compose BOM 2024.09.03 · Room 2.6.1 · DataStore 1.1.1 · Navigation 2.8.2 · biometric 1.1.0

## Build

The Gradle wrapper is committed (Gradle 8.9, distribution checksum pinned, validated in CI). With JDK 17:

```
./gradlew testDebugUnitTest assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`.

## Release signing

Signed releases are built by the manual **Release** workflow, with a keystore that only you hold. No keystore or password is ever stored in this repository.

On Windows, `scripts/setup-release.ps1` automates all of this (keystore, backup, secrets, a build-only signed APK and AAB, and verification; it publishes nothing) and prompts only for passwords and the GitHub login. The manual steps are:

**One-time setup**

1. Install a JDK (17 or newer), or use the `keytool` that ships with Android Studio.
2. Create your keystore. Answer the prompts, and when asked for the key password just press Enter so it equals the keystore password:
   `keytool -genkeypair -v -keystore spendza-release.jks -alias spendza -keyalg RSA -keysize 4096 -validity 10000`
3. Back up `spendza-release.jks` and its password in two separate safe places. If you lose either, you can never publish an update that installs over your existing app.
4. Base64-encode the keystore on one line: Linux `base64 -w0 spendza-release.jks`, macOS `base64 -i spendza-release.jks | tr -d '\n'`, Windows PowerShell `[Convert]::ToBase64String([IO.File]::ReadAllBytes("spendza-release.jks"))`.
5. In GitHub open Settings > Secrets and variables > Actions > New repository secret and add four secrets: `SPENDZA_KEYSTORE_BASE64` (the output of step 4), `SPENDZA_KEYSTORE_PASSWORD`, `SPENDZA_KEY_ALIAS` (`spendza`), `SPENDZA_KEY_PASSWORD` (the same as the keystore password).

**Publishing a release**

Make sure the latest commit has a green *Emulator tests* run, then open Actions > Release > Run workflow. It checks the secrets and keystore, runs the unit tests, builds the minified release, verifies the package id, version, permissions and that the signature matches your key, and uploads the signed APK and AAB as a one-day build artifact. It creates a public GitHub Release only if you tick **publish**. The repository is public, so signed-in GitHub users can download the artifact until it is deleted.

**Updating safely**

The `versionCode` is the number of commits in the repository, so every new release is higher than the last and installs over it with your data intact, as long as it is signed with the same key. Never change the alias or create a new key. Debug builds use a different key: to move from a debug build to a signed release, export a backup, uninstall the debug app, install the release, then restore.

You can also build locally with environment variables `SPENDZA_KEYSTORE_FILE`, `SPENDZA_KEYSTORE_PASSWORD`, `SPENDZA_KEY_ALIAS`, `SPENDZA_KEY_PASSWORD` (or a git-ignored `keystore.properties` with `storeFile`, `storePassword`, `keyAlias`, `keyPassword`) and `SPENDZA_VERSION_CODE`.

## Verification status

- **CI unit and Robolectric tests** (every push to main): money, schedule and date boundaries, loan math and debt planner, repository and payments, migration, reminder logic, Intelligence (including a 30,000-transaction history), Assistant, backup and encryption, restore idempotence, invalid input and the app-lock policy. The CI also checks the package id, that there is no INTERNET permission, that the release is not debuggable, and the APK build.
- **Emulator tests** (every push, Android 14 and 16 x86_64 emulators on GitHub Actions, `.github/workflows/emulator.yml`): every tab and Settings, seeded data on the Subscriptions, EMI and Transactions screens, Add Expense form validation and save, Intelligence and Assistant, the system notification-permission dialog, notifications posted once and not repeated, backup, restore and CSV through real files (including a wrong password), duplicate-save protection, data persisting after the process is killed, the daily alarm being registered and re-registered after a reboot, the app-lock fallback and secure-window flag, and a smoke run of the minified release build.
- **Never tested on a physical device:** real biometrics, the on-screen keyboard, the Android file-picker screens, a real 09:00 notification, battery-saver and manufacturer background limits, and other screen sizes. Emulator results are not a substitute for these.

## Known limitations

- Reminders use one inexact daily alarm at 09:00, not minute-exact scheduling. They can be late in deep Doze or if the phone is off, and a missed day is caught up on the next run.
- Extra-payment scenarios apply only to monthly-frequency loans.
- The Assistant answers only its fixed topics.
- Budgets are one monthly limit per category, not different limits per month.
- There is no permanent release keystore yet: see [RELEASE_GUIDE.md](RELEASE_GUIDE.md).
- The original logo PNG is not in the repo, only compact WebP versions. The launcher icon background is transparent, so some launchers draw their own backdrop.
- Backups are only as private as the file location you choose; use the password option for encryption.
- Fonts are the system serif and sans (nothing bundled).
