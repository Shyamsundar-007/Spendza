<#
.SYNOPSIS
  One-shot Spendza signed-release setup for Windows (PowerShell 5.1 or newer).

.DESCRIPTION
  1. Checks for keytool (JDK) and the GitHub CLI, and that gh is logged in with admin access to the repository.
  2. Creates your permanent release keystore, or reuses an existing one. It never creates a second key.
  3. Makes you copy the keystore to a second location and verifies the copy.
  4. Stores the signing secrets on GitHub without printing them, and records the certificate fingerprint so that
     no other key can ever produce a release.
  5. Waits for the emulator tests on the exact commit, then asks before building.
  6. Runs the Release workflow. It never creates a GitHub Release. The only file it uploads is encrypted with a
     one-time key made on this PC.
  7. Downloads, decrypts and verifies the signed APK and AAB, then deletes the upload and the one-time key.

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

# The first keytool that belongs to a JDK 17 or newer.
function Find-Keytool {
    $candidates = @()
    $c = Get-Command keytool -ErrorAction SilentlyContinue
    if ($c) { $candidates += $c.Source }
    $roots = @($env:JAVA_HOME,
        "$env:ProgramFiles\Eclipse Adoptium\*", "$env:ProgramFiles\Java\*", "$env:ProgramFiles\Microsoft\jdk*") | Where-Object { $_ }
    foreach ($r in $roots) {
        foreach ($d in @(Get-Item -Path $r -ErrorAction SilentlyContinue)) { $candidates += (Join-Path $d.FullName 'bin\keytool.exe') }
    }
    foreach ($k in $candidates) {
        if (-not (Test-Path $k)) { continue }
        $java = Join-Path (Split-Path -Parent $k) 'java.exe'
        if (-not (Test-Path $java)) { continue }
        $v = Run { & $java -version 2>&1 } | Out-String
        $m = [regex]::Match($v, 'version "(\d+)')
        if ($m.Success -and [int]$m.Groups[1].Value -ge 17) { return $k }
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

# Opens the file written by scripts/package-release.py. Encrypt-then-MAC: the HMAC over the whole file is checked
# first, and nothing is decrypted or written unless it matches.
function Unprotect-File([string]$InFile, [string]$OutFile, [string]$Pass) {
    $bytes = [IO.File]::ReadAllBytes($InFile)
    $bad = 'The release package failed authentication: damaged, altered, or wrong key.'
    if ($bytes.Length -lt 68 -or [Text.Encoding]::ASCII.GetString($bytes, 0, 4) -cne 'SPZ1') { throw $bad }
    $passBytes = [Text.Encoding]::UTF8.GetBytes($Pass)
    $macKey = (New-Object System.Security.Cryptography.HMACSHA256 -ArgumentList (, $passBytes)).ComputeHash([Text.Encoding]::ASCII.GetBytes('spendza-artifact-mac-v1'))
    $bodyLength = $bytes.Length - 32
    $expected = (New-Object System.Security.Cryptography.HMACSHA256 -ArgumentList (, $macKey)).ComputeHash($bytes, 0, $bodyLength)
    $difference = 0
    for ($i = 0; $i -lt 32; $i++) { $difference = $difference -bor ($expected[$i] -bxor $bytes[$bodyLength + $i]) }
    if ($difference -ne 0) { throw $bad }

    # "SPZ1", then openssl's "Salted__", 8 bytes of salt and the ciphertext.
    $salt = New-Object byte[] 8
    [Array]::Copy($bytes, 12, $salt, 0, 8)
    $kdf = New-Object System.Security.Cryptography.Rfc2898DeriveBytes -ArgumentList $passBytes, $salt, 100000, ([System.Security.Cryptography.HashAlgorithmName]::SHA256)
    $key = $kdf.GetBytes(32)
    $iv = $kdf.GetBytes(16)
    $aes = [System.Security.Cryptography.Aes]::Create()
    $aes.Key = $key
    $aes.IV = $iv
    $plain = $aes.CreateDecryptor().TransformFinalBlock($bytes, 20, $bodyLength - 20)
    [IO.File]::WriteAllBytes($OutFile, $plain)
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
    # Windows PowerShell can put a hidden byte-order mark in front of piped input, which would corrupt the secret.
    $oldEncoding = $null
    try { $oldEncoding = [Console]::InputEncoding; [Console]::InputEncoding = New-Object System.Text.UTF8Encoding -ArgumentList $false } catch { }
    try { $p = [System.Diagnostics.Process]::Start($psi) }
    finally { if ($oldEncoding) { try { [Console]::InputEncoding = $oldEncoding } catch { } } }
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

    $varList = Run { & $script:Gh variable list --repo $Repo 2>&1 } | Out-String
    if ($LASTEXITCODE -ne 0) { Fail 'Could not read the repository variables.' }
    $pinned = [regex]::Match($varList, 'SPENDZA_CERT_SHA256\s+([0-9A-Fa-f:]+)').Groups[1].Value
    $secretList = Run { & $script:Gh secret list --repo $Repo 2>&1 } | Out-String
    if ($LASTEXITCODE -ne 0) { Fail 'Could not read the repository secrets, so it is not safe to continue.' }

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
        # Never create a second key: if a key was ever stored for this repository, the original keystore is needed.
        if ($pinned -or $secretList -match 'SPENDZA_KEYSTORE_BASE64') { Fail "A signing key is already set up on GitHub. Restore your backup of spendza-release.jks to $KeystoreDir and run this again. No new key was created." }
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
    if ($pinned -and $pinned -ne $fp) { Fail "This keystore is NOT the one recorded for this repository ($pinned). Nothing was changed. Use the original keystore." }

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
    if ([IO.Path]::GetPathRoot((Resolve-Path $b).Path) -ieq [IO.Path]::GetPathRoot((Resolve-Path $ks).Path)) { Warn 'This backup is on the same drive as the original. Also copy it to a USB drive or private cloud folder.' }
    Copy-Item $ks $copy -Force
    if ((Get-FileHash $ks -Algorithm SHA256).Hash -ne (Get-FileHash $copy -Algorithm SHA256).Hash) { Fail 'The backup copy does not match the original.' }
    Ok "Backup verified (identical SHA-256): $copy"

    # ---------------------------------------------------------------- 4. secrets
    Say '4/7  Storing the signing secrets on GitHub (values are never shown)'
    $values = [ordered]@{
        SPENDZA_KEYSTORE_BASE64   = [Convert]::ToBase64String([IO.File]::ReadAllBytes($ks))
        SPENDZA_KEYSTORE_PASSWORD = $pw
        SPENDZA_KEY_ALIAS         = $Alias
        SPENDZA_KEY_PASSWORD      = $keyPw
    }
    # Existing secrets are replaced only when the recorded fingerprint proves they belong to this same key.
    $firstTime = $secretList -notmatch 'SPENDZA_KEYSTORE_BASE64'
    foreach ($n in $values.Keys) {
        if ($firstTime -or $pinned -or $secretList -notmatch "\b$n\b") { Set-GhSecret $n $values[$n] }
        else { Warn "secret $n already exists and was left unchanged" }
    }
    $values = $null
    $secretList = Run { & $script:Gh secret list --repo $Repo 2>&1 } | Out-String
    foreach ($n in 'SPENDZA_KEYSTORE_BASE64', 'SPENDZA_KEYSTORE_PASSWORD', 'SPENDZA_KEY_ALIAS', 'SPENDZA_KEY_PASSWORD') {
        if ($secretList -notmatch "\b$n\b") { Fail "Secret $n is not listed on GitHub." }
    }
    Ok 'All four signing secrets exist on GitHub'
    if ($firstTime -and -not $pinned) {
        Run { & $script:Gh variable set SPENDZA_CERT_SHA256 --repo $Repo --body $fp 2>&1 } | Out-Null
        if ($LASTEXITCODE -ne 0) { Fail 'Could not record the certificate fingerprint on GitHub.' }
        $pinned = $fp
        Ok 'Certificate fingerprint recorded'
    }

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
    if ($yml -notmatch 'package-release\.py' -or $yml -match 'action-gh-release') { Fail 'The Release workflow on GitHub is not the build-only version. Nothing was started.' }
    $rnd = New-Object byte[] 32
    [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($rnd)
    $oneTime = -join ($rnd | ForEach-Object { $_.ToString('x2') })
    Set-GhSecret 'SPENDZA_ARTIFACT_KEY' $oneTime
    $start = (Get-Date).ToUniversalTime().AddSeconds(-30)
    Run { & $script:Gh workflow run release.yml --repo $Repo --ref main 2>&1 } | Out-Null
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
    Say '7/7  Downloading, decrypting and verifying the signed APK and AAB'
    $dl = Join-Path $env:USERPROFILE "Downloads\Spendza-signed-$runId"
    New-Item -ItemType Directory -Force -Path $dl | Out-Null
    Run { & $script:Gh run download $runId --repo $Repo --name Spendza-release --dir $dl 2>&1 } | Out-Null
    if ($LASTEXITCODE -ne 0) { Fail "Download failed. Run this script again." }
    $enc = Join-Path $dl 'Spendza-release.enc'
    $zip = Join-Path $dl 'Spendza-release.zip'
    try { Unprotect-File $enc $zip $oneTime }
    catch {
        Remove-Item $enc -Force -ErrorAction SilentlyContinue
        Fail "$($_.Exception.Message) Nothing was extracted. Run this script again."
    }
    Expand-Archive -Path $zip -DestinationPath $dl -Force
    Remove-Item $zip, $enc -Force
    $apk = Join-Path $dl 'Spendza-release.apk'
    $aab = Join-Path $dl 'Spendza-release.aab'
    if (-not (Test-Path $apk) -or -not (Test-Path $aab)) { Fail 'The APK or AAB is missing from the download.' }
    foreach ($line in @(Get-Content (Join-Path $dl 'SHA256SUMS-release.txt'))) {
        $parts = $line -split '\s+'
        $actual = (Get-FileHash (Join-Path $dl $parts[1]) -Algorithm SHA256).Hash
        if ($actual -ne $parts[0]) { Fail "SHA-256 of $($parts[1]) does not match the build's checksum." }
        Ok "$($parts[1]) matches its checksum"
    }
    $java = Join-Path (Split-Path -Parent $script:Keytool) 'java.exe'
    $sig = Run { & $java -jar (Join-Path $dl 'apksigner.jar') verify --print-certs $apk 2>&1 } | Out-String
    if ($LASTEXITCODE -ne 0) { Fail "The APK signature is NOT valid. $sig" }
    $apkFp = [regex]::Match($sig, 'certificate SHA-256 digest:\s*([0-9a-fA-F]+)').Groups[1].Value
    if ($apkFp -ine ($fp -replace ':', '')) { Fail 'The APK is signed with a different certificate than your keystore.' }
    Ok 'APK is signed with YOUR keystore certificate'
    $aabCert = Run { & $script:Keytool -printcert -jarfile $aab 2>&1 } | Out-String
    if ($aabCert -notmatch [regex]::Escape($fp)) { Fail 'The AAB is not signed with your keystore certificate.' }
    Ok 'AAB is signed with YOUR keystore certificate'
    Remove-Item (Join-Path $dl 'apksigner.jar') -Force
    if (-not $pinned) {
        Run { & $script:Gh variable set SPENDZA_CERT_SHA256 --repo $Repo --body $fp 2>&1 } | Out-Null
        if ($LASTEXITCODE -eq 0) { Ok 'Certificate fingerprint recorded' } else { Warn 'Could not record the certificate fingerprint. Run the script again.' }
    }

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
    if ($oneTime) {
        if ($runId) {
            $listJson = Run { & $script:Gh api "repos/$Repo/actions/runs/$runId/artifacts" 2>$null } | Out-String
            try {
                foreach ($a in @(($listJson | ConvertFrom-Json).artifacts | Where-Object { $_.name -eq 'Spendza-release' })) {
                    Run { & $script:Gh api -X DELETE "repos/$Repo/actions/artifacts/$($a.id)" 2>&1 } | Out-Null
                }
            } catch { }
        }
        Run { & $script:Gh secret delete SPENDZA_ARTIFACT_KEY --repo $Repo 2>&1 } | Out-Null
        $oneTime = $null
    }
    Remove-Item Env:SPENDZA_KS_PASS -ErrorAction SilentlyContinue
    $pw = $null; $keyPw = $null; $a1 = $null; $a2 = $null; $kpPlain = $null
}
