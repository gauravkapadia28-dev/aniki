#!/usr/bin/env bash
# Puts Aniki on a phone and a watch from a Mac or a Linux computer. On Windows, use install.ps1.
#
#   ./install.sh phone               over the cable
#   ./install.sh watch               over Wi-Fi, with the code the watch shows
#   ./install.sh kit <file>          brings Samsung's sensor kit to the watch: the zip or aar from Samsung's site
#   ./install.sh backup <folder>     copies the nightly backup files from the phone to this computer
#
# The app files have to lie beside this script. Whatever else is missing is fetched from its maker into ~/.aniki.
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
home=${ANIKI_HOME:-$HOME/.aniki}
app=app.aniki
r8=8.5.35
mkdir -p "$home"

say() { printf '\n%s\n' "$*"; }
fail() { printf '\n%s\n' "$*" >&2; exit 1; }
ask() { local answer; read -r -p "$1 " answer </dev/tty; printf '%s' "$answer"; }
yes() { [ "${ANIKI_YES:-}" = 1 ] || case "$(ask "$1 (y/n)")" in y*|Y*) true ;; *) false ;; esac; }

fetch() { # url, file
  [ -s "$2" ] || { echo "Fetching ${1##*/}"; curl -fsSL "$1" -o "$2.part" && mv "$2.part" "$2"; }
}

find_adb() {
  if command -v adb >/dev/null; then adb=$(command -v adb); return; fi
  adb="$home/platform-tools/adb"
  if [ ! -x "$adb" ]; then
    case "$(uname)" in Darwin) os=darwin ;; *) os=linux ;; esac
    fetch "https://dl.google.com/android/repository/platform-tools-latest-$os.zip" "$home/platform-tools.zip"
    unzip -qo "$home/platform-tools.zip" -d "$home"
  fi
}

# Runs adb on the chosen device.
on() { "$adb" -s "$device" "$@"; }

file() { # name
  [ -f "$here/$1" ] || fail "$1 is not here. Download it from the same page as this script and put it beside it."
  printf '%s' "$here/$1"
}

install() { # file
  echo "Installing"
  on install -r "$1" || fail "The install was refused. If it speaks of signatures, an older test version is still there: copy its backups first, remove it, then try again. On a Samsung phone, Auto Blocker has to be off: Settings, Security and privacy."
}

grant() { # permissions, without android.permission.
  local p
  for p in "$@"; do
    # One that this Android doesn't know is no loss.
    on shell pm grant "$app" "android.permission.$p" >/dev/null 2>&1 || true
  done
}

find_phone() {
  if [ -n "${ANIKI_DEVICE:-}" ]; then device=$ANIKI_DEVICE; return; fi
  say "Connect the phone by cable. On the phone: Settings, About phone, Software information, tap Build number until it says that developer mode is on. Then Settings, Developer options, USB debugging. Allow this computer when the phone asks."
  "$adb" start-server >/dev/null 2>&1
  local tries=0
  while :; do
    device=$("$adb" devices | awk '$2 == "device" && $1 !~ /:|_adb-tls|^emulator/ { print $1; exit }')
    [ -n "$device" ] && return
    tries=$((tries + 1))
    [ "$tries" -ne 15 ] || say "Still waiting. On a Samsung phone, look at Settings, Security and privacy, Auto Blocker: while it is on, the phone takes no commands over the cable. Switch it off for now and on again when you are done."
    sleep 2
  done
}

phone() {
  local apk; apk=$(file aniki-phone.apk)
  find_phone
  install "$apk"
  if yes "Allow it everything it can use now? You can also do that one by one in the app."; then
    grant ACTIVITY_RECOGNITION BLUETOOTH_CONNECT POST_NOTIFICATIONS READ_CALL_LOG READ_CALENDAR \
      ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION ACCESS_BACKGROUND_LOCATION
    on shell appops set "$app" GET_USAGE_STATS allow
    on shell dumpsys deviceidle whitelist "+$app" >/dev/null
  fi
  on shell am start -n "$app/.MainActivity" >/dev/null
  say "Done. Health Connect asks you itself: open Aniki and choose Allow beside it."
  echo "On a Samsung phone, also: Settings, Battery, Background usage limits, Never sleeping apps, add Aniki."
}

find_watch() {
  if [ -n "${ANIKI_DEVICE:-}" ]; then device=$ANIKI_DEVICE; return; fi
  device=$("$adb" devices | awk '$2 == "device" && $1 ~ /:|_adb-tls/ { print $1; exit }')
  [ -n "$device" ] && return
  say "Watch and computer have to be on the same Wi-Fi. On the watch: Settings, About watch, Software information, tap Software version until it says that developer mode is on. Then Settings, Developer options: ADB debugging on, Turn off automatic Wi-Fi on, Wireless debugging on, Pair new device."
  local at code
  at=$(ask "The address under the pairing code, such as 192.168.1.20:41234:")
  code=$(ask "The six-digit pairing code:")
  "$adb" pair "$at" "$code" || fail "The watch did not accept the code. Choose Pair new device again: each code works once."
  device=$(ask "The address on the page before, under Wireless debugging (its last number differs):")
  "$adb" connect "$device" >/dev/null
  on get-state >/dev/null 2>&1 || fail "The watch doesn't answer at $device."
}

watch() {
  local apk; apk=$(file aniki-watch.apk)
  find_watch
  install "$apk"
  if yes "Allow it the sensors now? You can also do that on the watch."; then
    grant BODY_SENSORS BODY_SENSORS_BACKGROUND ACTIVITY_RECOGNITION BLUETOOTH_CONNECT POST_NOTIFICATIONS \
      health.READ_HEART_RATE health.READ_SKIN_TEMPERATURE health.READ_OXYGEN_SATURATION health.READ_HEALTH_DATA_IN_BACKGROUND
    on shell pm grant "$app" com.samsung.android.hardware.sensormanager.permission.READ_ADDITIONAL_HEALTH_DATA >/dev/null 2>&1 || true
    on shell dumpsys deviceidle whitelist "+$app" >/dev/null || true
  fi
  on shell am start -n "$app/app.aniki.watch.MainActivity" >/dev/null
  say "Done. When you are finished with the watch, switch Wireless debugging off again, because it uses the battery."
}

find_java() {
  # The translator needs Java 11 or newer. Old ones call themselves 1.8 and the like.
  local major; major=$(java -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -1 || true)
  if [ "${major:-0}" -ge 11 ]; then java=java; return; fi
  java=$(find "$home/java" -type f -name java -path '*bin*' 2>/dev/null | head -1 || true)
  [ -n "$java" ] && return
  local os arch
  case "$(uname)" in Darwin) os=mac ;; *) os=linux ;; esac
  case "$(uname -m)" in arm64|aarch64) arch=aarch64 ;; *) arch=x64 ;; esac
  fetch "https://api.adoptium.net/v3/binary/latest/21/ga/$os/$arch/jre/hotspot/normal/eclipse" "$home/java.tar.gz"
  mkdir -p "$home/java" && tar xzf "$home/java.tar.gz" -C "$home/java"
  java=$(find "$home/java" -type f -name java -path '*bin*' | head -1)
}

kit() {
  [ -f "${1:-}" ] || fail "Name the file from Samsung: ./install.sh kit samsung-health-sensor-sdk.zip
It is at https://developer.samsung.com/health/sensor, behind a free sign-in and Samsung's licence."
  local work; work=$(mktemp -d); trap 'rm -rf "$work"' RETURN
  case "$1" in
    *.aar) cp "$1" "$work/kit.aar" ;;
    *) unzip -qo "$1" -d "$work/zip"; cp "$(find "$work/zip" -name '*health-sensor*.aar' | head -1)" "$work/kit.aar" 2>/dev/null || fail "There is no sensor kit in $1." ;;
  esac
  unzip -qo "$work/kit.aar" classes.jar -d "$work"
  find_java
  fetch "https://dl.google.com/dl/android/maven2/com/android/tools/r8/$r8/r8-$r8.jar" "$home/r8-$r8.jar"
  echo "Translating the kit for the watch"
  "$java" -cp "$home/r8-$r8.jar" com.android.tools.r8.D8 --release --min-api 30 --output "$work/kit.jar" "$work/classes.jar" 2>/dev/null || fail "The kit could not be translated."
  find_watch
  on shell mkdir -p "/sdcard/Android/data/$app/files"
  on push "$work/kit.jar" "/sdcard/Android/data/$app/files/kit.jar" >/dev/null
  on push "$work/kit.jar" /data/local/tmp/aniki-kit.jar >/dev/null
  on shell chmod 644 /data/local/tmp/aniki-kit.jar
  on shell am start -n "$app/app.aniki.watch.MainActivity" >/dev/null
  say "Done. One step is left on the watch, because Samsung only opens its kit to test apps: Settings, Apps, Health Platform, tap the title about ten times until it says Dev mode. Then open Aniki and choose Hand over now."
}

backup() {
  local to=${1:-$PWD/aniki-backup} found f
  find_phone
  mkdir -p "$to"
  found=$(on shell "find /sdcard/ -name 'aniki-*.db.gz' 2>/dev/null" | tr -d '\r')
  [ -n "$found" ] || fail "There are no backup files on the phone yet. In Aniki, under Checks, pick a folder first."
  while IFS= read -r f; do
    [ -f "$to/${f##*/}" ] || on pull "$f" "$to/" </dev/null >/dev/null
  done <<<"$found"
  say "$(ls "$to" | wc -l | tr -d ' ') files in $to."
}

case "${1:-}" in
  phone) find_adb; phone ;;
  watch) find_adb; watch ;;
  kit) find_adb; kit "${2:-}" ;;
  backup) find_adb; backup "${2:-}" ;;
  *) sed -n '2,9s/^# \{0,1\}//p' "$0" ;;
esac
