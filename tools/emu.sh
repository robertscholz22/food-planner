#!/usr/bin/env bash
# Two headless Android emulators for tests: tools/emu.sh up 1|2, down 1|2. Number 2 is this app's own AVD.
set -euo pipefail
export ANDROID_HOME=${ANDROID_HOME:-$HOME/android-sdk} JAVA_HOME=${JAVA_HOME:-$HOME/jdk/current}
N=${2:-1}; PORT=$((5552 + 2 * N)); ADB="$ANDROID_HOME/platform-tools/adb -s emulator-$PORT"
AVD=$([ "$N" = 1 ] && echo "${AVD1:-myhealth_api35}" || echo foodplanner_2)
up() { $ADB shell getprop sys.boot_completed 2>/dev/null | grep -q 1; }
case "${1:-}" in
  up)
    up && { echo "already up"; exit 0; }
    [ -d "$HOME/.android/avd/$AVD.avd" ] || echo no | "$ANDROID_HOME/cmdline-tools/latest-2/bin/avdmanager" create avd -n "$AVD" -k "system-images;android-35;google_apis;x86_64" -d pixel_7a >/dev/null
    nohup setsid "$ANDROID_HOME/emulator/emulator" -avd "$AVD" -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot -memory 2048 -port "$PORT" >/dev/null 2>&1 &
    for _ in $(seq 100); do up && break; sleep 2; done; up
    for s in window_animation_scale transition_animation_scale animator_duration_scale; do $ADB shell settings put global $s 0; done
    echo "emulator-$PORT up" ;;
  down) $ADB emu kill ;;
  *) sed -n 2p "$0" ;;
esac
