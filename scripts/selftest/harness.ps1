# Runs setup-release.ps1 with a fake GitHub CLI and scripted answers. Used only by test.ps1.
param([string]$Script, [string]$Root, [string]$Go = 'y')
$env:FAKE_SDK = $env:ANDROID_HOME
$env:USERPROFILE = Join-Path $Root 'home'
$env:FAKE_ROOT = $Root
$env:PATH = "$PSScriptRoot;$env:PATH"
function Read-Host {
    param([Parameter(Position = 0)][string]$Prompt, [switch]$AsSecureString)
    $v = ''
    if ($Prompt -match 'already have') { $v = 'N' }
    elseif ($Prompt -match 'Choose keystore|Type it again|^Keystore password') { $v = 'throwaway-pass-123' }
    elseif ($Prompt -match 'Backup folder') { $v = Join-Path $env:FAKE_ROOT 'backup' }
    elseif ($Prompt -match 'Start the signed build') { $v = $Go }
    if ($AsSecureString) {
        if ($v) { return (ConvertTo-SecureString $v -AsPlainText -Force) }
        return (New-Object System.Security.SecureString)
    }
    return $v
}
# Reproduce the worst case: a console whose input encoding would add a byte-order mark to piped secrets.
try { [Console]::InputEncoding = [System.Text.Encoding]::UTF8 } catch { }
& $Script
exit $LASTEXITCODE
