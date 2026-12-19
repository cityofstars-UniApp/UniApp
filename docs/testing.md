# Android test guide

Start with the [build setup](development.md). Run these checks from the repository root.

## Local tests

```powershell
.\gradlew.bat :shared:testDebugUnitTest :composeApp:testDebugUnitTest :feature-sample:testDebugUnitTest :feature-capture:testDebugUnitTest :core-credentials:testDebugUnitTest :integration-github:testDebugUnitTest
.\gradlew.bat :composeApp:lintDebug :feature-sample:lintDebug :feature-capture:lintDebug :shared:lintDebug :core-credentials:lintDebug :integration-github:lintDebug
```

The [registry suite](../android/shared/src/test/java/com/cityofstars/uniapp/shared/SubAppRegistryTest.kt) covers an empty list, a snapshot of one entry, duplicate IDs and routes, the reserved home route and blank metadata. The app runs the [Compose tests](../android/composeApp/src/uiTest/java/com/cityofstars/uniapp/NavigationTest.kt) with Robolectric. The [host build script](../android/composeApp/build.gradle.kts) assigns the same UI sources to `testDebug` and `androidTest`.

Local results are under `android/<module>/build/reports/tests/testDebugUnitTest/index.html`. Check `android/<module>/build/reports/lint-results-debug.html` for lint findings.

The Capture JVM and Robolectric suites cover crop geometry, Room persistence and rollback, pending and trash transitions, file cleanup, and the record screens. The host Robolectric suite covers retention settings and the merged app manifest's backup and permission behavior.

Run the Capture push tests to verify the payload, batch outcomes, pending-list controls and feedback, and the call through the real GitHub adapter. The combination test uses fake credentials and an interceptor that checks the fixed production URL before sending the request to a loopback MockWebServer.

```powershell
.\gradlew.bat :feature-capture:testDebugUnitTest --tests '*PushServiceTest' --tests '*PushGitHubIntegrationTest' --tests '*RecordScreensTest'
```

The GitHub adapter suite uses a loopback MockWebServer and fake credentials to check request counts, protocol, result mapping and cancellation. An interceptor supplies offline responses for the production endpoint test. The host JVM and Robolectric tests cover save ordering, asynchronous status updates, storage failures, stale validation, and the masked Settings UI. The credential store unit tests exercise status and persistence behavior using ordinary preferences.

## Device tests

[Prepare a test device](development/environment.md#prepare-a-test-device). With one emulator or phone online, run the connected suite. Its report is at `android/composeApp/build/reports/androidTests/connected/debug/index.html`.

```powershell
.\gradlew.bat :composeApp:connectedDebugAndroidTest
```

AndroidJUnitRunner runs the same navigation cases on Android. They verify Sample followed by Capture in the production assembly, Sample return via the page button or system Back, the Capture control route, and guidance with no actions for an empty assembly.

The [encrypted credential factory test](../android/core-credentials/src/androidTest/java/com/cityofstars/uniapp/credentials/EncryptedCredentialStoreTest.kt) uses the library instrumentation APK and a fake token to check the Android Keystore key, encrypted preferences file and round trip. With only the intended emulator online or its serial selected via `ANDROID_SERIAL`, run `.\gradlew.bat :core-credentials:connectedDebugAndroidTest` from the repository root. The test covers the backing filename used by the backup exclusions. Device-transfer behavior is a separate check.

## Manual acceptance

1. Install the Debug APK on a physical device. Disconnect networking and cold start UniApp.
2. Check that the English home screen shows Sample followed by Capture with icons and available statuses.
3. Open Sample. Check the loaded message and use Back to return. Repeat with system Back.
4. Switch system light and dark themes. Repeat the flow and check text contrast and layout.
5. Record the device, Android version, results and any skipped steps. Keep emulator and physical device results separate.
