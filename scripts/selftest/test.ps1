# Self-test of scripts/setup-release.ps1. Run from the repository root; needs a JDK 17, Python, openssl and ANDROID_HOME.
$ErrorActionPreference = 'Continue'
$h = Join-Path $PSScriptRoot 'harness.ps1'
$script = (Resolve-Path 'scripts/setup-release.ps1').Path
$script:bad = 0
function Root($n) { $r = Join-Path $env:RUNNER_TEMP $n; New-Item -ItemType Directory -Force "$r\home", "$r\backup" | Out-Null; $r }
function Go($r, $g = 'y') { $o = & powershell -NoProfile -ExecutionPolicy Bypass -File $h -Script $script -Root $r -Go $g 2>&1 | Out-String; Write-Host $o; $o }
function Check($name, $cond) { if ($cond) { Write-Host "PASS: $name" } else { Write-Host "::error::FAIL: $name"; $script:bad = 1 } }
function Calls($r) { Get-Content "$r\calls.log" -Raw }
function KeyHash($r) { (Get-FileHash "$r\home\SpendzaSigning\spendza-release.jks").Hash }
$PSVersionTable.PSVersion

$r = Root 'fresh'; $o = Go $r; $c = Calls $r
Check 'fresh PC reaches DONE' ($o -match 'Nothing was published')
Check 'signed files saved locally' ((Test-Path "$r\home\Downloads\Spendza-signed-2\Spendza-release.apk") -and (Test-Path "$r\home\Downloads\Spendza-signed-2\Spendza-release.aab"))
Check 'fingerprint recorded' (Test-Path "$r\variable_SPENDZA_CERT_SHA256")
Check 'backup copy made' (Test-Path "$r\backup\spendza-release.jks")
Check 'upload deleted' ($c -match '-X DELETE repos/.*/artifacts/7')
Check 'one-time key deleted' (-not (Test-Path "$r\secret_SPENDZA_ARTIFACT_KEY"))
$pwBytes = [IO.File]::ReadAllBytes("$r\secret_SPENDZA_KEYSTORE_PASSWORD")
Check 'secrets arrive without a byte-order mark or newline' ([Text.Encoding]::ASCII.GetString($pwBytes) -ceq 'throwaway-pass-123')
Check 'password never printed' ($o -notmatch 'throwaway-pass-123' -and $c -notmatch 'throwaway-pass-123')

$before = KeyHash $r
Remove-Item "$r\calls.log"
$o = Go $r 'n'; $c = Calls $r
Check 'rerun reuses the key' ((KeyHash $r) -eq $before)
Check 'declining starts no build' ($c -notmatch 'workflow run')

Set-Content "$r\variable_SPENDZA_CERT_SHA256" 'AA:BB:CC' -NoNewline
Remove-Item "$r\calls.log"; $o = Go $r; $c = Calls $r
Check 'a different recorded certificate stops everything' ($c -notmatch 'secret set|workflow run')

$r = Root 'newpc'; Set-Content "$r\secret_SPENDZA_KEYSTORE_BASE64" 'x'; $o = Go $r; $c = Calls $r
Check 'existing secrets block a second key' ((-not (Test-Path "$r\home\SpendzaSigning\spendza-release.jks")) -and $c -notmatch 'secret set')

$r = Root 'recorded'; Set-Content "$r\variable_SPENDZA_CERT_SHA256" 'AA:BB:CC' -NoNewline; $o = Go $r
Check 'recorded certificate blocks a second key' (-not (Test-Path "$r\home\SpendzaSigning\spendza-release.jks"))

$r = Root 'manual'; Set-Content "$r\secret_SPENDZA_KEYSTORE_BASE64" 'manual' -NoNewline
New-Item -ItemType Directory -Force "$r\home\SpendzaSigning" | Out-Null
Copy-Item "$env:RUNNER_TEMP\fresh\home\SpendzaSigning\spendza-release.jks" "$r\home\SpendzaSigning\"
$o = Go $r 'n'
Check 'unverified existing keystore secret is not replaced' ((Get-Content "$r\secret_SPENDZA_KEYSTORE_BASE64" -Raw) -eq 'manual')

$r = Root 'clash'; Set-Content "$r\backup\spendza-release.jks" 'other key'; $o = Go $r; $c = Calls $r
Check 'different backup is not overwritten' (((Get-Content "$r\backup\spendza-release.jks") -eq 'other key') -and $c -notmatch 'secret set')

Set-Content "$env:RUNNER_TEMP\old.yml" 'uses: softprops/action-gh-release'; $env:REL_YML = "$env:RUNNER_TEMP\old.yml"
$r = Root 'oldwf'; $o = Go $r; $c = Calls $r
Check 'refuses a publishing workflow' ($c -notmatch 'workflow run')
exit $script:bad
