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
if "%~7"=="app.aniki.LIST" (
  echo Broadcasting: Intent { act=app.aniki.LIST }
  echo Broadcast completed: result=0, data="Aniki is recording.
  echo on   screen: Screen"
)
if "%~7"=="app.aniki.OFF" echo Broadcast completed: result=0, data="Places is off."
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
    # The Windows PowerShell that every Windows has, not the newer one of this machine. Its words go to a file, because
    # adb stays behind in the background and would hold a pipe open for ever.
    & cmd /c "powershell.exe -NoProfile -ExecutionPolicy Bypass -File ""$work\app\install.ps1"" $With > ""$work\said.txt"" 2>&1"
    $script:done = $LASTEXITCODE -eq 0
    $script:said = (Get-Content -Raw "$work\said.txt") + ''
    Write-Host $script:said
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
Expect 'Without the companion beside it, nothing is said of it' (-not ($asked -match 'companion'))
'x' | Set-Content "$work\app\aniki-companion.apk"
Try-It @()
Expect 'The companion goes along' ($done -and ($asked -match '^-s TEST123 install -r .*aniki-companion\.apk'))
Expect 'And gets the two rights it is there for' (($asked -match 'cmd notification allow_listener app\.aniki\.companion/app\.aniki\.companion\.Ears') -and ($asked -match 'pm grant app\.aniki\.companion android\.permission\.READ_SMS'))
Expect 'Without the reader beside it, nothing is said of it' ($said -match 'Done\. Two things' -and -not ($asked -match 'aniki\.reader'))
'x' | Set-Content "$work\app\aniki-reader.apk"
Try-It @()
Expect 'The reader goes along' ($done -and ($asked -match '^-s TEST123 install -r .*aniki-reader\.apk'))
Expect 'It may show its notification, and switch itself on again after a pause' (($asked -match 'pm grant app\.aniki\.reader android\.permission\.POST_NOTIFICATIONS') -and ($asked -match 'pm grant app\.aniki\.reader android\.permission\.WRITE_SECURE_SETTINGS'))
Expect 'Its switch is not greyed out, and it is not stopped' (($asked -match 'appops set app\.aniki\.reader ACCESS_RESTRICTED_SETTINGS allow') -and ($asked -match 'appops set app\.aniki\.reader AUTO_REVOKE_PERMISSIONS_IF_UNUSED ignore') -and ($asked -match 'whitelist \+app\.aniki\.reader'))
Expect 'It is not switched on, and is named as a third thing that is left' (-not ($asked -match 'accessibility') -and $said -match 'Done\. Three things' -and $said -match '3\. If you want the reader: in Aniki, Recorder, Text on the screen\.')
Try-It @('sources')
Expect 'It lists the sources, line by line' ($done -and $said -match '(?m)^on   screen: Screen\s*$')
Try-It @('off', 'places')
Expect 'It switches one off and says so' ($done -and $said -match 'Places is off\.' -and ($asked -match 'am broadcast -a app\.aniki\.OFF -n app\.aniki/\.record\.Switchboard --es source places'))
Try-It @('off', 'places;reboot')
Expect 'Nothing but a name reaches the phone' (-not $done -and $asked.Count -eq 0)

# A computer with nothing on it: the script fetches adb by itself.
Remove-Item "$work\bin\adb.cmd"
$env:PATH = "$env:SystemRoot\System32;$env:SystemRoot;$env:SystemRoot\System32\WindowsPowerShell\v1.0"
$env:ANIKI_DEVICE = 'NOBODY'
Try-It @()
Expect 'Without adb it fetches Google''s, and says when nobody is there' (-not $done -and (Test-Path "$work\home\platform-tools\adb.exe"))
& "$work\home\platform-tools\adb.exe" kill-server
Remove-Item -Recurse -Force $work -ErrorAction SilentlyContinue
exit $bad
