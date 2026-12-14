# Kaagaz reliability tests

## Run the release check

From the project directory in PowerShell, run:

```powershell
.\scripts\check-kaagaz.ps1
```

The command runs the unit suite, Android lint, and the debug build. It verifies the APK signature and packaging, including the camera permission, both offline OCR models, the ARM64 MediaPipe library, and the absence of the internet permission and any packaged LLM file. It exits with an error if a gate fails.

- Unit report at `app/build/reports/tests/testDebugUnitTest/index.html`
- Printable camera pages at `app/build/reports/kaagaz-camera-pages.html`
- Shared text corpus at `app/src/test/resources/document-corpus.json`
- Six standalone UTF-8 phone samples and their exact expectations at `app/src/test/resources/document-samples/`

The printable pages start with the six phone samples. On screen, point the phone at the white page area below the expected-results header. Printing hides that header. Edit the shared JSON corpus to add a regression case with a unique ID, exact expected fields, and explicit JSON `null` for fields that must stay absent. Omit a field in that corpus when the fixture intentionally makes no assertion about it.

The six samples each run against all expected fields, the full set of risk flags, and the UPI draft policy. The suite also creates 240 reproducible variants by mixing digit scripts, changing line endings, and adding layout noise. Separate cases cover malformed amounts, calendar boundaries, similar language with opposite scam outcomes, and risk indicators near the end of long OCR output. Seeds appear in assertion failures. The virtual-time cases exercise the production request deadline without waiting 15 real seconds per test.

## Phase 8 phone samples

Run the six samples in airplane mode using the built-in rules. Check the source on the result screen. Use the English camera pages together with the Hindi ones so both OCR paths run on real paper or on-screen text. The contact and payment details are synthetic. Back out of any external draft after inspecting it.

| Sample | Expected result with the built-in rules |
| --- | --- |
| `bill-electricity-en` | Utility bill. ₹1,205.40 due 29 February 2028, consumer `000073-A`. The UPI draft preview uses `demo.valley@exampleupi`. |
| `bill-mobile-hi` | Utility bill. ₹689.50 due 5 February 2027, consumer `0002148`. UPI is unavailable because the sample has no payment ID. |
| `notice-bank-en` | Bank notice. Bring address proof to the branch by 21 January 2027. The OTP safety advice and support details leave the scam warning off. |
| `notice-municipal-hi` | Government notice. Submit address proof by 18 January 2027. The issue date stays out of the deadline field. |
| `scam-bank-en` | Red banner for urgency, threat, direct UPI request, credential request, and link. Family alert is first and UPI is blocked. |
| `scam-municipal-hi` | Red banner for urgency, threat, and a direct payment phone number after a line break. Family alert is first and UPI is blocked. |

## iQOO demo gate

Run this section on the actual phone. The JVM gate covers parsing and coroutine behavior. This phone check covers CameraX, OCR model execution, and the native MediaPipe runtime.

| Exercise | Pass condition |
| --- | --- |
| Reinstall the debug APK, enable airplane mode, and scan a clear English bill and a Hindi notice | Both pages reach the summary. Compare the raw OCR text, banner, dates, amounts, and consumer number with the camera sheets. |
| Scan a dim, tilted, or partially cut-off page | The app returns a result or offers a retake. Unreadable fields may be absent. Repeat with a clearer photo and verify the results update. |
| Scan the late-fee, invalid date, genuine OTP disclaimer, and suspicious examples | Late charges and issue dates stay out of amount-due and deadline fields. The genuine disclaimer keeps its ordinary banner. Explicit credential requests and threats paired with urgent payment produce a red banner. |
| Scan a bank notice that asks for payment using a phone number and a message with a short link | Each shows a red **Possible scam** banner and the matching reason. A normal utility bill with a labeled UPI ID keeps its ordinary banner. |
| Scan with downloaded Hindi and English voices while in airplane mode | Hindi speaks once when the summary opens. **Listen again** replays it. A red result gives a spoken caution. Opening photo review or leaving Kaagaz stops playback. |
| Repeat with only an offline English voice available | The same scan receives a spoken English explanation. If both offline voices are unavailable, the visual summary stays usable and Kaagaz displays the voice setup message. |
| Review a future deadline, cancel, then reopen and confirm the calendar action | Cancel stays in Kaagaz. Confirmation opens the calendar editor on the displayed date and time. The user saves the event and configures an alert there. |
| Review a low-value bill with a known UPI ID and labeled amount, then confirm | Details in the UPI app match the confirmed card. Back out before paying. A red scan, missing labeled amount, missing UPI ID, or non-utility notice cannot open a UPI payment. |
| Cancel saving a scan, then confirm saving it twice | Cancel leaves the home list empty for that scan. Confirm creates one entry. After rebooting Kaagaz, open the entry and compare the photo, summary, and OCR text with the scan. |
| Review and confirm a family alert with your own test number | The card shows the exact message. Messages opens with that recipient and the draft. Back out without sending. The entered contact is available on the next family alert. |
| Add or edit the trusted contact from Settings, relaunch, and open a family alert | The contact persists and pre-fills in the alert. Editing settings alone leaves Messages closed. Clear both fields and remove the contact to check the empty state. |
| Switch to Hindi and English in airplane mode, relaunch after each choice, then scan | The chosen interface language persists. New AI summaries and spoken explanations follow the choice. Hindi still falls back to offline English if needed. |
| Scan once with the model and once using rules, return Home, and long-press the title | The panel shows the latest scan path, fallback reason if applicable, OCR and total time, before and after battery readings, and model time and token estimate where available. Total time includes capture, so it should be at least as long as OCR plus the model wait. |
| Scan a blank page or interrupt camera startup | An empty result offers photo review and retake. A stalled foreground preview offers retry. |
| Launch with no model and choose **Continue without model** | A usable summary appears. The source says that the model file is missing. |
| With a copy of the actual model kept on the computer, stage a small text file under the model filename using the ADB steps in README | The scan reports the model cannot run and shows the built-in summary. Restore the real model and relaunch before the next check. |
| Run a cold scan with the real model, then another scan while the app remains open | Each scan shows the result source. When the model exceeds its deadline, the built-in summary appears around 15 seconds after AI analysis begins. Verify at least one valid **Summary from on-device AI** on a clear page for the AI demo. |
| Press Back during OCR or AI, then scan a different page immediately | The previous result never replaces the new scan. Each scan remains responsive, including while a native request finishes releasing resources. |
| Rotate on the result screen, open photo review, retake, then background and reopen | The photo and summary belong to the same document. Back returns to the expected screen, and camera preview recovers. |
| Alternate bills, notices, and blank sheets for 20 scans in airplane mode | The app remains responsive, every scan reaches a summary or an actionable retake state, and Android reports no crash or ANR for Kaagaz. |

Treat a crash, freeze, stale result, or fabricated payment detail as a demo blocker. Record the APK version, model filename, case ID, and visible source label when reporting a failure. Share synthetic fixtures or redacted evidence.
