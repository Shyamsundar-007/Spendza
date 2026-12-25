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
Remove-Item Env:REL_YML
$env:FAKE_TAMPER = '1'; $r = Root 'tamper'; $o = Go $r; $c = Calls $r; Remove-Item Env:FAKE_TAMPER
$out = "$r\home\Downloads\Spendza-signed-2"
Check 'tampered download is rejected' ($o -match 'failed authentication' -and $o -notmatch 'Nothing was published')
Check 'nothing extracted from a tampered download' (@(Get-ChildItem $out -ErrorAction SilentlyContinue).Count -eq 0)
Check 'upload and one-time key removed after rejection' ($c -match '-X DELETE' -and -not (Test-Path "$r\secret_SPENDZA_ARTIFACT_KEY"))

# The script's own decrypt function against files made by package-release.py.
$ast = [System.Management.Automation.Language.Parser]::ParseFile($script, [ref]$null, [ref]$null)
$fn = $ast.Find({ param($n) $n -is [System.Management.Automation.Language.FunctionDefinitionAst] -and $n.Name -eq 'Unprotect-File' }, $true)
Invoke-Expression $fn.Extent.Text
$d = Join-Path $env:RUNNER_TEMP 'unit'; New-Item -ItemType Directory -Force $d | Out-Null
$key = 'k' * 64
foreach ($f in 'a.apk', 'a.aab', 'signer.jar') { Set-Content "$d\$f" "content of $f" }
$env:SPENDZA_ARTIFACT_KEY = $key
& python scripts/package-release.py "$d\a.apk" "$d\a.aab" "$d\signer.jar" "$d\good.enc"
$good = [IO.File]::ReadAllBytes("$d\good.enc")
function Rejects($name, [byte[]]$data, $pass = $key) {
    [IO.File]::WriteAllBytes("$d\case.enc", $data)
    Remove-Item "$d\case.zip" -ErrorAction SilentlyContinue
    $threw = $false
    try { Unprotect-File "$d\case.enc" "$d\case.zip" $pass } catch { $threw = "$_" -match 'failed authentication' }
    Check "rejects $name and writes nothing" ($threw -and -not (Test-Path "$d\case.zip"))
}
function Flip($i) { $x = [byte[]]$good.Clone(); $x[$i] = $x[$i] -bxor 1; return , $x }
Unprotect-File "$d\good.enc" "$d\good.zip" $key
Expand-Archive "$d\good.zip" "$d\out" -Force
Check 'valid package opens with identical files' ((Get-FileHash "$d\out\Spendza-release.apk").Hash -eq (Get-FileHash "$d\a.apk").Hash -and (Get-FileHash "$d\out\Spendza-release.aab").Hash -eq (Get-FileHash "$d\a.aab").Hash)
Rejects 'a changed header' (Flip 0)
Rejects 'a changed salt' (Flip 13)
Rejects 'changed ciphertext' (Flip 40)
Rejects 'a changed tag' (Flip ($good.Length - 1))
Rejects 'a truncated file' ([byte[]]$good[0..($good.Length - 2)])
Rejects 'appended bytes' ([byte[]]($good + [byte]0))
Rejects 'an empty file' (New-Object byte[] 0)
Rejects 'the old unauthenticated format' ([byte[]]$good[4..($good.Length - 33)])
Rejects 'the wrong key' $good ('w' * 64)
exit $script:bad
