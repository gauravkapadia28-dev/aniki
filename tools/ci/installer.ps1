# Tries install.ps1 on Windows, with a stand-in for adb that writes down what it is asked to do.
$ErrorActionPreference = 'Stop'
$work = Join-Path ([IO.Path]::GetTempPath()) "aniki-test-$PID"
New-Item -ItemType Directory -Force "$work\bin", "$work\app", "$work\home", "$work\kit\com\example" | Out-Null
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
'x' | Set-Content "$work\app\aniki-phone.apk"
'x' | Set-Content "$work\app\aniki-watch.apk"
$bad = 0

# A kit with one empty class, packed the way Samsung packs the real one.
'package com.example; public class Empty {}' | Set-Content -Encoding ascii "$work\kit\com\example\Empty.java"
Push-Location "$work\kit"
javac --release 11 com\example\Empty.java
jar --create --file classes.jar com\example\Empty.class
jar --create --no-manifest --file samsung-health-sensor-api.aar classes.jar
jar --create --no-manifest --file "$work\app\kit.zip" samsung-health-sensor-api.aar
Pop-Location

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
Try-It @('kit', "$work\app\kit.zip")
Expect 'A kit is translated and sent' ($done -and ($asked -match 'push .*kit\.jar .*app\.aniki/files/kit\.jar'))
Try-It @('backup', "$work\copies")
Expect 'Backup files are fetched' ($done -and ($asked -match 'pull /sdcard/Aniki/aniki-3f2a-2026-12-22-1\.db\.gz'))

# A computer with nothing on it: the script fetches Java and adb by itself.
'@exit /b 1' | Set-Content -Encoding ascii "$work\bin\java.cmd"
Try-It @('kit', "$work\app\kit.zip")
Expect 'Without Java it fetches one' ($done -and (Get-ChildItem -Recurse "$work\home\java" -Filter java.exe) -and ($asked -match 'push .*kit\.jar .*app\.aniki/files/kit\.jar'))
Remove-Item "$work\bin\adb.cmd"
$env:PATH = "$env:SystemRoot\System32;$env:SystemRoot;$env:SystemRoot\System32\WindowsPowerShell\v1.0"
$env:ANIKI_DEVICE = 'NOBODY'
Try-It @('phone')
Expect 'Without adb it fetches Google''s, and says when nobody is there' (-not $done -and (Test-Path "$work\home\platform-tools\adb.exe"))
Remove-Item -Recurse -Force $work -ErrorAction SilentlyContinue
exit $bad
