# Spendza release guide

For a Windows PC. No Android Studio needed. Spendza is package `com.spendza.app`, version 1.0.0.

## Already done
- Release builds are minified, not debuggable, target Android 16 (API 36) and have no internet permission.
- CI runs unit tests, lint, secret and dependency scans, emulator tests on Android 14, 16 and 17, upgrade tests on Android 14 and 16, and signs a
  test APK and AAB with a **throwaway** key (deleted in the same step, never uploaded).
- `scripts/setup-release.ps1` is tested on Windows PowerShell 5.1 with a fake GitHub CLI. It has **not** yet been run
  with your real GitHub login, and the Release workflow has not yet run with a real key.
- Privacy policy, store text, icon and feature graphic are in `docs/`.

## Have ready
- Your GitHub login (owner of this repository).
- A password manager, with a new password of at least 12 characters for the keystore.
- A USB drive or private cloud folder for the backup.
- If you already created a Spendza keystore: that file and its password. Do not create another.

## 1. Run the script
First make sure the security-hardening work has been merged into `main`: the script builds whatever `main` holds.

Open **PowerShell** (not as administrator) and paste:

```powershell
iwr https://raw.githubusercontent.com/Shyamsundar-007/Spendza/main/scripts/setup-release.ps1 -OutFile "$HOME\Downloads\setup-release.ps1"
powershell -NoProfile -ExecutionPolicy Bypass -File "$HOME\Downloads\setup-release.ps1"
```

Answer its questions:
1. If Java 17 or the GitHub CLI is missing, type `y` to install them.
2. Sign in to GitHub in the browser.
3. "Do you already have a keystore?" `N` the first time.
4. Type your new password twice (nothing shows while typing).
5. Give your backup folder (it must already exist).
6. Type `y` to build. It takes several minutes.

If you have an existing keystore, put it at `%USERPROFILE%\SpendzaSigning\spendza-release.jks` before starting.

## What the script does
- **Key:** saved to `%USERPROFILE%\SpendzaSigning\spendza-release.jks`, and copied to your backup folder.
- **GitHub secrets:** it sets `SPENDZA_KEYSTORE_BASE64`, `SPENDZA_KEYSTORE_PASSWORD`, `SPENDZA_KEY_ALIAS` (`spendza`) and
  `SPENDZA_KEY_PASSWORD`. You do not type them into GitHub. It records the certificate fingerprint in the variable
  `SPENDZA_CERT_SHA256`; a different key is refused from then on.
- **Output:** `Downloads\Spendza-signed-<number>\Spendza-release.apk` and `Spendza-release.aab`.
- **Privacy:** nothing is published. The build is uploaded to GitHub only in encrypted form, and then deleted.

## 2. Check the signatures
The script does this itself and stops if anything differs. To check again, in the output folder:

```powershell
keytool -printcert -jarfile .\Spendza-release.aab
```
The `SHA256` line must equal the "Cert SHA-256" the script printed. (If `keytool` is not found, open a new window.)
The APK was checked with Android's `apksigner` by both CI and the script.

## 3. Test the APK on your phone
A debug build cannot be updated by the signed build, so you must reinstall:
1. In the debug app: Settings > **Back up** (use a password). Also **Export to CSV**. Copy both files off the phone.
2. Check the backup file exists and is not empty. Never edit your original files.
3. Uninstall the debug app. **This deletes its data.**
4. Copy `Spendza-release.apk` to the phone, open it and allow installation.
5. Restore the backup. Compare the balance, number of transactions, budgets, subscriptions and loans.
6. Check: add, edit and delete an entry; CSV export; a new backup; App Lock on, switch apps and unlock; a reminder
   notification; restart the phone and open the app again.

## 4. Upload to Google Play
1. Create a Play Console account and finish identity verification. If Play asks for an organisation account for a
   Finance app, check its current rule before choosing; Spendza only records your own money.
2. Create the app: **Spendza**, App, Free.
3. **Before the first upload**, open App integrity > App signing and choose to **use your own app signing key**. Follow
   the console's PEPK instructions with `spendza-release.jks` (alias `spendza`). This lets Play installs and your own
   APK update each other. If Google generates the key instead, they cannot, and the choice is hard to undo.
4. Fill in App content: privacy policy URL
   `https://github.com/Shyamsundar-007/Spendza/blob/main/docs/privacy-policy.md`; Data safety: no data collected or
   shared; no ads; no login needed; Financial features: budgeting/expense tracking only; target audience 18+; content
   rating questionnaire. Answer what the forms actually ask.
5. Store listing: text from `docs/play/listing.md`, `icon-512.png`, `feature-graphic-1024x500.png`, **at least 2 phone
   screenshots with made-up figures**, and your contact email.
6. Testing > Closed testing: upload the **AAB**. A personal account created after 13 November 2023 needs at least 12
   testers opted in for 14 days in a row before you can apply for production access.

## Later updates
Keep the same keystore and password forever. Run the same script: it reuses the key. The version code rises with each
commit, so each build from newer code installs over the last one.

## Avoiding accidental publication
- The Release workflow has no publishing step.
- **Build Spendza** publishes a debug pre-release only if you tick **publish_debug** when running it. Leave it unticked.

## If something fails
- The script says `STOP` and why. Fix that and run it again; it reuses your key.
- Wrong keystore password or a `keytool` error: check the password manager. Do not create a new key.
- Build or test failure: send Claude the run link the script prints. Never send the keystore or password.
- If you delete GitHub secrets, run the script again with the same keystore.

## Never do this after the key exists
- Never create a new keystore or change the alias.
- Never delete or overwrite `spendza-release.jks` or its backups.
- Never delete the `SPENDZA_CERT_SHA256` variable to get a different key accepted.
- Never commit the keystore or password, or send them to anyone.
