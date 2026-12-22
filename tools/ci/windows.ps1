# Tries install.ps1 on Windows, with a stand-in for adb that writes down what it is asked to do.
param([string]$Apps)
$ErrorActionPreference = 'Stop'
$work = Join-Path ([IO.Path]::GetTempPath()) "aniki-test-$PID"
New-Item -ItemType Directory -Force "$work\bin", "$work\app", "$work\home" | Out-Null
$log = "$work\adb.txt"
@"
@echo off
echo %*>>"$log"
if "%~1"=="devices" (
  echo List of devices attached
  echo TEST123	device
  echo 192.168.1.20:41234	device
)
echo %*| findstr /C:"find /sdcard/" >nul && echo /sdcard/Aniki/aniki-3f2a-2026-12-22-1.db.gz
exit /b 0
"@ | Set-Content -Encoding ascii "$work\bin\adb.cmd"
$env:PATH = "$work\bin;$env:PATH"
$env:ANIKI_HOME = "$work\home"
$env:ANIKI_YES = '1'
Copy-Item 'tools\install.ps1' "$work\app"
Copy-Item "$Apps\*" "$work\app"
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
Expect 'Without a word it explains itself' ($done -and $asked.Count -eq 0)
Try-It @('phone')
Expect 'The phone app goes to the phone' ($done -and ($asked -match '^-s TEST123 install -r .*aniki-phone\.apk'))
Expect 'It is allowed what a cable can allow' (($asked -match 'pm grant app\.aniki android\.permission\.READ_CALENDAR') -and ($asked -match 'GET_USAGE_STATS allow') -and ($asked -match 'whitelist \+app\.aniki'))
Expect 'And started' ($asked -match 'am start -n app\.aniki/\.MainActivity')
Try-It @('watch')
Expect 'The watch app goes to the watch' ($done -and ($asked -match '^-s 192\.168\.1\.20:41234 install -r .*aniki-watch\.apk'))
Try-It @('kit', "$work\app\stand-in-kit.aar")
Expect 'A kit is translated and sent' ($done -and ($asked -match 'push .*kit\.jar .*app\.aniki/files/kit\.jar'))
Try-It @('backup', "$work\copies")
Expect 'Backup files are fetched' ($done -and ($asked -match 'pull /sdcard/Aniki/aniki-3f2a-2026-12-22-1\.db\.gz'))
Remove-Item -Recurse -Force $work -ErrorAction SilentlyContinue
exit $bad
