# Tries install.ps1 on Windows, with a stand-in for adb that writes down what it is asked to do.
$ErrorActionPreference = 'Stop'
$work = Join-Path ([IO.Path]::GetTempPath()) "aniki-test-$PID"
New-Item -ItemType Directory -Force "$work\bin", "$work\app", "$work\home" | Out-Null
$log = "$work\adb.txt"
@"
@echo off
echo %*>>"$log"
if "%~1"=="devices" (
  echo List of devices attached
  echo 192.168.1.20:41234	device
  echo TEST123	device
)
exit /b 0
"@ | Set-Content -Encoding ascii "$work\bin\adb.cmd"
$env:PATH = "$work\bin;$env:PATH"
$env:ANIKI_HOME = "$work\home"
$env:ANIKI_YES = '1'
Copy-Item 'tools\install.ps1' "$work\app"
$bad = 0

function Expect($What, $Good) {
    if ($Good) { Write-Host "ok   $What" } else { Write-Host "FAIL $What"; $script:bad++ }
}

function Try-It([string[]]$With) {
    Remove-Item $log -ErrorAction SilentlyContinue
    # The Windows PowerShell that every Windows has, not the newer one of this machine.
    $said = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File "$work\app\install.ps1" @With 2>&1 | ForEach-Object { "$_" }
    Write-Host ($said -join "`n")
    $script:done = $LASTEXITCODE -eq 0
    $script:asked = if (Test-Path $log) { Get-Content $log } else { @() }
}

Try-It @()
Expect 'Without the app beside it, it says so' (-not $done -and $asked.Count -eq 0)
'x' | Set-Content "$work\app\aniki-phone.apk"
Try-It @('help')
Expect 'Asked for something else, it explains itself' ($done -and $asked.Count -eq 0)
Try-It @()
Expect 'The app goes to the phone, and not to what is there by Wi-Fi' ($done -and ($asked -match '^-s TEST123 install -r .*aniki-phone\.apk'))
Expect 'It is allowed what a cable can allow' (($asked -match 'pm grant app\.aniki android\.permission\.READ_CALENDAR') -and ($asked -match 'GET_USAGE_STATS allow') -and ($asked -match 'whitelist \+app\.aniki'))
Expect 'And started' ($asked -match 'am start -n app\.aniki/\.MainActivity')

# A computer with nothing on it: the script fetches adb by itself.
Remove-Item "$work\bin\adb.cmd"
$env:PATH = "$env:SystemRoot\System32;$env:SystemRoot;$env:SystemRoot\System32\WindowsPowerShell\v1.0"
$env:ANIKI_DEVICE = 'NOBODY'
Try-It @()
Expect 'Without adb it fetches Google''s, and says when nobody is there' (-not $done -and (Test-Path "$work\home\platform-tools\adb.exe"))
Remove-Item -Recurse -Force $work -ErrorAction SilentlyContinue
exit $bad
