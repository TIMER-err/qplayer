param(
    [Parameter(Mandatory)][string]$Installer,
    [Parameter(Mandatory)][string]$Application,
    [Parameter(Mandatory)][string]$Version
)

$ErrorActionPreference = 'Stop'
$key = 'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\{8F3A1C2E-5B6D-4E7F-9A0B-1C2D3E4F5A6B}_is1'
if ($env:RUNNER_ENVIRONMENT -ne 'github-hosted' -or (Test-Path -LiteralPath $key)) {
    throw 'Run this test only on a clean, GitHub-hosted Windows runner.'
}

$legacy = Join-Path $env:RUNNER_TEMP 'qplayer-2.3.1-setup.exe'
$location = Join-Path $env:RUNNER_TEMP 'QPlayer previous installation'
$legacyUrl = 'https://github.com/TIMER-err/qplayer/releases/download/v2.3.1/QPlayer-windows-x64-setup.exe'
Invoke-WebRequest -Uri $legacyUrl -OutFile $legacy
if ((Get-FileHash -LiteralPath $legacy -Algorithm SHA256).Hash -ne '275a15d9a34cc1a958ca8a072a055494c2567667c22ce8602e08011df31b251e') {
    throw 'Unexpected v2.3.1 setup file.'
}

function Install-QPlayer($Setup, $Extra = '') {
    $result = Start-Process -FilePath $Setup -ArgumentList "/VERYSILENT /SUPPRESSMSGBOXES /NORESTART$Extra" -Wait -PassThru
    if ($result.ExitCode -ne 0) {
        throw "Installer exited with $($result.ExitCode): $Setup"
    }
}

function Assert-InstalledQPlayer($ExpectedVersion) {
    $entry = Get-ItemProperty -LiteralPath $key
    if ($entry.DisplayVersion -ne $ExpectedVersion -or $entry.InstallLocation.TrimEnd('\') -ne $location) {
        throw "Unexpected installation: $($entry.DisplayVersion) at $($entry.InstallLocation)"
    }
}

Install-QPlayer $legacy " /DIR=`"$location`""
Assert-InstalledQPlayer '2.3.1'
$installed = Join-Path $location 'qplayer.exe'
$legacyHash = (Get-FileHash -LiteralPath $installed).Hash

# Silent app-update flags must not install anything without the running, registered app.
$invalidHandoff = "/VERYSILENT /SUPPRESSMSGBOXES /SP- /NORESTART /NOCLOSEAPPLICATIONS /QPLAYERUPDATEPID=$PID /QPLAYERUPDATETICKET=00000000000000000000000000000000"
$result = Start-Process -FilePath (Resolve-Path -LiteralPath $Installer).Path -ArgumentList $invalidHandoff -Wait -PassThru
if ($result.ExitCode -ne 7 -or (Get-FileHash -LiteralPath $installed).Hash -ne $legacyHash) {
    throw "Setup did not reject the unrelated handoff process: $($result.ExitCode)"
}
Assert-InstalledQPlayer '2.3.1'

# Do not pass /DIR here: Setup must recover the previous location itself.
Install-QPlayer (Resolve-Path -LiteralPath $Installer).Path
Assert-InstalledQPlayer $Version
$newHash = (Get-FileHash -LiteralPath $installed).Hash
if ($legacyHash -eq $newHash -or $newHash -ne (Get-FileHash -LiteralPath $Application).Hash) {
    throw 'Setup did not replace qplayer.exe at the previous location.'
}
Write-Host "Verified QPlayer 2.3.1 -> $Version in place: $location"
