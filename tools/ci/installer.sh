#!/bin/bash
# Tries install.sh, with a stand-in for adb that writes down what it is asked to do.
set -u
cd "$(dirname "$0")/../.."
work=$(mktemp -d)
mkdir -p "$work/bin" "$work/app" "$work/home" "$work/kit/com/example"
cat > "$work/bin/adb" <<END
#!/bin/sh
echo "\$*" >> "$work/adb.txt"
case "\$*" in
  devices) printf 'List of devices attached\nTEST123\tdevice\n192.168.1.20:41234\tdevice\n' ;;
  *"find /sdcard/"*) echo /sdcard/Aniki/aniki-3f2a-2026-12-22-1.db.gz ;;
esac
END
chmod +x "$work/bin/adb"
export PATH="$work/bin:$PATH" ANIKI_HOME="$work/home" ANIKI_YES=1
cp tools/install.sh "$work/app"
touch "$work/app/aniki-phone.apk" "$work/app/aniki-watch.apk"
# A kit with one empty class, packed the way Samsung packs the real one.
echo 'package com.example; public class Empty {}' > "$work/kit/com/example/Empty.java"
(cd "$work/kit" && javac --release 11 com/example/Empty.java && zip -q classes.jar com/example/Empty.class && zip -q samsung-health-sensor-api.aar classes.jar && zip -q "$work/app/kit.zip" samsung-health-sensor-api.aar)
bad=0

try() {
  rm -f "$work/adb.txt"; touch "$work/adb.txt"
  /bin/bash "$work/app/install.sh" "$@" </dev/null
  code=$?
}
expect() { # what, pattern
  if [ "$code" = 0 ] && grep -qE -- "$2" "$work/adb.txt"; then echo "ok   $1"; else echo "FAIL $1"; cat "$work/adb.txt"; bad=$((bad + 1)); fi
}

try
if [ "$code" = 0 ] && [ ! -s "$work/adb.txt" ]; then echo "ok   Without a word it explains itself"; else echo "FAIL Without a word it explains itself"; bad=$((bad + 1)); fi
try phone
expect "The phone app goes to the phone" '^-s TEST123 install -r .*/aniki-phone\.apk$'
expect "It is allowed what a cable can allow" 'pm grant app\.aniki android\.permission\.READ_CALENDAR'
expect "Use of apps too" 'GET_USAGE_STATS allow'
expect "And it may run without battery limits" 'whitelist \+app\.aniki'
expect "And it is started" 'am start -n app\.aniki/\.MainActivity'
try watch
expect "The watch app goes to the watch" '^-s 192\.168\.1\.20:41234 install -r .*/aniki-watch\.apk$'
try kit "$work/app/kit.zip"
expect "A kit is translated and sent" 'push .*/kit\.jar /sdcard/Android/data/app\.aniki/files/kit\.jar'
try backup "$work/copies"
expect "Backup files are fetched" 'pull /sdcard/Aniki/aniki-3f2a-2026-12-22-1\.db\.gz'

# A computer with nothing on it: the script fetches Java and adb by itself.
printf '#!/bin/sh\necho "Unable to locate a Java Runtime." >&2\nexit 1\n' > "$work/bin/java"
chmod +x "$work/bin/java"
try kit "$work/app/kit.zip"
expect "Without Java it fetches one" 'push .*/kit\.jar /sdcard/Android/data/app\.aniki/files/kit\.jar'
[ -n "$(find "$work/home/java" -name java -type f 2>/dev/null)" ] || { echo "FAIL Java was not fetched"; bad=$((bad + 1)); }
export PATH="$work/bin:/usr/bin:/bin:/usr/sbin:/sbin"
rm "$work/bin/adb"
ANIKI_DEVICE=NOBODY try phone
if [ "$code" != 0 ] && [ -x "$work/home/platform-tools/adb" ]; then echo "ok   Without adb it fetches Google's, and says when nobody is there"; else echo "FAIL Without adb it fetches Google's"; bad=$((bad + 1)); fi
rm -rf "$work"
exit "$bad"
