#!/usr/bin/env bash
# Runs the emulator tests in CI (.github/workflows/android.yml). Arguments go to Gradle.
set -euo pipefail

python3 tools/ci/proxy.py 8899 &
proxy=$!
trap 'kill $proxy' EXIT
adb shell settings put global captive_portal_mode 0
adb shell settings put global http_proxy 10.0.2.2:8899
adb shell settings put secure location_mode 3
# The network is judged when it connects: reconnect so it counts as online.
adb shell svc wifi disable; adb shell svc data disable; sleep 2
adb shell svc wifi enable; adb shell svc data enable; sleep 8
adb shell logcat -c || true

code=0
./gradlew --build-cache --stacktrace connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.requireRoutingTiles=true \
  -Pandroid.testInstrumentationRunnerArguments.requireInternet=true "$@" || code=$?
adb logcat -d > emulator-log.txt || true
exit $code
