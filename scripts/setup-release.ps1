<#
.SYNOPSIS
  One-shot Spendza signed-release setup for Windows (PowerShell 5.1 or newer).

.DESCRIPTION
  1. Checks for keytool (JDK) and the GitHub CLI, and that gh is logged in with admin access to the repository.
  2. Creates your permanent release keystore, or reuses an existing one. It never creates a second key.
  3. Makes you copy the keystore to a second location and verifies the copy.
  4. Stores the four GitHub Actions secrets without ever printing them.
  5. Waits for the emulator tests on the exact commit, then asks before building.
  6. Runs the Release workflow in build-only mode (nothing is published).
  7. Downloads the signed APK and AAB, verifies them and deletes the temporary copy on GitHub.

  Nothing is published: no GitHub Release is created and nothing is sent to Google Play.
  Because the repository is public, a signed-in GitHub user could download the temporary build
  files during the few minutes before this script deletes them.

  Passwords are typed into hidden prompts. Nothing secret is printed or logged, and the only secret file written to
  disk is the keystore itself, which is refused if it would end up inside a git repository.

  Run:  powershell -NoProfile -ExecutionPolicy Bypass -File .\setup-release.ps1
#>
[CmdletBinding()]
param(
    [string]$Repo = 'Shyamsundar-007/Spendza',
    [string]$KeystoreDir = (Join-Path $env:USERPROFILE 'SpendzaSigning'),
    [string]$Alias = 'spendza'
)

$ErrorActionPreference = 'Stop'

function Say([string]$m)  { Write-Host ''; Write-Host "== $m" -ForegroundColor Cyan }
function Ok([string]$m)   { Write-Host "OK    $m" -ForegroundColor Green }
function Warn([string]$m) { Write-Host "NOTE  $m" -ForegroundColor Yellow }
function Fail([string]$m) { Write-Host "STOP  $m" -ForegroundColor Red; exit 1 }
function Need([string]$m) { Write-Host ''; Write-Host ">>> YOUR TURN: $m" -ForegroundColor Yellow }

# Native tools write progress to stderr; do not let that abort the script. Always check $LASTEXITCODE instead.
function Run([scriptblock]$Block) {
    $old = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try { & $Block } finally { $ErrorActionPreference = $old }
}

function ConvertTo-Plain([System.Security.SecureString]$s) {
    $b = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($s)
    try { return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($b) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($b) }
}

function Find-Keytool {
    $c = Get-Command keytool -ErrorAction SilentlyContinue
    if ($c) { return $c.Source }
    $roots = @($env:JAVA_HOME,
        "$env:ProgramFiles\Eclipse Adoptium\*", "$env:ProgramFiles\Java\*", "$env:ProgramFiles\Microsoft\jdk*",
        "$env:ProgramFiles\Android\Android Studio\jbr", "$env:LOCALAPPDATA\Programs\Android Studio\jbr") | Where-Object { $_ }
    foreach ($r in $roots) {
        foreach ($d in @(Get-Item -Path $r -ErrorAction SilentlyContinue)) {
            $k = Join-Path $d.FullName 'bin\keytool.exe'
            if (Test-Path $k) { return $k }
        }
    }
    return $null
}

function Find-Gh {
    $c = Get-Command gh -ErrorAction SilentlyContinue
    if ($c) { return $c.Source }
    $p = Join-Path $env:ProgramFiles 'GitHub CLI\gh.exe'
    if (Test-Path $p) { return $p }
    return $null
}

function Find-SdkTool([string[]]$Names) {
    $roots = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk") | Where-Object { $_ -and (Test-Path $_) }
    foreach ($r in $roots) {
        $bt = Join-Path $r 'build-tools'
        if (-not (Test-Path $bt)) { continue }
        $dirs = Get-ChildItem $bt -Directory | Sort-Object { try { [version]$_.Name } catch { [version]'0.0' } } -Descending
        foreach ($d in $dirs) { foreach ($n in $Names) { $p = Join-Path $d.FullName $n; if (Test-Path $p) { return $p } } }
    }
    return $null
}

function Inside-GitRepo([string]$Path) {
    $item = Get-Item -LiteralPath $Path -Force
    if ($item.PSIsContainer) { $d = $item.FullName } else { $d = $item.DirectoryName }
    while ($d) {
        if (Test-Path (Join-Path $d '.git')) { return $true }
        $parent = Split-Path -Parent $d
        if ($parent -eq $d) { break }
        $d = $parent
    }
    return $false
}

# Writes a secret to GitHub through stdin, with no trailing newline and nothing on the command line or screen.
function Set-GhSecret([string]$Name, [string]$Value) {
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $script:Gh
    $psi.Arguments = "secret set $Name --repo $Repo"
    $psi.UseShellExecute = $false
    $psi.RedirectStandardInput = $true
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $p = [System.Diagnostics.Process]::Start($psi)
    $p.StandardInput.Write($Value)
    $p.StandardInput.Close()
    $p.WaitForExit()
    if ($p.ExitCode -ne 0) { Fail "Could not set secret $Name. $($p.StandardError.ReadToEnd())" }
    Ok "secret $Name set"
}

function Get-CertFingerprint([string]$Ks, [string]$KeyAlias) {
    $out = Run { & $script:Keytool -list -v -keystore $Ks -storepass:env SPENDZA_KS_PASS -alias $KeyAlias 2>&1 } | Out-String
    if ($LASTEXITCODE -ne 0) { return $null }
    $m = [regex]::Match($out, 'SHA256:\s*([0-9A-Fa-f:]+)')
    if ($m.Success) { return $m.Groups[1].Value }
    return $null
}

try {
    # ---------------------------------------------------------------- 1. tools
    Say '1/7  Checking your tools'
    $script:Keytool = Find-Keytool
    $script:Gh = Find-Gh
    if (-not $script:Keytool -or -not $script:Gh) {
        $winget = Get-Command winget -ErrorAction SilentlyContinue
        if (-not $script:Keytool) { Warn 'JDK (keytool) not found.' }
        if (-not $script:Gh) { Warn 'GitHub CLI (gh) not found.' }
        if ($winget) {
            $a = Read-Host 'Install the missing tools with winget now? (y/N)'
            if ($a -match '^(y|yes)$') {
                if (-not $script:Keytool) { & winget install -e --id EclipseAdoptium.Temurin.17.JDK --accept-package-agreements --accept-source-agreements }
                if (-not $script:Gh) { & winget install -e --id GitHub.cli --accept-package-agreements --accept-source-agreements }
                $script:Keytool = Find-Keytool
                $script:Gh = Find-Gh
            }
        }
    }
    if (-not $script:Keytool) { Fail 'keytool not found. Install a JDK 17 (winget install -e --id EclipseAdoptium.Temurin.17.JDK), open a NEW PowerShell window and run this script again.' }
    if (-not $script:Gh) { Fail 'GitHub CLI not found. Install it (winget install -e --id GitHub.cli), open a NEW PowerShell window and run this script again.' }
    Ok "keytool: $script:Keytool"
    Ok ("gh: " + ((Run { & $script:Gh --version 2>&1 } | Select-Object -First 1) | Out-String).Trim())
    if (-not $env:JAVA_HOME) { $env:JAVA_HOME = Split-Path -Parent (Split-Path -Parent $script:Keytool) }

    $null = Run { & $script:Gh auth status 2>&1 }
    if ($LASTEXITCODE -ne 0) {
        Need 'GitHub login. The next prompt opens your browser: sign in as the repository owner and approve. Then come back here.'
        & $script:Gh auth login --hostname github.com --git-protocol https --web
        $null = Run { & $script:Gh auth status 2>&1 }
        if ($LASTEXITCODE -ne 0) { Fail 'GitHub login did not complete. Run the script again.' }
    }
    Ok 'gh is logged in'
    $perm = (Run { & $script:Gh repo view $Repo --json viewerPermission --jq .viewerPermission 2>&1 } | Out-String).Trim()
    if ($perm -ne 'ADMIN') { Fail "Your GitHub account needs ADMIN access to $Repo to store secrets (it has: $perm)." }
    Ok "admin access to $Repo"

    # ---------------------------------------------------------------- 2. keystore
    Say '2/7  Permanent release keystore'
    $ks = Join-Path $KeystoreDir 'spendza-release.jks'
    $existing = $null
    if (Test-Path $ks) {
        $existing = $ks
        Ok "Found your existing keystore: $ks. It will be reused, no new key is created."
    } else {
        $ans = Read-Host 'Do you already have a Spendza release keystore somewhere else? (y/N)'
        if ($ans -match '^(y|yes)$') {
            $p = (Read-Host 'Full path to that keystore file').Trim('"')
            if (-not (Test-Path $p)) { Fail "File not found: $p" }
            $existing = $p
            $ks = $p
            $a = Read-Host "Key alias inside it (Enter for '$Alias')"
            if ($a) { $Alias = $a }
        }
    }
    if (-not $existing) {
        # Never create a second key: if signing secrets already exist, the original keystore is needed.
        $have = Run { & $script:Gh secret list --repo $Repo 2>&1 } | Out-String
        if ($LASTEXITCODE -ne 0) { Fail 'Could not read the repository secrets, so it is not safe to create a key.' }
        if ($have -match 'SPENDZA_KEYSTORE_BASE64') { Fail "A signing key is already stored on GitHub. Restore your backup of spendza-release.jks to $KeystoreDir and run this again. No new key was created." }
        New-Item -ItemType Directory -Force -Path $KeystoreDir | Out-Null
    }
    if (Inside-GitRepo $(if (Test-Path $ks) { $ks } else { Join-Path $KeystoreDir '.' })) { Fail 'The keystore location is inside a git repository. Choose a folder outside any repo.' }

    if ($existing) {
        Need 'Type the password of that keystore (hidden).'
        $pw = ConvertTo-Plain (Read-Host 'Keystore password' -AsSecureString)
        $keyPw = $pw
        $kp = Read-Host 'Key password (hidden; just press Enter if it is the same)' -AsSecureString
        $kpPlain = ConvertTo-Plain $kp
        if ($kpPlain) { $keyPw = $kpPlain }
        $env:SPENDZA_KS_PASS = $pw
        $fp = Get-CertFingerprint $ks $Alias
        if (-not $fp) { Fail 'Could not open the keystore with that password and alias.' }
        Ok 'Existing keystore opened successfully'
    } else {
        Need 'Choose a strong keystore password (hidden, at least 12 characters). You will need it for every future update. Store it in a password manager.'
        while ($true) {
            $a1 = ConvertTo-Plain (Read-Host 'Choose keystore password' -AsSecureString)
            $a2 = ConvertTo-Plain (Read-Host 'Type it again' -AsSecureString)
            if ($a1 -ne $a2) { Warn 'The two entries differ. Try again.'; continue }
            if ($a1.Length -lt 12) { Warn 'Too short. Use at least 12 characters.'; continue }
            $pw = $a1
            break
        }
        $keyPw = $pw
        $env:SPENDZA_KS_PASS = $pw
        Run { & $script:Keytool -genkeypair -keystore $ks -alias $Alias -keyalg RSA -keysize 4096 -validity 10000 -storetype PKCS12 `
                -storepass:env SPENDZA_KS_PASS -keypass:env SPENDZA_KS_PASS -dname 'CN=Spendza, O=Personal, C=IN' } | Out-Null
        if ($LASTEXITCODE -ne 0 -or -not (Test-Path $ks)) { Fail 'keytool could not create the keystore.' }
        $fp = Get-CertFingerprint $ks $Alias
        if (-not $fp) { Fail 'The new keystore could not be opened again. Nothing was uploaded.' }
        Ok "Created permanent keystore: $ks"
    }
    Write-Host "Signing certificate SHA-256: $fp"

    # ---------------------------------------------------------------- 3. backup
    Say '3/7  Backing up the keystore'
    Need 'Give a SECOND location for the keystore backup, on a different disk or a private cloud folder (USB drive, private OneDrive folder...). Do NOT store the password there: keep the password in a password manager.'
    while ($true) {
        $b = (Read-Host 'Backup folder path').Trim('"')
        if (-not (Test-Path $b -PathType Container)) { Warn 'That folder does not exist.'; continue }
        if ((Resolve-Path $b).Path.TrimEnd('\') -ieq (Split-Path -Parent (Resolve-Path $ks).Path).TrimEnd('\')) { Warn 'It must be a different folder.'; continue }
        break
    }
    $copy = Join-Path $b (Split-Path $ks -Leaf)
    if ((Test-Path $copy) -and (Get-FileHash $copy -Algorithm SHA256).Hash -ne (Get-FileHash $ks -Algorithm SHA256).Hash) {
        Fail "A DIFFERENT keystore is already at $copy. It was not overwritten. Keep it safe and choose another backup folder."
    }
    Copy-Item $ks $copy -Force
    if ((Get-FileHash $ks -Algorithm SHA256).Hash -ne (Get-FileHash $copy -Algorithm SHA256).Hash) { Fail 'The backup copy does not match the original.' }
    Ok "Backup verified (identical SHA-256): $copy"

    # ---------------------------------------------------------------- 4. secrets
    Say '4/7  Storing the four GitHub secrets (values are never shown)'
    $b64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes($ks))
    Set-GhSecret 'SPENDZA_KEYSTORE_BASE64' $b64
    Set-GhSecret 'SPENDZA_KEYSTORE_PASSWORD' $pw
    Set-GhSecret 'SPENDZA_KEY_ALIAS' $Alias
    Set-GhSecret 'SPENDZA_KEY_PASSWORD' $keyPw
    $b64 = $null
    $list = Run { & $script:Gh secret list --repo $Repo 2>&1 } | Out-String
    foreach ($n in 'SPENDZA_KEYSTORE_BASE64', 'SPENDZA_KEYSTORE_PASSWORD', 'SPENDZA_KEY_ALIAS', 'SPENDZA_KEY_PASSWORD') {
        if ($list -notmatch $n) { Fail "Secret $n is not listed on GitHub." }
    }
    Ok 'All four secrets exist on GitHub'

    # ---------------------------------------------------------------- 5. emulator gate
    Say '5/7  Checking that the emulator tests passed on the exact commit to release'
    $head = (Run { & $script:Gh api "repos/$Repo/commits/main" --jq .sha 2>&1 } | Out-String).Trim()
    if ($head -notmatch '^[0-9a-f]{40}$') { Fail "Could not read the latest commit of main: $head" }
    Write-Host "Commit to release: $head"
    $deadline = (Get-Date).AddMinutes(35)
    $noRunSince = Get-Date
    while ($true) {
        $json = Run { & $script:Gh run list --repo $Repo --workflow emulator.yml --commit $head --json 'databaseId,status,conclusion' 2>&1 } | Out-String
        $runs = @()
        try { $parsed = $json | ConvertFrom-Json; if ($parsed) { $runs = @($parsed) } } catch { }
        $good = @($runs | Where-Object { $_.conclusion -eq 'success' })
        if ($good.Count -ge 1) { Ok "Emulator tests passed for $head (run $($good[0].databaseId))"; break }
        $active = @($runs | Where-Object { $_.status -ne 'completed' })
        if ($active.Count -eq 0 -and $runs.Count -gt 0) { Fail "The emulator tests did not pass for $head. See https://github.com/$Repo/actions/workflows/emulator.yml . Tell Claude and rerun this script once they are green." }
        if ($runs.Count -eq 0 -and ((Get-Date) - $noRunSince).TotalMinutes -gt 6) { Fail "No emulator test run exists for $head. Start one at https://github.com/$Repo/actions/workflows/emulator.yml (Run workflow) and rerun this script." }
        if ((Get-Date) -gt $deadline) { Fail 'Timed out waiting for the emulator tests.' }
        Write-Host '  emulator tests still running, waiting...'
        Start-Sleep -Seconds 30
    }

    # ---------------------------------------------------------------- 6. build
    Say '6/7  Building the signed APK and AAB (nothing is published)'
    $go = Read-Host 'Start the signed build now? (y/N)'
    if ($go -notmatch '^(y|yes)$') { Write-Host 'Stopped. Your key and secrets are saved; run the script again when you want to build.'; return }
    # The build-only switch must exist on GitHub, otherwise an older workflow could publish.
    $wf = Run { & $script:Gh api "repos/$Repo/contents/.github/workflows/release.yml?ref=$head" --jq .content 2>&1 } | Out-String
    $yml = ''
    try { $yml = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String(($wf -replace '\s', ''))) } catch { }
    if ($yml -notmatch 'inputs\.publish') { Fail 'The Release workflow on GitHub has no build-only mode. Nothing was started.' }
    $start = (Get-Date).ToUniversalTime().AddSeconds(-30)
    Run { & $script:Gh workflow run release.yml --repo $Repo --ref main -f publish=false 2>&1 } | Out-Null
    if ($LASTEXITCODE -ne 0) { Fail 'Could not start the Release workflow.' }
    $runId = $null
    for ($i = 0; $i -lt 15 -and -not $runId; $i++) {
        Start-Sleep -Seconds 6
        $json = Run { & $script:Gh run list --repo $Repo --workflow release.yml --limit 5 --json 'databaseId,createdAt' 2>&1 } | Out-String
        try {
            $parsed = $json | ConvertFrom-Json; foreach ($r in @($parsed)) { if (([datetime]$r.createdAt).ToUniversalTime() -ge $start) { $runId = $r.databaseId; break } }
        } catch { }
    }
    if (-not $runId) { Fail "The Release run did not appear. Check https://github.com/$Repo/actions" }
    Write-Host "Release run: https://github.com/$Repo/actions/runs/$runId"
    & $script:Gh run watch $runId --repo $Repo --exit-status
    if ($LASTEXITCODE -ne 0) {
        Warn 'The Release workflow failed. Last lines of the failing step (GitHub masks secrets in logs):'
        Run { & $script:Gh run view $runId --repo $Repo --log-failed 2>&1 } | Select-Object -Last 40
        Fail "Release failed: https://github.com/$Repo/actions/runs/$runId . Send that link to Claude."
    }
    Ok 'Release workflow succeeded'

    # ---------------------------------------------------------------- 7. verify
    Say '7/7  Downloading and verifying the signed APK and AAB'
    $dl = Join-Path $env:USERPROFILE "Downloads\Spendza-signed-$runId"
    New-Item -ItemType Directory -Force -Path $dl | Out-Null
    Run { & $script:Gh run download $runId --repo $Repo --name Spendza-release --dir $dl 2>&1 } | Out-Null
    if ($LASTEXITCODE -ne 0) { Fail "Download failed. Get 'Spendza-release' from https://github.com/$Repo/actions/runs/$runId" }
    $apk = Join-Path $dl 'Spendza-release.apk'
    $aab = Join-Path $dl 'Spendza-release.aab'
    foreach ($line in @(Get-Content (Join-Path $dl 'SHA256SUMS-release.txt'))) {
        $parts = $line -split '\s+'
        $actual = (Get-FileHash (Join-Path $dl $parts[1]) -Algorithm SHA256).Hash
        if ($actual -ne $parts[0]) { Fail "SHA-256 of $($parts[1]) does not match the build's checksum." }
        Ok "$($parts[1]) matches its checksum"
    }
    if (-not (Test-Path $apk) -or -not (Test-Path $aab)) { Fail 'The APK or AAB is missing from the download.' }
    $aabCert = Run { & $script:Keytool -printcert -jarfile $aab 2>&1 } | Out-String
    if ($aabCert -notmatch [regex]::Escape($fp)) { Fail 'The AAB is not signed with your keystore certificate.' }
    Ok 'AAB is signed with YOUR keystore certificate'
    $listJson = Run { & $script:Gh api "repos/$Repo/actions/runs/$runId/artifacts" 2>$null } | Out-String
    $ids = @()
    try { $ids = @(($listJson | ConvertFrom-Json).artifacts | Where-Object { $_.name -eq 'Spendza-release' } | ForEach-Object { $_.id }) } catch { }
    $deleted = $ids.Count -gt 0
    foreach ($id in $ids) {
        Run { & $script:Gh api -X DELETE "repos/$Repo/actions/artifacts/$id" 2>&1 } | Out-Null
        if ($LASTEXITCODE -ne 0) { $deleted = $false }
    }
    if ($deleted) { Ok 'Temporary copy on GitHub deleted' } else { Warn "Delete the 'Spendza-release' artifact by hand: https://github.com/$Repo/actions/runs/$runId (it expires in 1 day)" }

    $apksigner = Find-SdkTool @('apksigner.bat')
    $aapt2 = Find-SdkTool @('aapt2.exe')
    if ($apksigner) {
        $sig = Run { & $apksigner verify --verbose --print-certs $apk 2>&1 } | Out-String
        if ($LASTEXITCODE -ne 0) { Fail 'apksigner says the APK signature is NOT valid.' }
        $m = [regex]::Match($sig, 'certificate SHA-256 digest:\s*([0-9a-fA-F]+)')
        $apkFp = $m.Groups[1].Value.ToLower()
        if ($apkFp -ne ($fp -replace ':', '').ToLower()) { Fail 'The APK is signed with a different certificate than your keystore.' }
        Ok 'Signature valid, signed with YOUR keystore certificate'
    } else { Warn 'Android SDK build-tools (apksigner) not found on this PC, so the signature was not re-checked locally. The workflow already verified it against your keystore in CI.' }
    $versionCode = $null
    if ($aapt2) {
        $bd = Run { & $aapt2 dump badging $apk 2>&1 } | Out-String
        $pm = [regex]::Match($bd, "package: name='([^']+)' versionCode='(\d+)'")
        $versionCode = $pm.Groups[2].Value
        if ($pm.Groups[1].Value -ne 'com.spendza.app') { Fail "Unexpected package id: $($pm.Groups[1].Value)" }
        if ($bd -match 'application-debuggable') { Fail 'The release APK is debuggable.' }
        $perms = Run { & $aapt2 dump permissions $apk 2>&1 } | Out-String
        if ($perms -match 'INTERNET') { Fail 'The release APK requests the INTERNET permission.' }
        Ok "package com.spendza.app, versionCode $versionCode, not debuggable, no INTERNET permission"
    } else { Warn 'aapt2 not found on this PC, so package/versionCode were not re-checked locally. The workflow verified them in CI.' }

    Write-Host ''
    Write-Host '================ DONE ================' -ForegroundColor Green
    Write-Host "APK (phone): $apk"
    Write-Host "AAB (Play) : $aab"
    Write-Host 'Nothing was published.'
    Write-Host "Keystore : $ks"
    Write-Host "Backup   : $copy"
    Write-Host "Cert SHA-256: $fp"
    Write-Host 'Keep the password in a password manager. Without the keystore AND its password you can never publish an update that installs over this app.' -ForegroundColor Yellow
}
finally {
    Remove-Item Env:SPENDZA_KS_PASS -ErrorAction SilentlyContinue
    $pw = $null; $keyPw = $null; $a1 = $null; $a2 = $null; $kpPlain = $null
}
