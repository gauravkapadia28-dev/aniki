#!/usr/bin/env bash
# Puts Aniki on a phone over the cable, from a Mac or a Linux computer. On Windows, use install.ps1.
#
#   bash install.sh                  installs it, or a newer version over it
#   bash install.sh sources          lists what it reads, and what is off
#   bash install.sh off places       switches one source off; it is then not read
#   bash install.sh on places        and on again
#   bash install.sh off everything   pauses Aniki, until "on everything"
#
# To install, aniki-phone.apk has to lie beside this script, aniki-companion.apk if you want notifications and text
# messages as well, and aniki-reader.apk for the text on your screen. If the computer has no adb, Google's is fetched into
# ~/.aniki. The rights it gives only let the apps read, but for one: the reader may switch itself on again when you tap
# Resume. They stay when developer options are switched off again.
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
home=${ANIKI_HOME:-$HOME/.aniki}
app=app.aniki
mate=app.aniki.companion
lens=app.aniki.reader

say() { printf '\n%s\n' "$*"; }
fail() { printf '\n%s\n' "$*" >&2; exit 1; }
ask() { local answer; read -r -p "$1 " answer </dev/tty; printf '%s' "$answer"; }
yes() { [ "${ANIKI_YES:-}" = 1 ] || case "$(ask "$1 (y/n)")" in y*|Y*) true ;; *) false ;; esac; }

find_adb() {
  if command -v adb >/dev/null; then adb=$(command -v adb); return; fi
  adb="$home/platform-tools/adb"
  [ -x "$adb" ] && return
  local os zip="$home/platform-tools.zip"
  case "$(uname)" in Darwin) os=darwin ;; *) os=linux ;; esac
  mkdir -p "$home"
  if [ ! -s "$zip" ]; then
    echo "Fetching adb from Google"
    curl -fsSL "https://dl.google.com/android/repository/platform-tools-latest-$os.zip" -o "$zip.part" && mv "$zip.part" "$zip"
  fi
  unzip -qo "$zip" -d "$home"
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

# Runs adb on the phone.
on() { "$adb" -s "$device" "$@"; }

# Passes an order on to the app, and says what it answers. Android lets only the cable do this.
order() {
  local said
  said=$(
    if [ -n "${2:-}" ]; then
      on shell am broadcast -a "$app.$1" -n "$app/.record.Switchboard" --es source "$2"
    else
      on shell am broadcast -a "$app.$1" -n "$app/.record.Switchboard"
    fi | sed -n '/data="/,$p' | sed '1s/.*data="//; $s/"$//'
  )
  [ -n "$said" ] || fail "No answer. Is this version of Aniki on the phone?"
  printf '%s\n' "$said"
}

case "${1:-}" in
  ''|phone) ;;
  sources) find_adb; find_phone; order LIST; exit 0 ;;
  on|off)
    case "${2:-}" in ''|*[!a-z]*) fail "Which source? \"install.sh sources\" lists their names." ;; esac
    find_adb; find_phone
    if [ "$1" = on ]; then order ON "$2"; else order OFF "$2"; fi
    exit 0 ;;
  *) sed -n '2,14s/^# \{0,1\}//p' "$0"; exit 0 ;;
esac
[ -f "$here/aniki-phone.apk" ] || fail "aniki-phone.apk is not here. Download it from the same page as this script and put it beside it."
find_adb
find_phone
echo "Installing"
on install -r "$here/aniki-phone.apk" || fail "The install was refused. If it speaks of signatures, an older test version is still there: copy its backups first, remove it, then try again. On a Samsung phone, Auto Blocker has to be off: Settings, Security and privacy."
along=
if [ -f "$here/aniki-companion.apk" ] && yes "Install the companion as well? It hears notifications and reads text messages, takes out codes, passwords and card numbers, and hands the rest to Aniki and to nobody else."; then
  if on install -r "$here/aniki-companion.apk"; then along=1; else say "The companion was refused. Aniki works without it. If the phone asked something, look at it and run the script once more."; fi
fi
reads=
if [ -f "$here/aniki-reader.apk" ] && yes "Install the reader as well? It reads the text on your screen for Aniki, never password fields, and hands it to nobody else. It stays off until you switch it on."; then
  if on install -r "$here/aniki-reader.apk"; then reads=1; else say "The reader was refused. Aniki works without it. If the phone asked something, look at it and run the script once more."; fi
fi
if yes "Allow it everything it can use now? You can also do that one by one in the app."; then
  for right in ACTIVITY_RECOGNITION BLUETOOTH_CONNECT POST_NOTIFICATIONS READ_CALL_LOG READ_CONTACTS READ_CALENDAR READ_CELL_BROADCASTS ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION ACCESS_BACKGROUND_LOCATION PACKAGE_USAGE_STATS DUMP ACCESS_AMBIENT_LIGHT_STATS; do
    # One that this Android doesn't know is no loss.
    on shell pm grant "$app" "android.permission.$right" >/dev/null 2>&1 || true
  done
  on shell appops set "$app" GET_USAGE_STATS allow
  on shell appops set --uid "$app" MANAGE_EXTERNAL_STORAGE allow >/dev/null 2>&1 || true
  on shell dumpsys deviceidle whitelist "+$app" >/dev/null
  # Or Android stops it after some months in which you don't open it.
  on shell appops set "$app" AUTO_REVOKE_PERMISSIONS_IF_UNUSED ignore >/dev/null 2>&1 || true
  if [ -n "$along" ]; then
    on shell pm grant "$mate" android.permission.READ_SMS >/dev/null 2>&1 || true
    # Android 17 hides some messages from every app but the messages app, and lets its owner allow more only over the cable.
    on shell appops set --uid "$mate" READ_RESTRICTED_MESSAGES allow >/dev/null 2>&1 || true
    # From Android 15 on, Android hides the words of notifications in which it suspects a code, and the companion takes the codes out itself.
    on shell appops set --uid "$mate" RECEIVE_SENSITIVE_NOTIFICATIONS allow >/dev/null 2>&1 || true
    on shell cmd notification allow_listener "$mate/$mate.Ears" >/dev/null 2>&1 || true
    on shell dumpsys deviceidle whitelist "+$mate" >/dev/null
  fi
  if [ -n "$reads" ]; then
    on shell pm grant "$lens" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
    # Only for switching itself on again when you tap Resume.
    on shell pm grant "$lens" android.permission.WRITE_SECURE_SETTINGS >/dev/null 2>&1 || true
    # Without it, Android greys out the reader's switch. Turning that on is left to you.
    on shell appops set "$lens" ACCESS_RESTRICTED_SETTINGS allow >/dev/null 2>&1 || true
    on shell appops set "$lens" AUTO_REVOKE_PERMISSIONS_IF_UNUSED ignore >/dev/null 2>&1 || true
    on shell dumpsys deviceidle whitelist "+$lens" >/dev/null
  fi
fi
on shell am start -n "$app/.MainActivity" >/dev/null
left=Two; [ -z "$reads" ] || left=Three
say "Done. $left things are left:
1. In Aniki, go through what stands under Recorder, Sources, \"To record more\". Health Connect and a few others only take a yes on the phone.
2. Switch Settings, Developer options off again. Some bank apps won't work while they are on, and Aniki doesn't need them any more."
[ -z "$reads" ] || echo "3. If you want the reader: in Aniki, Recorder, Text on the screen."
