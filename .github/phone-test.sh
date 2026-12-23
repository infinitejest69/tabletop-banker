#!/bin/sh
# Runs the phone tests on the connected device, using apps that are already built.
# Usage: phone-test.sh <app.apk> <tests.apk> <folder for results>
set -eu
package=io.github.infinitejest69.tabletopbanker.debug
mkdir -p "$3"

adb install -r "$1"
adb install -r "$2"
adb logcat -c || true
adb shell am instrument -w "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$3/tests.txt"
adb logcat -d > "$3/logcat.txt"

# The command above succeeds even when a test fails, so look for the line that means all passed.
grep -q '^OK (' "$3/tests.txt"
