![Kaagaz — iQOO Builders Cup, Productivity](docs/kaagaz-banner.svg)

[![Download APK — Kaagaz v0.7.0](docs/download-apk.svg)](https://github.com/cbharshainfinity07/Kaagaz/releases/download/v0.7.0/Kaagaz-v0.7.0.apk)

# Kaagaz / कागज़

Kaagaz is an offline Android assistant for older adults and first-time smartphone users in India. Point the camera at a utility bill or bank or government notice. Kaagaz reads English and Hindi text, explains the document aloud, and helps the user decide what to do next.

**Android 8+** · **English + हिन्दी** · **Tested on iQOO in airplane mode**

[Demo](#90-second-demo) · [How it works](#how-it-works) · [Build](#build-and-run) · [Optional AI model](#install-the-optional-model) · [Test guide](TESTING.md)

## 90-second demo

| Scan | What to show |
| --- | --- |
| [Hindi mobile bill](app/src/test/resources/document-samples/bill-mobile-hi.txt) | The amount and due date appear in large type. Tap **Listen again** to hear the explanation. |
| [English bank scam](app/src/test/resources/document-samples/scam-bank-en.txt) | The red **Possible scam** banner shows the detected reasons. UPI is blocked. Review and confirm **Alert family** to open an SMS draft, then back out. |
| Return home | Long-press **Kaagaz** to show OCR and model time, shutter-to-result time, the summary path, estimated output tokens, and battery percentage before and after. |

Download an offline Hindi voice before switching to airplane mode. The regression command generates printable camera pages for all six samples. See [the phone checklist](TESTING.md#phase-8-phone-samples) for expected results.

## How it works

```mermaid
flowchart LR
    A["CameraX capture"] --> B["Bundled English + Hindi OCR"]
    B --> C["Rule-based extraction"]
    B --> D["Optional on-device Gemma"]
    C --> E["Summary and scam check"]
    D --> E
    E --> F["Offline speech"]
    E --> G["Review and confirm action"]
```

- **Local by design.** The default APK declares no internet permission. Photos live in private cache, and saved documents stay in app-private storage.
- **An offline fallback.** The built-in rules produce a result when the optional model is missing, fails, returns invalid JSON twice, or reaches the 15-second inference limit.
- **The user stays in control.** Calendar, UPI, saving, and family alerts require confirmation. The UPI app or messaging app handles any final payment or sending step.

Kaagaz uses Kotlin, Jetpack Compose with Material 3, and a ViewModel with StateFlow. CameraX captures on demand, ML Kit runs the two bundled recognizers, MediaPipe runs Gemma locally, and Room stores saved scans and the trusted contact.

## Build and run

Open this directory in Android Studio. Use JDK 17 or 21 and install Android SDK Platform 37.2 and Build-Tools 36.0.0 from SDK Manager. Connect an Android 8.0 or newer phone with USB debugging enabled, select it in Android Studio, and run the `app` configuration.

You can also build and install from PowerShell with these commands. Set `JAVA_HOME` to your JDK and `ANDROID_HOME` to your Android SDK if they are missing.

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug
.\gradlew.bat :app:installDebug
```

## Install the optional model

Download [Gemma 3 1B IT int4 for Android](https://huggingface.co/litert-community/Gemma3-1B-IT/blob/main/gemma3-1b-it-int4.task) to your computer. Sign in and review the model terms if Hugging Face prompts you. Use the exact `gemma3-1b-it-int4.task` file.

With the debug APK installed and USB debugging enabled, run the following from the project directory. Put Android SDK Platform-Tools on your PATH or set `$adb` to the full path to `adb.exe`. Update the download path if needed.

```powershell
$adb = 'adb'
$model = Join-Path $env:USERPROFILE 'Downloads\gemma3-1b-it-int4.task'
& $adb push $model /data/local/tmp/kaagaz-model.task
if ($LASTEXITCODE -ne 0) { throw 'Model upload failed.' }
& $adb shell "set -o pipefail; run-as com.kaagaz.app mkdir -p files && cat /data/local/tmp/kaagaz-model.task | run-as com.kaagaz.app sh -c 'cat > files/model.incoming' && run-as com.kaagaz.app sh -c 'test -s files/model.incoming && mv files/model.incoming files/gemma3-1b-it-int4.task'"
if ($LASTEXITCODE -ne 0) { throw 'Copy to Kaagaz failed. Check that the debug APK is installed.' }
& $adb shell run-as com.kaagaz.app ls -lh files/gemma3-1b-it-int4.task
& $adb shell rm /data/local/tmp/kaagaz-model.task
```

For a checksum comparison, use `Get-FileHash -LiteralPath $model -Algorithm SHA256` on the computer and `& $adb shell run-as com.kaagaz.app sha256sum files/gemma3-1b-it-int4.task` on the phone. Relaunch Kaagaz after replacing a model file so it loads the replacement. The model file is outside the APK. Google marks the requested [MediaPipe LLM Inference API](https://github.com/google-ai-edge/mediapipe/blob/v0.10.35/mediapipe/tasks/java/com/google/mediapipe/tasks/genai/llminference/LlmInference.java) as deprecated.

## Phone check

1. With no model installed, open Kaagaz in airplane mode and tap **Continue without model**. Scan a bill and check that the result says **Summary from built-in rules. Model file missing.**
2. Install the model with ADB. Reopen Kaagaz or tap **Check for model** on the setup screen. Leave airplane mode on for scanning.
3. Scan a clear bill. A valid model result says **Summary from on-device AI**. The result uses the built-in rules if the model cannot run, reaches the 15-second limit, or returns invalid JSON twice. The limit includes cold loading and both attempts and starts after OCR. A slow cold load can finish after the fallback appears. A subsequent scan can reuse the loaded model.
4. On the summary, listen for Hindi and tap **Listen again** to replay. Kaagaz chooses a downloaded Hindi voice first, then a downloaded English voice, with Indian voices preferred within each language. If audio is unavailable, look for downloaded speech voices under your phone’s **Text-to-speech output** settings. Download voice data before switching to airplane mode.
5. Scan a synthetic page that requests an OTP, contains a short link, or claims to be from a bank and asks for direct payment. Expect a red **Possible scam** banner, a detected reason, and a spoken caution.
6. Open **Photo, text and actions** during playback. Speech should stop. Use Android Back to return to the summary, or tap **Retake photo** to start another scan.

## Confirm an action

From a scan summary, open **Photo, text and actions → Choose an action**. Use **Next option** to see the choices, then **Review this action** to preview the details. Tap the final **Confirm** button when ready.

- **Calendar reminder** opens an event draft at 9:00 AM local time on the document deadline. Save the event and choose an alert in your calendar app.
- **UPI payment** is available for utility bills with a clearly labeled positive amount due and UPI ID, a provider name, and no scam flags. Compare the confirmed UPI ID, payee, and amount in the UPI app before paying. For the demo, inspect the payment screen and back out.
- **Save document** keeps the captured photo, summary, and OCR text in Kaagaz’s private storage. Return Home and tap the saved item to reopen it. The file and Room database use Android’s no-backup directory.
- **Alert family** lets you enter or change one trusted contact. Confirmation remembers the contact on this phone and opens a pre-filled SMS draft. Review the recipient and tap **Send** in Messages when you intend to send it.

Try the four paths in airplane mode, including opening a draft and backing out. Completing a payment or delivering an SMS may require service from the receiving app or carrier.

Built-in warnings cover urgent payment demands, threats, payment through a UPI ID or phone number on a page claiming to be from a bank or government office, requests for credentials, and web links. A valid on-device model result can add a warning. The banner indicates possible risk. Suggested actions remain data in the validated JSON.

## Settings and performance

Open **Settings → Trusted contact** to enter or update the single contact used in family alerts. Clearing both fields exposes **Remove contact**. Saving a contact only updates local storage.

Open **Settings → App language** to choose **English** or **हिन्दी**. The selection is remembered and applies to the interface, AI summaries on new scans, and speech. With the default phone language, speech still prefers Hindi. Selecting English explicitly uses an offline English voice. The two OCR models run in either language.

From Home, press and hold the **Kaagaz** title to open **Scan performance**. Scan first, then return Home to see the last result’s OCR, LLM, and total time. The total starts at the shutter tap and ends when the result is ready. The panel also shows the summary path, the fallback reason if applicable, and battery percentage before and after the scan. Battery readings are device-level whole percentages. The token number retokenizes completed LLM output, including completed retries. Interrupted or uncountable attempts can show **Unavailable**. A missing model shows LLM time as **Skipped** and offers **Set up on-device AI** in the panel.

## Verify the build

```powershell
.\scripts\check-kaagaz.ps1
```

The hackathon build passed **107 host tests** and all six samples on an iQOO in airplane mode. The gate runs unit tests, lint, APK signature and alignment checks, and checks for offline packaging. The first six generated camera pages cover two bills, two genuine notices, and two scam letters across English and Hindi. [Reliability tests and phone checklist](TESTING.md)

<details>
<summary>Build versions and dependencies</summary>

| Component | Version |
| --- | --- |
| Android Gradle Plugin | 9.5.0 |
| Gradle Wrapper | 9.6.0 |
| Kotlin Compose compiler plugin | 2.4.21 |
| Compose BOM for UI, Foundation, and Material 3 | 2026.12.00 |
| Activity Compose | 1.13.0 |
| AppCompat for per-app language support | 1.8.0 |
| Core KTX | 1.19.1 |
| Lifecycle Runtime Compose and ViewModel Compose | 2.11.1 |
| Navigation Compose | 2.10.2 |
| CameraX Camera2, Lifecycle, and View | 1.7.0 |
| ExifInterface | 1.4.2 |
| ML Kit Text Recognition v2, bundled Latin and Devanagari | 16.0.1 |
| MediaPipe Tasks GenAI | 0.10.35 |
| Gson | 2.15.0 |
| Room runtime and compiler | 2.8.5 |
| Kotlin Symbol Processing | 2.3.15 |

The exact Maven coordinates are in [app/build.gradle.kts](app/build.gradle.kts). Camera access is the app’s only runtime permission.

</details>
