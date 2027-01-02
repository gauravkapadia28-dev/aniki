# Puts Aniki on a phone over the cable, from a Windows computer. On a Mac or Linux, use install.sh.
#
#   powershell -ExecutionPolicy Bypass -File .\install.ps1                  installs it, or a newer version over it
#   powershell -ExecutionPolicy Bypass -File .\install.ps1 sources          lists what it reads, and what is off
#   powershell -ExecutionPolicy Bypass -File .\install.ps1 off places       switches one source off; it is then not read
#   powershell -ExecutionPolicy Bypass -File .\install.ps1 on places        and on again
#   powershell -ExecutionPolicy Bypass -File .\install.ps1 off everything   pauses Aniki, until "on everything"
#
# To install, aniki-phone.apk has to lie beside this script, aniki-companion.apk if you want notifications and text
# messages as well, and aniki-reader.apk for the text on your screen. If the computer has no adb, Google's is fetched into
# .aniki in your user folder. The rights it gives only let the apps read, but for one: the reader may switch itself on
# again when you tap Resume. They stay when developer options are switched off again.
param([string]$What = 'phone', [string]$Which = '')

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
Add-Type -AssemblyName System.IO.Compression.FileSystem

$Here = Split-Path -Parent $MyInvocation.MyCommand.Path
$Store = if ($env:ANIKI_HOME) { $env:ANIKI_HOME } else { Join-Path $HOME '.aniki' }
$App = 'app.aniki'
$Mate = 'app.aniki.companion'
$Lens = 'app.aniki.reader'
$script:Adb = $null
$script:Device = $null

function Say($Text) { Write-Host ''; Write-Host $Text }
function Fail($Text) { Write-Host ''; Write-Host $Text -ForegroundColor Red; exit 1 }
function Yes($Question) { ($env:ANIKI_YES -eq '1') -or ((Read-Host "$Question (y/n)") -match '^[yY]') }

# Runs a program without stopping at what it writes to the error stream. Returns what it said; $LASTEXITCODE tells the rest.
function Run($Program, [string[]]$With) {
    $before = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try { & $Program @With 2>&1 | ForEach-Object { "$_" } } finally { $ErrorActionPreference = $before }
}

function On([string[]]$With) { Run $script:Adb (@('-s', $script:Device) + $With) }

function Find-Adb {
    $known = Get-Command adb -ErrorAction SilentlyContinue
    if ($known) { $script:Adb = $known.Source; return }
    $script:Adb = Join-Path $Store 'platform-tools\adb.exe'
    if (Test-Path $script:Adb) { return }
    New-Item -ItemType Directory -Force $Store | Out-Null
    $zip = Join-Path $Store 'platform-tools.zip'
    if (-not (Test-Path $zip)) {
        Write-Host 'Fetching adb from Google'
        Invoke-WebRequest -UseBasicParsing 'https://dl.google.com/android/repository/platform-tools-latest-windows.zip' -OutFile "$zip.part"
        Move-Item -Force "$zip.part" $zip
    }
    [IO.Compression.ZipFile]::ExtractToDirectory($zip, $Store)
}

function Devices {
    Run $script:Adb @('devices') | ForEach-Object { if ($_ -match '^(\S+)\s+device$') { $Matches[1] } }
}

function Find-Phone {
    if ($env:ANIKI_DEVICE) { $script:Device = $env:ANIKI_DEVICE; return }
    Say 'Connect the phone by cable. On the phone: Settings, About phone, Software information, tap Build number until it says that developer mode is on. Then Settings, Developer options, USB debugging. Allow this computer when the phone asks.'
    Run $script:Adb @('start-server') | Out-Null
    $tries = 0
    while (-not $script:Device) {
        $script:Device = Devices | Where-Object { $_ -notmatch ':|_adb-tls|^emulator' } | Select-Object -First 1
        if (-not $script:Device) {
            if (++$tries -eq 15) { Say 'Still waiting. On a Samsung phone, look at Settings, Security and privacy, Auto Blocker: while it is on, the phone takes no commands over the cable. Switch it off for now and on again when you are done. Windows may also need the driver from https://developer.samsung.com/android-usb-driver.' }
            Start-Sleep 2
        }
    }
}

# Passes an order on to the app, and says what it answers. Android lets only the cable do this.
function Order($Action, $Source) {
    $said = if ($Source) {
        On @('shell', 'am', 'broadcast', '-a', "$App.$Action", '-n', "$App/.record.Switchboard", '--es', 'source', $Source)
    } else {
        On @('shell', 'am', 'broadcast', '-a', "$App.$Action", '-n', "$App/.record.Switchboard")
    }
    if (($said -join "`n") -notmatch '(?s)data="(.*)"') { Fail 'No answer. Is this version of Aniki on the phone?' }
    Write-Host $Matches[1]
}

if ($What -eq 'sources') { Find-Adb; Find-Phone; Order 'LIST'; exit 0 }
if ($What -in 'on', 'off') {
    if ($Which -cnotmatch '^[a-z]+$') { Fail 'Which source? "install.ps1 sources" lists their names.' }
    Find-Adb; Find-Phone; Order $What.ToUpper() $Which; exit 0
}
if ($What -ne 'phone') {
    Get-Content $MyInvocation.MyCommand.Path | Select-Object -First 12 | ForEach-Object { $_ -replace '^# ?', '' }
    exit 0
}
$apk = Join-Path $Here 'aniki-phone.apk'
if (-not (Test-Path $apk)) { Fail 'aniki-phone.apk is not here. Download it from the same page as this script and put it beside it.' }
Find-Adb
Find-Phone
Write-Host 'Installing'
$said = On @('install', '-r', $apk)
if ($LASTEXITCODE -ne 0) {
    Fail "The install was refused: $said`nIf it speaks of signatures, an older test version is still there: copy its backups first, remove it, then try again. On a Samsung phone, Auto Blocker has to be off: Settings, Security and privacy."
}
$along = $false
$mateApk = Join-Path $Here 'aniki-companion.apk'
if ((Test-Path $mateApk) -and (Yes 'Install the companion as well? It hears notifications and reads text messages, takes out codes, passwords and card numbers, and hands the rest to Aniki and to nobody else.')) {
    $said = On @('install', '-r', $mateApk)
    $along = $LASTEXITCODE -eq 0
    if (-not $along) { Say "The companion was refused: $said`nAniki works without it. If the phone asked something, look at it and run the script once more." }
}
$reads = $false
$lensApk = Join-Path $Here 'aniki-reader.apk'
if ((Test-Path $lensApk) -and (Yes 'Install the reader as well? It reads the text on your screen for Aniki, never password fields, and hands it to nobody else. It stays off until you switch it on.')) {
    $said = On @('install', '-r', $lensApk)
    $reads = $LASTEXITCODE -eq 0
    if (-not $reads) { Say "The reader was refused: $said`nAniki works without it. If the phone asked something, look at it and run the script once more." }
}
if (Yes 'Allow it everything it can use now? You can also do that one by one in the app.') {
    # One that this Android doesn't know is no loss.
    foreach ($right in 'ACTIVITY_RECOGNITION', 'BLUETOOTH_CONNECT', 'POST_NOTIFICATIONS', 'READ_CALL_LOG', 'READ_CONTACTS', 'READ_CALENDAR', 'READ_CELL_BROADCASTS', 'ACCESS_FINE_LOCATION', 'ACCESS_COARSE_LOCATION', 'ACCESS_BACKGROUND_LOCATION', 'PACKAGE_USAGE_STATS', 'DUMP', 'ACCESS_AMBIENT_LIGHT_STATS') {
        On @('shell', 'pm', 'grant', $App, "android.permission.$right") | Out-Null
    }
    On @('shell', 'appops', 'set', $App, 'GET_USAGE_STATS', 'allow') | Out-Null
    On @('shell', 'appops', 'set', '--uid', $App, 'MANAGE_EXTERNAL_STORAGE', 'allow') | Out-Null
    On @('shell', 'dumpsys', 'deviceidle', 'whitelist', "+$App") | Out-Null
    # Or Android stops it after some months in which you don't open it.
    On @('shell', 'appops', 'set', $App, 'AUTO_REVOKE_PERMISSIONS_IF_UNUSED', 'ignore') | Out-Null
    if ($along) {
        On @('shell', 'pm', 'grant', $Mate, 'android.permission.READ_SMS') | Out-Null
        # Android 17 hides some messages from every app but the messages app, and lets its owner allow more only over the cable.
        On @('shell', 'appops', 'set', '--uid', $Mate, 'READ_RESTRICTED_MESSAGES', 'allow') | Out-Null
        # From Android 15 on, Android hides the words of notifications in which it suspects a code, and the companion takes the codes out itself.
        On @('shell', 'appops', 'set', '--uid', $Mate, 'RECEIVE_SENSITIVE_NOTIFICATIONS', 'allow') | Out-Null
        On @('shell', 'cmd', 'notification', 'allow_listener', "$Mate/$Mate.Ears") | Out-Null
        On @('shell', 'dumpsys', 'deviceidle', 'whitelist', "+$Mate") | Out-Null
    }
    if ($reads) {
        On @('shell', 'pm', 'grant', $Lens, 'android.permission.POST_NOTIFICATIONS') | Out-Null
        # Only for switching itself on again when you tap Resume.
        On @('shell', 'pm', 'grant', $Lens, 'android.permission.WRITE_SECURE_SETTINGS') | Out-Null
        # Without it, Android greys out the reader's switch. Turning that on is left to you.
        On @('shell', 'appops', 'set', $Lens, 'ACCESS_RESTRICTED_SETTINGS', 'allow') | Out-Null
        On @('shell', 'appops', 'set', $Lens, 'AUTO_REVOKE_PERMISSIONS_IF_UNUSED', 'ignore') | Out-Null
        On @('shell', 'dumpsys', 'deviceidle', 'whitelist', "+$Lens") | Out-Null
    }
}
On @('shell', 'am', 'start', '-n', "$App/.MainActivity") | Out-Null
Say "Done. $(if ($reads) { 'Three' } else { 'Two' }) things are left:"
Write-Host '1. In Aniki, go through what stands under Recorder, Sources, "To record more". Health Connect and a few others only take a yes on the phone.'
Write-Host "2. Switch Settings, Developer options off again. Some bank apps won't work while they are on, and Aniki doesn't need them any more."
if ($reads) { Write-Host '3. If you want the reader: in Aniki, Recorder, Text on the screen.' }
exit 0
