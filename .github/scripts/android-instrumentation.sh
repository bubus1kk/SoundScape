#!/bin/sh
set -eu
cd SoundScapeApp
diagnostics="$PWD/build/instrumentation-diagnostics"
mkdir -p "$diagnostics"

adb shell '
  getprop ro.build.version.sdk
  getprop ro.product.cpu.abi
  wm size
  wm density
  settings get global window_animation_scale
  settings get global transition_animation_scale
  settings get global animator_duration_scale
' > "$diagnostics/device.txt"

snapshot() {
    {
        date -u
        adb shell dumpsys window | grep -E 'mCurrentFocus=|mFocusedApp=|mShowingLockscreen=|mInputMethodTarget='
        adb shell dumpsys activity activities | grep -E 'topResumedActivity=|mResumedActivity:'
        adb shell dumpsys power | grep 'mWakefulness='
        adb shell dumpsys window policy | grep -E 'showing=|occluded=|mAwake='
        adb shell dumpsys input_method | grep -E 'mInputShown=|mShowRequested='
    } > "$diagnostics/$1.txt"
}

status=1
if python3 ../.github/scripts/await-launcher.py; then
    snapshot ready || :
    (
        adb logcat -T 1 -m 1 -v threadtime -e 'failed: ' TestRunner:E '*:S' > "$diagnostics/first-error.txt" &
        reader=$!
        trap 'kill "$reader" 2>/dev/null || :; exit 0' TERM
        if wait "$reader"; then
            snapshot first-error-state || :
        fi
    ) &
    watcher=$!
    status=0
    sh ./gradlew :core:database:connectedDebugAndroidTest :core:data:connectedDebugAndroidTest \
        :app:connectedDebugAndroidTest --max-workers=1 --no-daemon || status=$?
    kill "$watcher" 2>/dev/null || :
    if [ "$status" -eq 0 ]; then exit 0; fi
fi

# Diagnostics run while the emulator is still alive. Preserve the Gradle failure status.
adb logcat -d -b main -b system -b crash -v threadtime > "$diagnostics/logcat.txt" 2>&1 || :
adb shell dumpsys audio > "$diagnostics/audio.txt" 2>&1 || :
adb shell dumpsys media.audio_flinger > "$diagnostics/audio-flinger.txt" 2>&1 || :
adb shell dumpsys window > "$diagnostics/window.txt" 2>&1 || :
adb exec-out screencap -p > "$diagnostics/screen.png" || :
adb shell uiautomator dump /data/local/tmp/soundscape-ci-window.xml > "$diagnostics/ui-dump.log" 2>&1 &&
    adb pull /data/local/tmp/soundscape-ci-window.xml "$diagnostics/window.xml" >> "$diagnostics/ui-dump.log" 2>&1 || :
exit "$status"
