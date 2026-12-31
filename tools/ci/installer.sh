#!/bin/bash
# Tries install.sh, with a stand-in for adb that writes down what it is asked to do.
set -u
cd "$(dirname "$0")/../.."
work=$(mktemp -d)
mkdir -p "$work/bin" "$work/app" "$work/home"
cat > "$work/bin/adb" <<END
#!/bin/sh
echo "\$*" >> "$work/adb.txt"
[ "\$*" = devices ] && printf 'List of devices attached\n192.168.1.20:41234\tdevice\nTEST123\tdevice\n'
case "\$*" in *app.aniki.LIST*) printf 'Broadcasting: Intent { act=app.aniki.LIST }\nBroadcast completed: result=0, data="Aniki is recording.\non   screen: Screen"\n' ;; *app.aniki.OFF*) printf 'Broadcast completed: result=0, data="Places is off."\n' ;; esac
exit 0
END
chmod +x "$work/bin/adb"
export PATH="$work/bin:$PATH" ANIKI_HOME="$work/home" ANIKI_YES=1
cp tools/install.sh "$work/app"
bad=0

try() {
  rm -f "$work/adb.txt"; touch "$work/adb.txt"
  said=$(/bin/bash "$work/app/install.sh" "$@" </dev/null 2>&1)
  code=$?
  printf '%s\n' "$said"
}
answers() { # what, the last line it says
  if [ "$code" = 0 ] && [ "$(printf '%s\n' "$said" | tail -1)" = "$2" ]; then echo "ok   $1"; else echo "FAIL $1"; bad=$((bad + 1)); fi
}
expect() { # what, pattern
  if [ "$code" = 0 ] && grep -qE -- "$2" "$work/adb.txt"; then echo "ok   $1"; else echo "FAIL $1"; cat "$work/adb.txt"; bad=$((bad + 1)); fi
}

try
if [ "$code" != 0 ] && [ ! -s "$work/adb.txt" ]; then echo "ok   Without the app beside it, it says so"; else echo "FAIL Without the app beside it, it says so"; bad=$((bad + 1)); fi
touch "$work/app/aniki-phone.apk"
try help
if [ "$code" = 0 ] && [ ! -s "$work/adb.txt" ]; then echo "ok   Asked for something else, it explains itself"; else echo "FAIL Asked for something else, it explains itself"; bad=$((bad + 1)); fi
try
expect "The app goes to the phone, and not to what is there by Wi-Fi" '^-s TEST123 install -r .*/aniki-phone\.apk$'
expect "It is allowed what a cable can allow" 'pm grant app\.aniki android\.permission\.READ_CALENDAR'
expect "Use of apps too" 'GET_USAGE_STATS allow'
expect "And it may run without battery limits" 'whitelist \+app\.aniki'
expect "And it is started" 'am start -n app\.aniki/\.MainActivity'
if ! grep -q companion "$work/adb.txt"; then echo "ok   Without the companion beside it, nothing is said of it"; else echo "FAIL Without the companion beside it, nothing is said of it"; bad=$((bad + 1)); fi
touch "$work/app/aniki-companion.apk"
try
expect "The companion goes along" '^-s TEST123 install -r .*/aniki-companion\.apk$'
expect "And gets the two rights it is there for" 'cmd notification allow_listener app\.aniki\.companion/app\.aniki\.companion\.Ears'
expect "Texts too" 'pm grant app\.aniki\.companion android\.permission\.READ_SMS'
if printf '%s\n' "$said" | grep -q '^Done\. Two things' && ! grep -q 'aniki\.reader' "$work/adb.txt"; then echo "ok   Without the reader beside it, nothing is said of it"; else echo "FAIL Without the reader beside it, nothing is said of it"; bad=$((bad + 1)); fi
touch "$work/app/aniki-reader.apk"
try
answers "The reader is named as a third thing that is left" "3. If you want the reader: in Aniki, Recorder, Text on the screen."
expect "The reader goes along" '^-s TEST123 install -r .*/aniki-reader\.apk$'
expect "It may show its notification" 'pm grant app\.aniki\.reader android\.permission\.POST_NOTIFICATIONS$'
expect "And switch itself on again after a pause" 'pm grant app\.aniki\.reader android\.permission\.WRITE_SECURE_SETTINGS$'
expect "Its switch isn't greyed out" 'appops set app\.aniki\.reader ACCESS_RESTRICTED_SETTINGS allow$'
expect "It isn't stopped for not being opened" 'appops set app\.aniki\.reader AUTO_REVOKE_PERMISSIONS_IF_UNUSED ignore$'
expect "And runs without battery limits" 'whitelist \+app\.aniki\.reader$'
if ! grep -q accessibility "$work/adb.txt"; then echo "ok   It is not switched on (Q7)"; else echo "FAIL It is not switched on (Q7)"; bad=$((bad + 1)); fi
try sources
answers "It lists the sources, line by line" "on   screen: Screen"
try off places
expect "It switches one off" 'am broadcast -a app\.aniki\.OFF -n app\.aniki/\.record\.Switchboard --es source places$'
answers "And says what became of it" "Places is off."
try off 'places; reboot'
if [ "$code" != 0 ] && [ ! -s "$work/adb.txt" ]; then echo "ok   Nothing but a name reaches the phone"; else echo "FAIL Nothing but a name reaches the phone"; bad=$((bad + 1)); fi

# A computer with nothing on it: the script fetches adb by itself.
export PATH="$work/bin:/usr/bin:/bin:/usr/sbin:/sbin"
rm "$work/bin/adb"
ANIKI_DEVICE=NOBODY try
if [ "$code" != 0 ] && [ -x "$work/home/platform-tools/adb" ]; then echo "ok   Without adb it fetches Google's, and says when nobody is there"; else echo "FAIL Without adb it fetches Google's"; bad=$((bad + 1)); fi
rm -rf "$work"
exit "$bad"
