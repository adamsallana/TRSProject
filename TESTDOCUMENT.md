# Running the Tests

The Android app has two kinds of tests:

| Kind | Folder | Needs a device? | Time |
|---|---|---|---|
| **Unit tests** (11) | `android/app/src/test/` | No | ~1 min |
| **Integration tests** (18) | `android/app/src/androidTest/` | Yes, an emulator or phone | ~2–4 min first run, ~1–2 min after |

The integration tests never contact the real Supabase project or the Render server. Each test starts a
fake backend on the device (OkHttp `MockWebServer`), so you **don't need API keys, an account or an
internet connection** to run them.

## 1. One-time setup

1. Install **Android Studio** (latest stable). It comes with the JDK and Android SDK the build needs.
2. Clone the repo and open the **`android/`** folder in Android Studio (not the repo root). Let the
   Gradle sync finish.
3. **For integration tests only:** create an emulator in **Device Manager** (any phone, API 26 or
   newer; a recent API such as 35 or 36 is recommended) and start it. A physical phone with USB
   debugging on also works.
   - Keep the emulator **unlocked and on screen** while tests run.

All commands below are run from the **`android/`** folder:

```
cd TRSProject/android
```

On **Mac/Linux** use `./gradlew`; on **Windows** use `.\gradlew.bat`. The examples use `./gradlew`.

## 2. What each test section covers

| Section | Test class | What it checks |
|---|---|---|
| 1. Auth → backend | `AuthIntegrationTest` | Register/login send the correct request; success goes to Home; 401, bad credentials, a rejected sign-up or a 503 show an error on the Auth screen, without leaking request details or the API key |
| 2. Call state → transcription | `CallTranscriptionIntegrationTest` (3 tests) | When a call starts, the captions connection opens and the mic streams to the server; Mute stops the mic stream; ending the call closes both connections, releases the mic and sends the hang-up request |
| 3. Transcription → UI | `CallTranscriptionIntegrationTest` (2 tests) | Partial results update the same live caption in place; final results are added to the transcript |
| 4. Network errors → message | `NetworkErrorIntegrationTest` | When placing a call fails with a 503, a timeout or a malformed response, "Call failed" shows and the app leaves the call screen without crashing |
| 5. Settings → captions | `CaptionSettingsIntegrationTest` | A saved caption size changes how captions look on a call, and is still applied after a restart |
| Unit tests | `AuthErrorUnitTest`, `TranscriptionDeduplicationUnitTest` | Credential checks, caption merging and de-duplication, caption preference defaults |

## 3. Run everything

```
./gradlew testDebugUnitTest                  # unit tests (no device)
./gradlew :app:connectedDebugAndroidTest     # integration tests (emulator running)
```

## 4. Run one section

Integration tests (emulator running). **Keep the quotes**; PowerShell needs them.

```
# 1. Auth -> backend
./gradlew :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.trsproject.android.AuthIntegrationTest"

# 2. Call state -> transcription
./gradlew :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.trsproject.android.CallTranscriptionIntegrationTest#activeCall_startsTranscription,com.trsproject.android.CallTranscriptionIntegrationTest#hold_pausesTranscription,com.trsproject.android.CallTranscriptionIntegrationTest#endCall_stopsTranscriptionAndReleasesMic"

# 3. Transcription -> UI
./gradlew :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.trsproject.android.CallTranscriptionIntegrationTest#partialResults_updateLiveCaption,com.trsproject.android.CallTranscriptionIntegrationTest#finalResults_areAddedToTranscript"

# 4. Network errors
./gradlew :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.trsproject.android.NetworkErrorIntegrationTest"

# 5. Settings -> captions
./gradlew :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.trsproject.android.CaptionSettingsIntegrationTest"
```

Unit tests:

```
./gradlew testDebugUnitTest --tests "com.trsproject.android.AuthErrorUnitTest"
./gradlew testDebugUnitTest --tests "com.trsproject.android.TranscriptionDeduplicationUnitTest"
```

## 5. Run a single test

Add `#methodName` after the class name:

```
./gradlew :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.trsproject.android.AuthIntegrationTest#login_401_showsErrorOnAuthScreen"
./gradlew testDebugUnitTest --tests "com.trsproject.android.TranscriptionDeduplicationUnitTest.mergeCaption_newUtteranceAppends"
```

## 6. Running from Android Studio (no terminal)

Open a test file and click the green ▶ in the gutter next to the class (runs the whole file) or next
to a `@Test` method (runs one test). Right-click the `androidTest` or `test` folder and choose
**Run 'Tests in ...'** to run all of them. Integration tests run on the emulator selected in the toolbar.

## 7. Reading results

- Pass/fail is printed in the terminal. A failing test prints what it was waiting for and what was on
  screen.
- Full HTML reports:
  - Unit: `android/app/build/reports/tests/testDebugUnitTest/index.html`
  - Integration: `android/app/build/reports/androidTests/connected/debug/index.html`

## 8. Troubleshooting

| Problem | Fix |
|---|---|
| `No connected devices!` | Start an emulator (or plug in a phone) before running integration tests. |
| Unit tests fail before running with `Could not find or load main class Files\Java\...` (Windows) | Your `JAVA_HOME` environment variable contains quote characters. In **Edit the system environment variables → Environment Variables**, change it from `"C:\Program Files\Java\jdk-..."` to `C:\Program Files\Java\jdk-...` (no quotes), then open a new terminal. |
| `JAVA_HOME is not set` / wrong Java version | Point `JAVA_HOME` at Android Studio's bundled JDK: `C:\Program Files\Android\Android Studio\jbr` (Windows) or `/Applications/Android Studio.app/Contents/jbr/Contents/Home` (Mac). |
| Every integration test fails on a new emulator | Make sure the emulator is unlocked and not showing a system dialog, then rerun. |
| A test times out once but passes on a rerun | The emulator was slow (common on the first run after boot). Rerun; if it keeps failing, report it. |
