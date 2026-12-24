#!/usr/bin/env bash
# Runs the emulator tests in CI (.github/workflows/android.yml), or another Gradle task that needs the emulator ($TASK,
# .github/workflows/baseline-profile.yml). Arguments go to Gradle.
set -euo pipefail

python3 tools/ci/proxy.py 8899 &
proxy=$!
trap 'kill $proxy' EXIT

# Over adb, so it works whatever state the emulator's own network is in.
adb reverse tcp:8899 tcp:8899
adb shell settings put global http_proxy 127.0.0.1:8899
adb shell settings put secure location_mode 3
adb shell settings put global hide_error_dialogs 1
# Without this Android calls the network offline, because its own check cannot get out.
adb shell settings put global captive_portal_mode 0
adb shell svc wifi enable; adb shell svc data enable

online() { adb shell dumpsys connectivity | grep -qE "Active default network: [0-9]+"; }
for i in $(seq 1 30); do online && break; sleep 2; done
echo "== network"
adb shell dumpsys connectivity | grep -E "Active default network|NetworkAgentInfo\{" | cut -c1-300 || true
adb shell ip -brief addr || true
echo "== through the proxy"
request='CONNECT tiles.openfreemap.org:443 HTTP/1.1\r\n\r\n'
adb shell "printf '$request' | timeout 10 nc 127.0.0.1 8899 | head -1" || true

adb shell logcat -G 16M || true
adb shell logcat -c || true

code=0
./gradlew --build-cache --stacktrace "${TASK:-:app:connectedDebugAndroidTest}" \
  -Pandroid.testInstrumentationRunnerArguments.requireRoutingTiles=true \
  -Pandroid.testInstrumentationRunnerArguments.requireInternet=true "$@" || code=$?
adb logcat -d > emulator-log.txt || true
exit $code
