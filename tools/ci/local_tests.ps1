<#
  The emulator tests of CI on this Windows PC (README.md, "Testing on this PC").
    tools\ci\local_tests.ps1                                    all of them
    tools\ci\local_tests.ps1 -Tests CarMapOpensTest             one class, or Class#test, several with commas
  Needs the SDK packages "emulator" and "system-images/android-35/google_apis/x86_64" and an emulator named waypoint_pixel_8.
#>
param([string]$Tests = "", [string]$Gradle = "$PSScriptRoot\..\..\gradlew.bat")
$root = Resolve-Path "$PSScriptRoot\..\.."
$line = Get-Content "$root\local.properties" -ErrorAction Ignore | Where-Object { $_ -match '^sdk\.dir=' }
$sdk = if ($line) { $line.Substring(8).Replace('\:', ':').Replace('\\', '\') } else { $env:ANDROID_HOME }
$adb = "$sdk\platform-tools\adb.exe"

# Only what this script starts is stopped again at the end.
$emulator = $null
if (-not ((& $adb devices) -match '^emulator-\d+\s+device')) {
    $emulator = Start-Process "$sdk\emulator\emulator.exe" "-avd waypoint_pixel_8 -no-window -gpu host -no-audio -no-boot-anim -camera-back none -memory 3072 -no-snapshot-save" -PassThru -WindowStyle Hidden
}
$proxy = Start-Process python "`"$root\tools\ci\proxy.py`" 8899" -PassThru -WindowStyle Hidden
$code = 1
try {
    $until = (Get-Date).AddMinutes(6)
    while ("$(& $adb -e shell getprop sys.boot_completed 2>$null)".Trim() -ne "1") {
        if ((Get-Date) -gt $until) { throw "the emulator did not start" }
        Start-Sleep 3
    }
    & $adb -e reverse tcp:8899 tcp:8899 | Out-Null
    foreach ($s in "settings put global http_proxy 127.0.0.1:8899", "settings put secure location_mode 3", "settings put global hide_error_dialogs 1",
        "settings put global captive_portal_mode 0", "settings put global window_animation_scale 0", "settings put global transition_animation_scale 0",
        "settings put global animator_duration_scale 0", "logcat -G 16M", "logcat -c") { & $adb -e shell $s | Out-Null }
    $more = @("-Pandroid.testInstrumentationRunnerArguments.requireInternet=true")
    if ($Tests) {
        $names = ($Tests -split "," | ForEach-Object { "io.github.jeelnadaa.waypoint." + $_.Trim() }) -join ","
        $more += "-Pandroid.testInstrumentationRunnerArguments.class=$names"
    }
    & $Gradle -p $root --console=plain -q :app:connectedDebugAndroidTest @more
    $code = $LASTEXITCODE
    & $adb -e logcat -d | Out-File "$root\build\emulator-log.txt" -Encoding utf8
} finally {
    Stop-Process -Id $proxy.Id -ErrorAction Ignore
    if ($emulator) { & $adb -e emu kill | Out-Null }
}
"exit $code, log in build\emulator-log.txt, pictures in app\build\outputs\connected_android_test_additional_output"
exit $code
