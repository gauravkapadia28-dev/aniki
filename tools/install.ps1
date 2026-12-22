# Puts Aniki on a phone and a watch from a Windows computer. On a Mac or Linux, use install.sh.
#
#   .\install.ps1 phone               over the cable
#   .\install.ps1 watch               over Wi-Fi, with the code the watch shows
#   .\install.ps1 kit <file>          brings Samsung's sensor kit to the watch: the zip or aar from Samsung's site
#   .\install.ps1 backup <folder>     copies the nightly backup files from the phone to this computer
#
# The app files have to lie beside this script. Whatever else is missing is fetched from its maker into .aniki in
# your user folder. If Windows refuses to run the script, start it with
#   powershell -ExecutionPolicy Bypass -File .\install.ps1 phone
param([string]$What = '', [string]$File = '')

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
Add-Type -AssemblyName System.IO.Compression.FileSystem

$Here = Split-Path -Parent $MyInvocation.MyCommand.Path
$Store = if ($env:ANIKI_HOME) { $env:ANIKI_HOME } else { Join-Path $HOME '.aniki' }
$App = 'app.aniki'
$R8 = '8.5.35'
$script:Adb = $null
$script:Device = $null
New-Item -ItemType Directory -Force $Store | Out-Null

function Say($Text) { Write-Host ''; Write-Host $Text }
function Fail($Text) { Write-Host ''; Write-Host $Text -ForegroundColor Red; exit 1 }
function Yes($Question) { ($env:ANIKI_YES -eq '1') -or ((Read-Host "$Question (y/n)") -match '^[yY]') }

function Fetch($Url, $To) {
    if (Test-Path $To) { return }
    Write-Host "Fetching $(Split-Path -Leaf $To)"
    Invoke-WebRequest -UseBasicParsing $Url -OutFile "$To.part"
    Move-Item -Force "$To.part" $To
}

function Unpack($Zip, $To) {
    if (Test-Path $To) { Remove-Item -Recurse -Force $To }
    [IO.Compression.ZipFile]::ExtractToDirectory($Zip, $To)
}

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
    if (-not (Test-Path $script:Adb)) {
        $zip = Join-Path $Store 'platform-tools.zip'
        Fetch 'https://dl.google.com/android/repository/platform-tools-latest-windows.zip' $zip
        Unpack $zip (Join-Path $Store 'unpacked')
        Move-Item (Join-Path $Store 'unpacked\platform-tools') (Join-Path $Store 'platform-tools')
    }
}

function Devices {
    Run $script:Adb @('devices') | ForEach-Object { if ($_ -match '^(\S+)\s+device$') { $Matches[1] } }
}

function App-File($Name) {
    $path = Join-Path $Here $Name
    if (-not (Test-Path $path)) { Fail "$Name is not here. Download it from the same page as this script and put it beside it." }
    $path
}

function Install-App($Apk) {
    Write-Host 'Installing'
    $said = On @('install', '-r', $Apk)
    if ($LASTEXITCODE -ne 0) {
        Fail "The install was refused: $said`nIf it speaks of signatures, an older test version is still there: copy its backups first, remove it, then try again. On a Samsung phone, Auto Blocker has to be off: Settings, Security and privacy."
    }
}

function Grant([string[]]$Permissions) {
    # One that this Android doesn't know is no loss.
    foreach ($p in $Permissions) { On @('shell', 'pm', 'grant', $App, $p) | Out-Null }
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

function Phone {
    $apk = App-File 'aniki-phone.apk'
    Find-Phone
    Install-App $apk
    if (Yes 'Allow it everything it can use now? You can also do that one by one in the app.') {
        Grant ('ACTIVITY_RECOGNITION', 'BLUETOOTH_CONNECT', 'POST_NOTIFICATIONS', 'READ_CALL_LOG', 'READ_CALENDAR', 'ACCESS_FINE_LOCATION',
            'ACCESS_COARSE_LOCATION', 'ACCESS_BACKGROUND_LOCATION' | ForEach-Object { "android.permission.$_" })
        On @('shell', 'appops', 'set', $App, 'GET_USAGE_STATS', 'allow') | Out-Null
        On @('shell', 'dumpsys', 'deviceidle', 'whitelist', "+$App") | Out-Null
    }
    On @('shell', 'am', 'start', '-n', "$App/.MainActivity") | Out-Null
    Say 'Done. Health Connect asks you itself: open Aniki and choose Allow beside it.'
    Write-Host 'On a Samsung phone, also: Settings, Battery, Background usage limits, Never sleeping apps, add Aniki.'
}

function Find-Watch {
    if ($env:ANIKI_DEVICE) { $script:Device = $env:ANIKI_DEVICE; return }
    $script:Device = Devices | Where-Object { $_ -match ':|_adb-tls' } | Select-Object -First 1
    if ($script:Device) { return }
    Say 'Watch and computer have to be on the same Wi-Fi. On the watch: Settings, About watch, Software information, tap Software version until it says that developer mode is on. Then Settings, Developer options: ADB debugging on, Turn off automatic Wi-Fi on, Wireless debugging on, Pair new device.'
    $at = Read-Host 'The address under the pairing code, such as 192.168.1.20:41234'
    $code = Read-Host 'The six-digit pairing code'
    Run $script:Adb @('pair', $at, $code) | Write-Host
    if ($LASTEXITCODE -ne 0) { Fail 'The watch did not accept the code. Choose Pair new device again: each code works once.' }
    $script:Device = Read-Host 'The address on the page before, under Wireless debugging (its last number differs)'
    Run $script:Adb @('connect', $script:Device) | Out-Null
    On @('get-state') | Out-Null
    if ($LASTEXITCODE -ne 0) { Fail "The watch doesn't answer at $($script:Device)." }
}

function Watch {
    $apk = App-File 'aniki-watch.apk'
    Find-Watch
    Install-App $apk
    if (Yes 'Allow it the sensors now? You can also do that on the watch.') {
        Grant ('BODY_SENSORS', 'BODY_SENSORS_BACKGROUND', 'ACTIVITY_RECOGNITION', 'BLUETOOTH_CONNECT', 'POST_NOTIFICATIONS', 'health.READ_HEART_RATE',
            'health.READ_SKIN_TEMPERATURE', 'health.READ_OXYGEN_SATURATION', 'health.READ_HEALTH_DATA_IN_BACKGROUND' | ForEach-Object { "android.permission.$_" })
        Grant @('com.samsung.android.hardware.sensormanager.permission.READ_ADDITIONAL_HEALTH_DATA')
        On @('shell', 'dumpsys', 'deviceidle', 'whitelist', "+$App") | Out-Null
    }
    On @('shell', 'am', 'start', '-n', "$App/app.aniki.watch.MainActivity") | Out-Null
    Say 'Done. When you are finished with the watch, switch Wireless debugging off again, because it uses the battery.'
}

function Find-Java {
    $known = Get-Command java -ErrorAction SilentlyContinue
    # The translator needs Java 11 or newer. Old ones call themselves 1.8 and the like.
    if ($known -and "$(Run $known.Source @('-version'))" -match 'version "(\d+)' -and [int]$Matches[1] -ge 11) { return $known.Source }
    $folder = Join-Path $Store 'java'
    if (-not (Test-Path $folder)) {
        $zip = Join-Path $Store 'java.zip'
        Fetch 'https://api.adoptium.net/v3/binary/latest/21/ga/windows/x64/jre/hotspot/normal/eclipse' $zip
        Unpack $zip $folder
    }
    (Get-ChildItem -Recurse $folder -Filter java.exe | Select-Object -First 1).FullName
}

function Kit($Source) {
    if (-not $Source -or -not (Test-Path $Source)) {
        Fail "Name the file from Samsung: .\install.ps1 kit samsung-health-sensor-sdk.zip`nIt is at https://developer.samsung.com/health/sensor, behind a free sign-in and Samsung's licence."
    }
    $work = Join-Path ([IO.Path]::GetTempPath()) "aniki-kit-$PID"
    New-Item -ItemType Directory -Force $work | Out-Null
    try {
        $aar = (Resolve-Path $Source).Path
        if ($aar -notlike '*.aar') {
            Unpack $aar (Join-Path $work 'zip')
            $inside = Get-ChildItem -Recurse (Join-Path $work 'zip') -Filter '*health-sensor*.aar' | Select-Object -First 1
            if (-not $inside) { Fail "There is no sensor kit in $Source." }
            $aar = $inside.FullName
        }
        Unpack $aar (Join-Path $work 'aar')
        $java = Find-Java
        $tool = Join-Path $Store "r8-$R8.jar"
        Fetch "https://dl.google.com/dl/android/maven2/com/android/tools/r8/$R8/r8-$R8.jar" $tool
        Write-Host 'Translating the kit for the watch'
        $jar = Join-Path $work 'kit.jar'
        $said = Run $java @('-cp', $tool, 'com.android.tools.r8.D8', '--release', '--min-api', '30', '--output', $jar, (Join-Path $work 'aar\classes.jar'))
        if (-not (Test-Path $jar)) { Fail "The kit could not be translated: $said" }
        Find-Watch
        On @('shell', 'mkdir', '-p', "/sdcard/Android/data/$App/files") | Out-Null
        On @('push', $jar, "/sdcard/Android/data/$App/files/kit.jar") | Out-Null
        On @('push', $jar, '/data/local/tmp/aniki-kit.jar') | Out-Null
        On @('shell', 'chmod', '644', '/data/local/tmp/aniki-kit.jar') | Out-Null
        On @('shell', 'am', 'start', '-n', "$App/app.aniki.watch.MainActivity") | Out-Null
    } finally {
        Remove-Item -Recurse -Force $work -ErrorAction SilentlyContinue
    }
    Say 'Done. One step is left on the watch, because Samsung only opens its kit to test apps: Settings, Apps, Health Platform, tap the title about ten times until it says Dev mode. Then open Aniki and choose Hand over now.'
}

function Backup($Folder) {
    if (-not $Folder) { $Folder = Join-Path (Get-Location) 'aniki-backup' }
    Find-Phone
    New-Item -ItemType Directory -Force $Folder | Out-Null
    $found = On @('shell', "find /sdcard/ -name 'aniki-*.db.gz' 2>/dev/null") | Where-Object { $_ -like '/*' }
    if (-not $found) { Fail 'There are no backup files on the phone yet. In Aniki, under Checks, pick a folder first.' }
    foreach ($f in $found) {
        $f = $f.Trim()
        if (-not (Test-Path (Join-Path $Folder ($f.Split('/')[-1])))) { On @('pull', $f, $Folder) | Out-Null }
    }
    Say "$(@(Get-ChildItem $Folder).Count) files in $Folder."
}

switch ($What) {
    'phone' { Find-Adb; Phone }
    'watch' { Find-Adb; Watch }
    'kit' { Find-Adb; Kit $File }
    'backup' { Find-Adb; Backup $File }
    default { Get-Content $MyInvocation.MyCommand.Path | Select-Object -First 10 | ForEach-Object { $_ -replace '^# ?', '' } }
}
