# SensorLock

SensorLock is a native Android course project that demonstrates context-based authentication. A session requires five checks using the device’s cameras, microphone, accelerometer, and battery state. The app has a Material 3 login screen, an access-granted screen, and light and dark themes. It has no account service, backend, API keys, or subscriptions.

## Build and run

1. Open this project directory in Android Studio and use a Gradle JDK 21. Install Android SDK Platform 37 and Android SDK Platform-Tools through SDK Manager.
2. Sync Gradle. The project uses the Gradle 9.4.1 wrapper and Android Gradle Plugin 9.2.1. The app targets Android API 36 and runs on API 26 or later.
3. On your phone, enable Developer options and USB debugging. Connect it over USB and accept the phone’s debugging prompt.
4. Select your phone and run the `app` configuration. Allow camera and microphone access when starting the relevant challenges. Use a phone with front and rear cameras, an accelerometer, and a microphone. The English model is bundled in the APK.

From PowerShell in the project directory:

```powershell
.\gradlew.bat build --console=plain --no-daemon
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:installDebug
```

Use `./gradlew` on macOS or Linux. `build` compiles the app, runs the local unit tests, and produces the debug APK under `app/build/outputs/apk/debug/`. The unit test report is under `app/build/reports/tests/testDebugUnitTest/`. The first sync needs access to Google Maven and Maven Central. The app runs offline after installation.

## Architecture

| Layer | Main files | Responsibility |
| --- | --- | --- |
| Activity | `MainActivity.kt` | Runtime permissions, Android settings intents, lifecycle, and hardware adapter coordination |
| Authentication | `auth/AuthenticationState.kt`, `auth/AuthenticationViewModel.kt` | MVVM state via `StateFlow`, progress, attempt identity, live conditions, and the login gate |
| UI | `ui/Navigation.kt`, `LoginScreen.kt`, `ChallengeCard.kt`, `SuccessScreen.kt`, `Theme.kt` | Jetpack Compose, lifecycle-aware collection, Material 3, and state-driven navigation |
| Hardware | `hardware/CameraChallenges.kt`, `BatterySpeechVerifier.kt`, `BatterySaverMonitor.kt`, `ShakeSensor.kt` | CameraX, MediaPipe, Vosk Android, `AudioRecord`, `BatteryManager`, `PowerManager`, and `SensorManager` |
| Detection | `hardware/EyebrowDetector.kt`, `CameraCoverDetector.kt`, `FrameRun.kt`, `ShakeDetector.kt`, `SpokenNumberParser.kt` | Evidence evaluation in ordinary Kotlin, with local JUnit coverage |

Complete the five challenges in any order. Starting a new hardware challenge closes the current one. The activity stops its camera, sensor, and microphone work when it leaves the foreground. The view model rejects delayed callbacks from old attempts. Camera analysis and MediaPipe inference run on a worker thread. The camera closes after verification, and sensor, microphone, and broadcast registrations are released when their work ends.

Login requires all four action checks and Battery Saver to be enabled. The screen listens for Battery Saver changes and checks the setting again when returning to the foreground or pressing Login. Once the spoken battery percentage is verified, subsequent battery-level changes leave that check verified for the current session. Reset and Logout clear all earned checks. Battery Saver immediately reflects the device’s current setting, so the next session starts with one verified check if the setting is still enabled. The activity-scoped view model keeps completed checks across configuration changes such as rotation. Process termination clears the session.

## How the checks work

### Raise both eyebrows

CameraX binds a front-facing `Preview` and `ImageAnalysis`. The bundled [Google MediaPipe Face Landmarker model](https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task) processes upright frames in video mode with blendshapes enabled. The task looks for up to two faces so the app can reject multiple detections. Each frame must report exactly one face with `browInnerUp`, `browOuterUpLeft`, and `browOuterUpRight`.

The detector takes the average of a stable sequence of relaxed expressions as a neutral baseline. To verify, the inner and both outer scores must each rise by their configured amount and stay above it for a full second with enough consecutive frames. Brief movement resets the hold. Losing the face, detecting another face, or losing the required scores discards the baseline. The card shows instructions, live preview, and calibration or hold progress. See the [Face Landmarker Android documentation](https://developers.google.com/edge/mediapipe/solutions/vision/face_landmarker/android).

### Speak your battery level

Tap **Start microphone**, grant microphone access, and wait for **Listening offline**. Say one English number, for example “seventy-five percent”. SensorLock captures the real percentage through `BatteryManager.BATTERY_PROPERTY_CAPACITY` when the attempt begins. The card shows the recognized percentage for a clear result, including a wrong answer. Use **Retry microphone** after a failure.

The app uses [Vosk Android 0.3.75 and JNA 5.18.1](https://github.com/alphacep/vosk-android-demo/blob/master/app/build.gradle). The [small US English model](https://alphacephei.com/vosk/models) is bundled under `app/src/main/assets/vosk-model-small-en-us-0.15`. The first attempt copies it into private app storage so the native engine can open the files. Later attempts reuse that copy. A background coroutine loads the model and creates a recognizer while the speech card displays a loading indicator. The model and recognizer close after each attempt. The original model README, [copyright notice](app/src/main/assets/VOSK-NOTICE.txt), and [Apache 2.0 license](app/src/main/assets/VOSK-LICENSE.txt) accompany the model.

`AudioRecord` supplies 16 kHz mono PCM samples in memory. Vosk processes the samples until it detects the end of an utterance or reaches the ten-second limit. Cancel, reset, leaving the screen, and switching challenges stop the attempt and release the microphone. The app stores only model files on disk. The microphone requires runtime permission, and recognition works without a network connection or a system voice service.

The grammar covers every number from zero to one hundred, with optional “percent”, common battery phrases, and the Vosk unknown-word token `[unk]`. The vocabulary is identical for every battery level. The parser rejects blank text, unknown words, multiple numbers, and unsupported phrases. The app compares the best transcript with up to two competing alternatives. A different or unparseable alternative within 1.5 log-likelihood units of the best result makes the attempt ambiguous. This margin is a heuristic. Vosk's alternatives use likelihood scores. [Vosk result format](https://github.com/alphacep/vosk-api/blob/master/src/recognizer.cc)

The recognized value must match the captured percentage and the live battery recheck. A completed check stays verified through later battery changes until reset, logout, or process termination.

**Limitations** The model adds about 39 MiB of compressed assets and requires about 60 MiB of private storage after extraction. Loading may take a few seconds on slower devices. Noise, accents, speech speed, and similar-sounding numbers can affect recognition. A restricted vocabulary can still mishear unrelated words as numbers. Use a quiet room and speak a single percentage after the listening indicator appears.

**Troubleshooting** Filter Android Studio Logcat by `tag:SensorLockSpeech` or run `adb logcat -s SensorLockSpeech`. Look for `ui_mic_click`, `permission_check`, `battery_snapshot`, `vosk_start`, `model_unpack_complete` or `model_cache_hit`, `model_ready`, `microphone_started`, and `speech_endpoint` or `listening_timeout`. Check `comparison` and `viewmodel_verifySpeech` for the outcome. `vosk_error` and `vosk_native_error` include the failure details. Debug builds print the Vosk result JSON under `vosk_result`.

### Shake the phone

`SensorManager` registers a `TYPE_ACCELEROMETER` listener. The detector calculates `sqrt(x² + y² + z²)`, divides by standard gravity, and takes the absolute deviation from the stationary 1 g magnitude. This compensates for gravity regardless of the phone’s stationary orientation. A qualifying acceleration peak counts once, with a cooldown and a brief quiet interval required before another peak. Three peaks must fit within five seconds of the first qualifying shake. The card shows the count and resets on timeout, including when no new sensor event arrives.

### Enable Battery Saver

`PowerManager.isPowerSaveMode` is the source of truth. Android’s `ACTION_POWER_SAVE_MODE_CHANGED` refreshes the card while login is visible. The card opens `Settings.ACTION_BATTERY_SAVER_SETTINGS` so the user can change the system setting. Some Android builds turn Battery Saver off while charging or hide its settings behind a vendor-specific menu. Read the [Android PowerManager reference](https://developer.android.com/reference/android/os/PowerManager#isPowerSaveMode()).

### Cover the rear camera

CameraX binds rear-facing `ImageAnalysis` in YUV format. The analyzer samples the crop rectangle’s Y plane and averages unsigned luminance values using the row and pixel strides. It first establishes a stable, well-lit baseline. After that, a frame must meet both the absolute darkness and relative brightness-drop thresholds. A successful hold takes two consecutive seconds across multiple frames. Returning light or a long frame gap restarts the hold. The card displays brightness on a 0–255 scale and shows progress. The method detects darkness. Whether a finger caused it cannot be established from luminance alone. See the [CameraX image analysis guide](https://developer.android.com/media/camera/camerax/analyze).

## Thresholds and calibration

| Area | Defaults | Where to change |
| --- | --- | --- |
| Eyebrow baseline | At least 700 ms and 6 samples. Scores at most 0.55 and within 0.13 of the running average | `EyebrowConfig` in `EyebrowDetector.kt` |
| Eyebrow raise | Inner score gain at least 0.10, each outer gain at least 0.12. Hold for at least 1,000 ms and 6 samples | `EyebrowConfig` |
| Shake | Deviation at least 1.25 g, quiet threshold 0.35 g, 80 ms quiet interval, 420 ms cooldown, and a 5,000 ms window | `ShakeConfig` in `ShakeDetector.kt` |
| Rear baseline | Average luma at least 65/255, within 18 of the running average for at least 700 ms and 8 samples | `CameraCoverConfig` in `CameraCoverDetector.kt` |
| Rear darkness | At most 50/255 and 35% of baseline, for at least 2,000 ms and 12 samples | `CameraCoverConfig` |
| Camera continuity | An analyzed-frame gap above 350 ms starts a new sequence. Analysis runs at most about 16 frames per second | Detector configs and `CameraChallenges.kt` |

For eyebrows, face the front camera in even light and relax until the card asks you to raise both brows. For the rear camera, point at a bright, steady surface until the card asks you to cover the lens. When tuning for a particular phone, test successful gestures and deliberate near misses after each change. The sustained hold and sample-count requirements protect against isolated frames. Camera exposure, frame rate, sensor sampling, facial expressions, and microphone sensitivity varies across devices.

The bundled float16 v1 model is `app/src/main/assets/face_landmarker.task`. Its SHA-256 is `64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff`.

## Permissions, privacy, and limitations

- `CAMERA` is requested when the user starts either camera check. `RECORD_AUDIO` is requested when the user starts speaking the battery level. The app uses the bundled model and local microphone input. Missing hardware and denied permissions block verification. The card links to app settings if Android has stopped showing the permission prompt.
- The app processes camera frames and face scores transiently and saves no camera images, face data, audio recordings, or verification state. Recognized text appears only in debuggable-build Logcat diagnostics. Speech decoding happens on the device.
- SensorLock is an educational demonstration. It cannot establish identity, prove liveness, or replace a production authentication or biometric security system. The spoken battery value, physical gestures, and current system setting are demonstrable device conditions. Camera darkness can have several causes.
- Poor lighting, a privacy toggle, another camera or microphone app, insufficient storage for model extraction, or restrictive device settings can prevent completion. The application shows the relevant challenge as failed or unavailable and lets the user retry.
