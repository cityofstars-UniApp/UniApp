# Android test guide

Start with the [build setup](development.md). Run these checks from the repository root.

## Local tests

```powershell
.\gradlew.bat :shared:testDebugUnitTest :composeApp:testDebugUnitTest :feature-sample:testDebugUnitTest :feature-capture:testDebugUnitTest :feature-webview:testDebugUnitTest :core-credentials:testDebugUnitTest :integration-github:testDebugUnitTest :integration-llm:testDebugUnitTest
.\gradlew.bat :composeApp:lintDebug :feature-sample:lintDebug :feature-capture:lintDebug :feature-webview:lintDebug :shared:lintDebug :core-credentials:lintDebug :integration-github:lintDebug :integration-llm:lintDebug
```

The [registry suite](../android/shared/src/test/java/com/cityofstars/uniapp/shared/SubAppRegistryTest.kt) covers an empty list, a snapshot of one entry, duplicate IDs and routes, the reserved home route and blank metadata. The app runs the [Compose tests](../android/composeApp/src/uiTest/java/com/cityofstars/uniapp/NavigationTest.kt) with Robolectric. The [host build script](../android/composeApp/build.gradle.kts) assigns the same UI sources to `testDebug` and `androidTest`.

Local results are under `android/<module>/build/reports/tests/testDebugUnitTest/index.html`. Check `android/<module>/build/reports/lint-results-debug.html` for lint findings.

The Capture JVM and Robolectric suites cover crop geometry, Room persistence and rollback, pending and trash transitions, file cleanup, and the record screens. The host Robolectric suite covers retention settings and the merged app manifest's backup and permission behavior.

Run the Capture push tests to verify the payload, batch outcomes, pending-list controls and feedback, and the call through the real GitHub adapter. The combination test uses fake credentials and an interceptor that checks the fixed production URL before sending the request to a loopback MockWebServer.

```powershell
.\gradlew.bat :feature-capture:testDebugUnitTest --tests '*PushServiceTest' --tests '*PushGitHubIntegrationTest' --tests '*RecordScreensTest'
```

The GitHub adapter suite uses a loopback MockWebServer and fake credentials to check request counts, protocol, result mapping and cancellation. An interceptor supplies offline responses for the production endpoint test. The host JVM and Robolectric tests cover save ordering, asynchronous status updates, storage failures, stale validation, and the masked Settings UI. The credential store unit tests exercise status and persistence behavior using ordinary preferences.

The OpenCode Go adapter suite uses a loopback MockWebServer and fake credentials to verify usage, model catalog filtering, chat payloads, cancellation and request counts. The Capture and host suites cover Ask AI lifecycle and Settings with injected fakes. The live OpenCode Go emulator smoke is a separate manual check.

## Device tests

[Prepare a test device](development/environment.md#prepare-a-test-device). From the repository root, run the same device lane used by the standalone [Android device tests workflow](../.github/workflows/android-device-tests.yml).

```powershell
./scripts/test-android-device.ps1
```

In GitHub Actions, choose **Android device tests** and **Run workflow** once the workflow is present on the default branch. The manual run uses an Ubuntu 24.04 x64 runner and runs independently of **CI All** and merge checks.

The lane runs `:composeApp:connectedDebugAndroidTest` and `:core-credentials:connectedDebugAndroidTest` on the same emulator. AndroidJUnitRunner repeats the shared Robolectric navigation cases on Android. The [Capture device cases](../android/composeApp/src/androidTest/java/com/cityofstars/uniapp/CaptureDeviceTest.kt) exercise Android accessibility and overlay permissions, the actual floating shortcut and screenshot capture, native text selection, and bundled OCR on a dragged region. Each case opens a fresh Debug fixture, verifies the saved Room row and private PNG, and reopens the sentence and screenshot from Records. The cases clear Capture records and screenshots between runs on the disposable emulator.

The harness sets the `captureDevice` instrumentation argument to enable the two Capture cases. Running the connected tasks directly without that argument runs the existing navigation and credential coverage. The [encrypted credential factory test](../android/core-credentials/src/androidTest/java/com/cityofstars/uniapp/credentials/EncryptedCredentialStoreTest.kt) uses a fake token to check Keystore, the backing filename used by the backup exclusions, and the encrypted preference round trip. Capture uses the local fixture and offline OCR. Device transfer is a separate manual check.

Look for the following evidence locally and in the Actions artifact named `android-device-tests-<attempt>`. The Actions job log also records emulator and SDK versions.

| Evidence | Location |
| --- | --- |
| Connected HTML reports | `android/<module>/build/reports/androidTests/connected/debug/index.html` |
| Connected XML | `android/<module>/build/outputs/androidTest-results/connected/debug/` |
| Emulator stdout, stderr and device logcat | `build/device-tests/` |
| Capture failure screenshots | `build/device-tests/uniapp-device-failures/` |

### SentenceVocab emulator acceptance

Prepare the disposable AVD with `./scripts/test-android-device.ps1 -CreateOnly`. Set `ANDROID_AVD_HOME` to the worktree's `build/device-avd` in the current shell and boot `svc_test` with a visible window, audio and network access. Use this separate run for live acceptance because the connected Capture lane disables networking.

1. Install and launch the [Debug APK](development.md). Open **SentenceVocab**, wait for the page, select a library and complete one learning action.
2. Return home, re-enter SentenceVocab and relaunch UniApp to check that visible progress persists.
3. On the disposable emulator, disable networking, enter the route and check the offline error. Restore networking and tap **Retry** to check recovery.
4. Record the emulator, Android and system WebView versions, the visible result and any unverified steps separately from the JVM results.

## Manual acceptance

1. Install the Debug APK on a physical device. Disconnect networking and cold start UniApp.
2. Check that the English home screen shows Sample, Capture and SentenceVocab with icons and available statuses.
3. Open Sample. Check the loaded message and use Back to return. Repeat with system Back.
4. Switch system light and dark themes. Repeat the flow and check text contrast and layout.
5. Record the device, Android version, results and any skipped steps. Keep emulator and physical device results separate.
