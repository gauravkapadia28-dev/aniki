#!/usr/bin/env bash
# For a cloud environment at claude.ai/code. It puts Android's build tools in place and fetches the libraries, so that a
# session can compile the apps and run the unit tests by itself. The simulated phones stay on GitHub, because a session
# has no access to the processor's virtual machines.
#
# In the environment's settings:
#   Network access   Limited, with "Allow package managers" on, and dl.google.com among the allowed domains
#   Variables        ANDROID_HOME=/opt/android-sdk
#   Setup script     this file
#
# It must not fail, or no session starts. What it could not do, it says at the end and in /opt/android-sdk/setup.log.
SDK=/opt/android-sdk
TOOLS=https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip
mkdir -p "$SDK"
exec > >(tee "$SDK/setup.log") 2>&1
export ANDROID_HOME=$SDK
trouble=0
say() { echo "$(date +%T) $*"; }

if [ ! -x "$SDK/cmdline-tools/latest/bin/sdkmanager" ]; then
  say "Android's tools"
  zip=$(mktemp) && curl -fsSL --retry 3 -o "$zip" "$TOOLS" && rm -rf "$SDK/cmdline-tools" "$SDK/unpacked" && mkdir -p "$SDK/unpacked" "$SDK/cmdline-tools" &&
    (cd "$SDK/unpacked" && jar xf "$zip" 2>/dev/null || python3 -m zipfile -e "$zip" "$SDK/unpacked") && mv "$SDK/unpacked/cmdline-tools" "$SDK/cmdline-tools/latest" && chmod +x "$SDK"/cmdline-tools/latest/bin/* || trouble=1
  rm -rf "$zip" "$SDK/unpacked"
fi
say "The platform"
yes 2>/dev/null | "$SDK/cmdline-tools/latest/bin/sdkmanager" --licenses > /dev/null 2>&1
"$SDK/cmdline-tools/latest/bin/sdkmanager" "platforms;android-35" "build-tools;34.0.0" "platform-tools" > /dev/null || trouble=1

# The libraries are kept with the environment, so that the first compile of each session doesn't wait for them. This
# clone is only for that. While the repository is private it may not work here, and then the first session fetches them.
say "The libraries"
warm=$(mktemp -d)
home=https://github.com/gauravkapadia28-dev/aniki
if git clone -q --depth 1 --branch build-4 "$home" "$warm/aniki" || git clone -q --depth 1 "$home" "$warm/aniki"; then
  cd "$warm/aniki" && timeout 200 gradle --no-daemon -q :phone:compileReleaseUnitTestKotlin || say "not all of them, the first compile fetches the rest"
fi
cd / && rm -rf "$warm"
[ "$trouble" = 0 ] && say "Ready: gradle :core:test :engine:test :store:testDebugUnitTest :record:testDebugUnitTest :phone:testDebugUnitTest :phone:lintRelease" || say "Something is missing. Is dl.google.com among the allowed domains?"
exit 0
