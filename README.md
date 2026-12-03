# AceForm

AceForm is a native Android tennis coaching app. It analyzes swing videos with
Gemini through Firebase AI Logic, turns feedback into personalized drills, and
helps players practice with live camera-based pose guidance.

## Screenshots

| Coach | Sessions | Drills |
| :---: | :---: | :---: |
| <img src="img/coach.png" alt="Coach screen with swing video selection and stroke settings" width="260"> | <img src="img/sessions.png" alt="Sessions screen with score progression and saved swing analyses" width="260"> | <img src="img/drills.png" alt="Drills screen with practice progress and a visual form guide" width="260"> |

## Features

- **Swing analysis:** Import a video, choose a stroke or use auto-detection, set
  handedness, and optionally describe a coaching focus.
- **Detailed feedback:** Review scores, visual checkpoints, strengths, and
  improvement cues across stance and balance, unit turn and coil, swing path and
  lag, contact point, and follow-through and recovery.
- **Progress tracking:** Revisit saved analyses and videos, re-analyze clips, and
  pin a baseline session for comparisons within a stroke family.
- **Personalized drills:** Practice drills generated from analysis results and
  track mastery.
- **Live coaching:** Use camera-based pose evaluation, target-form overlays,
  repetition/set tracking, and voice and sound cues.

## Technology

Kotlin, Jetpack Compose and Material 3, Navigation Compose, ViewModel and
coroutines/Flow, Room, CameraX, ML Kit Pose Detection, and Firebase AI Logic
with App Check.

## Getting started

### Prerequisites

- Android Studio with support for Android Gradle Plugin 9.1.1.
- JDK 17 or newer, compatible with the configured Gradle and Android plugin.
- Gradle 9.3.1. The repository includes wrapper properties but does not currently
  include the wrapper scripts or JAR, so the commands below use installed Gradle.
- Android SDK 36.1 for compilation.
- An Android device or emulator running Android 7.0 (API 24) or later.
  A physical device is recommended for live camera coaching.
- A Firebase project configured for Firebase AI Logic and access to the models
  selected in `TennisAiCoachService.kt`.

### Local configuration

1. Clone the repository and open its root directory in Android Studio.
2. Set the Android SDK location through Android Studio, or add
   `sdk.dir=/absolute/path/to/Android/sdk` to the root `local.properties` file.
3. Register an Android app in your Firebase project with application ID
   `com.aistudio.tenniscoach.xkmqvr`, and place its downloaded
   `google-services.json` in `app/`. The build only warns if this file is missing;
   that does not mean Firebase-backed analysis is configured.
4. Review `app/src/main/res/values/firebase_applet_config.xml` for project-specific
   resources, including the release App Check reCAPTCHA site key.
5. Configure Firebase App Check for local development. Debug builds use the debug
   provider: register the debug token shown in Logcat in your Firebase project's
   App Check settings. AI Studio can also supply a token through the
   `FIREBASE_APPCHECK_DEBUG_TOKEN` launch intent extra.
6. Create the local debug keystore if one has not already been supplied:

   ```sh
   keytool -genkeypair -v \
     -keystore debug.keystore \
     -storepass android \
     -alias androiddebugkey \
     -keypass android \
     -keyalg RSA -keysize 2048 -validity 10000 \
     -dname "CN=Android Debug,O=Android,C=US"
   ```

The debug signing configuration expects `debug.keystore` at the repository root.
It is ignored by Git. Do not commit signing keys, passwords, or App Check debug
tokens.

No environment variables or standalone Gemini API key are required for Firebase
AI Logic. The Secrets Gradle Plugin reads `.env`, with `.env.example` as its
fallback, if local build properties are needed.

### Build and run

Sync Gradle in Android Studio, select the `app` run configuration and a device,
then run the app. Alternatively, from the repository root:

```sh
gradle :app:assembleDebug
gradle :app:installDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.
Installation requires a connected device or running emulator.

Release builds use the existing AI Studio signing configuration, which reads
`KEYSTORE_PATH` (defaulting to `my-upload-key.jks` at the repository root),
`STORE_PASSWORD`, and `KEY_PASSWORD`, with key alias `upload`.

## Usage

1. Open **Coach**, select stroke type and handedness, and import a swing video.
2. Add an optional focus note and start analysis. Internet access and working
   Firebase configuration are required.
3. Review the report and generated drills. Use **History** to revisit sessions
   and pin a baseline for future comparisons.
4. Open **Drills** to practice. Grant camera permission when starting live
   coaching, and keep your full body visible for pose evaluation.

Analyses and drills are stored locally in Room, and the app retains local video
copies when possible. Analysis sends extracted frames and, when available, a
trimmed swing clip to Gemini through Firebase AI Logic; it is not an entirely
on-device process.

## Development

```sh
# Local unit tests, including Robolectric tests
gradle :app:testDebugUnitTest

# Android Lint
gradle :app:lintDebug

# Instrumented tests; requires a connected device or emulator
gradle :app:connectedDebugAndroidTest
```

### Project layout

```text
app/src/main/java/com/example/
  MainActivity.kt       App entry point and navigation
  ai/                   AI analysis, video processing, pose evaluation, and audio
  data/                 Room database, models, and repository
  ui/                   ViewModels, screens, reusable components, and theme
app/src/main/res/       Android resources and Firebase-related resource values
app/src/test/           Local unit and Robolectric tests
app/src/androidTest/    Instrumented Android tests
gradle/                Dependency version catalog and wrapper configuration
public/assets/         Project screenshots
```
