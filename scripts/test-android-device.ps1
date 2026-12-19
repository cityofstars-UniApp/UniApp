#Requires -Version 7.3
[CmdletBinding()]
param(
    [switch]$InstallSdk,
    [switch]$CreateOnly
)

function Assert-CaptureDeviceResults([string]$ResultDirectory) {
    if (!(Test-Path -LiteralPath $ResultDirectory -PathType Container)) {
        throw "Missing connected test results at $ResultDirectory."
    }
    $testCases = foreach ($report in Get-ChildItem -LiteralPath $ResultDirectory -Filter 'TEST-*.xml' -File) {
        [xml]$result = Get-Content -LiteralPath $report.FullName -Raw
        $result.SelectNodes('/testsuite/testcase[@classname="com.cityofstars.uniapp.CaptureDeviceTest"]')
    }
    foreach ($method in 'savesNativeTextAndReopensItsScreenshot', 'savesManualRegionOcrAndReopensItsScreenshot') {
        $methodResults = @($testCases | Where-Object { $_.GetAttribute('name') -ceq $method })
        if ($methodResults.Count -ne 1) {
            throw "Expected one connected result for CaptureDeviceTest.$method, found $($methodResults.Count) in $ResultDirectory."
        }
        $outcome = $methodResults[0].SelectSingleNode('skipped | failure | error')
        if ($null -ne $outcome) {
            throw "CaptureDeviceTest.$method did not pass (JUnit $($outcome.LocalName)). See $ResultDirectory."
        }
        Write-Host "Verified CaptureDeviceTest.$method passed."
    }
}

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$deviceProfile = Import-PowerShellDataFile "$PSScriptRoot/android-device-profile.psd1"
$root = Split-Path -Parent $PSScriptRoot
if (!$env:ANDROID_HOME -or !$env:JAVA_HOME) {
    throw 'Set ANDROID_HOME and JAVA_HOME (JDK 17) before running this script.'
}

$exe = if ($IsWindows) { '.exe' } else { '' }
$bat = if ($IsWindows) { '.bat' } else { '' }
$sdkBin = "$env:ANDROID_HOME/cmdline-tools/latest/bin"
$sdkmanager = "$sdkBin/sdkmanager$bat"
$avdmanager = "$sdkBin/avdmanager$bat"
$adb = "$env:ANDROID_HOME/platform-tools/adb$exe"
$emulator = "$env:ANDROID_HOME/emulator/emulator$exe"
$platform = "android-$($deviceProfile.ApiLevel)"
$image = "system-images;$platform;$($deviceProfile.ImageVariant);$($deviceProfile.Abi)"
$logs = New-Item -ItemType Directory -Force "$root/build/device-tests"
$previousAvdHome = $env:ANDROID_AVD_HOME
$previousSerial = $env:ANDROID_SERIAL
$env:ANDROID_AVD_HOME = (New-Item -ItemType Directory -Force "$root/build/device-avd").FullName
$port = 5554
$serial = "emulator-$port"
$process = $null

Push-Location $root
try {
    if ($InstallSdk) {
        & $sdkmanager 'platform-tools' 'emulator' "platforms;$platform" "build-tools;$($deviceProfile.BuildTools)" $image
    }
    & {
        & "$env:JAVA_HOME/bin/java$exe" -version 2>&1
        "Android SDK command-line tools: $(& $sdkmanager --version)"
        & $adb version
        & $emulator -version 2>&1
        $imageDirectory = $image.Replace(';', '/')
        foreach ($package in "platforms/$platform", "build-tools/$($deviceProfile.BuildTools)", $imageDirectory) {
            $package
            Get-Content "$env:ANDROID_HOME/$package/source.properties" |
                Where-Object { $_ -match '^Pkg\.(Desc|Revision)\s*=' }
        }
    } | ForEach-Object { $_.ToString() } | Tee-Object -FilePath "$logs/toolchain.txt"
    if (!$CreateOnly) {
        & $emulator -accel-check
        if ((& $adb devices) -match "^$serial\s") {
            throw "$serial is already in use. Close that emulator before starting svc_test."
        }
    }

    'no' | & $avdmanager create avd --force --name $deviceProfile.AvdName --package $image --device $deviceProfile.Device
    $config = Join-Path $env:ANDROID_AVD_HOME "$($deviceProfile.AvdName).avd/config.ini"
    $hardwareKeys = ($deviceProfile.Hardware.Keys | ForEach-Object { [regex]::Escape($_) }) -join '|'
    $ini = (Get-Content $config) | Where-Object { $_ -notmatch "^(?:$hardwareKeys)\s*=" }
    @($ini) + @($deviceProfile.Hardware.GetEnumerator() | ForEach-Object { "$($_.Key)=$($_.Value)" }) |
        Set-Content -Encoding utf8 $config
    if ($CreateOnly) { return }

    $env:ANDROID_SERIAL = $serial
    $options = @{
        FilePath = $emulator
        ArgumentList = @('-avd', $deviceProfile.AvdName, '-port', $port, '-wipe-data') + $deviceProfile.BootFlags
        RedirectStandardOutput = "$logs/emulator.log"
        RedirectStandardError = "$logs/emulator-stderr.log"
        PassThru = $true
    }
    if ($IsWindows) { $options.WindowStyle = 'Hidden' }
    $process = Start-Process @options
    $deadline = [Diagnostics.Stopwatch]::StartNew()
    while ($true) {
        if ($process.HasExited) { throw "Emulator exited with code $($process.ExitCode). See $logs." }
        if ($deadline.Elapsed.TotalMinutes -ge 5) { throw "Emulator did not become ready. See $logs." }
        $probe = & {
            $PSNativeCommandUseErrorActionPreference = $false
            & $adb shell 'getprop sys.boot_completed; cmd package path android' 2>$null
        }
        if (($probe -contains '1') -and ($probe -match '^package:')) { break }
        Start-Sleep -Seconds 2
    }

    & {
        & $adb shell wm size
        & $adb shell wm density
        & $adb shell getprop ro.build.fingerprint
    } | Tee-Object -FilePath "$logs/toolchain.txt" -Append
    & $adb shell input keyevent KEYCODE_WAKEUP
    & $adb shell wm dismiss-keyguard
    & $adb shell svc power stayon true
    & $adb shell cmd connectivity airplane-mode enable
    & $adb shell svc wifi disable
    foreach ($scale in 'window_animation_scale', 'transition_animation_scale', 'animator_duration_scale') {
        & $adb shell settings put global $scale 0
    }

    $tasks = @(':composeApp:connectedDebugAndroidTest', ':core-credentials:connectedDebugAndroidTest')
    $arguments = @('--console=plain', '--no-daemon', '--continue',
        '-Pandroid.testInstrumentationRunnerArguments.captureDevice=true') + $tasks
    $captureResults = "$root/android/composeApp/build/outputs/androidTest-results/connected/debug"
    # Only a report from this run can prove the tests executed.
    if (Test-Path -LiteralPath $captureResults -PathType Container) {
        Get-ChildItem -LiteralPath $captureResults -Filter 'TEST-*.xml' -File |
            ForEach-Object { Remove-Item -LiteralPath $_.FullName }
    }
    if ($IsWindows) { & .\gradlew.bat @arguments } else { & bash ./gradlew @arguments }
    Assert-CaptureDeviceResults $captureResults
} finally {
    try {
        if ($null -ne $process) {
            $PSNativeCommandUseErrorActionPreference = $false
            try {
                & $adb logcat -d -v threadtime 2>&1 | Out-File "$logs/logcat.txt"
                & $adb pull /sdcard/Download/uniapp-device-failures "$logs" 2>$null
            } finally {
                if (!$process.HasExited) {
                    & $adb emu kill 2>$null
                    if (!$process.WaitForExit(15000)) {
                        $process.Kill($true)
                        $process.WaitForExit()
                    }
                }
                $process.Dispose()
            }
        }
    } finally {
        $env:ANDROID_SERIAL = $previousSerial
        $env:ANDROID_AVD_HOME = $previousAvdHome
        Pop-Location
    }
}
