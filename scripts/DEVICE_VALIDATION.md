# Independent device verification

This gate is separate from samples, verifyOffline and both release CI jobs.
Current status: BLOCKED, not device-validated. The existing AndroidJUnit4 smoke
skeleton has no configured androidTest dependencies; the offline cache and
verification metadata lack the required AndroidX Test runner/JUnit extension.
No dependency or trust metadata was added. No device tests were compiled or run.

Run the read-only preflight (exit 2 means blocked, with a JSON explanation):

```text
python scripts/verify_device.py --cache CACHE --report app/build/reports/device/preflight.json
```

After a separate, reviewed provisioning change has supplied verified test-only
runner/JUnit dependencies and their transitive artifacts in the offline cache,
first compile/discover the test APK with offline dependency verification enabled:

```text
./gradlew --offline --no-daemon --console=plain :app:assembleDebugAndroidTest
```

On Windows use gradlew.bat. Select a disposable test account and explicit device
serial; the run may finish/recreate the app and clear its runtime callbacks:

```text
python scripts/verify_device.py --cache CACHE --serial SERIAL --run --report app/build/reports/device/ABI-device.json
```

The script invokes only connectedDebugAndroidTest and the DeviceSmokeTest class.
It records ABI/OS/SDK, requires four individually discovered, passing testcases,
and leaves manual/device-wide validation pending. Missing/stale XML, skipped
cases or failed Gradle execution cannot count as smoke PASS. It never marks full
device validation as passed automatically. No CI job or signing boundary changes
are needed while provisioning remains blocked.

Record separately for armeabi-v7a and arm64-v8a:

| Case | Present automation | Required evidence |
| --- | --- | --- |
| TV launcher resolves | Existing smoke | XML testcase, device ABI/OS |
| Visible resumed Activity and callbacks | Existing smoke | XML testcase; authenticated Home is separate |
| Activity recreation | Existing smoke | Old destroyed/new resumed, testcase |
| Finish and callback cleanup | Existing smoke | Testcase; this does not measure native decoder release |
| Remote focus return | Manual pending | Open/close settings/quick panel; selected row/card regains D-pad focus |
| Preview to full playback | Manual pending | Matching item, position/audio/track state and preview owner retirement |
| Background/foreground | Manual pending | Home/preview/player state and audio stop/resume behavior |
| Decoder count after exit | Manual pending | Before/after decoder instances and native/Media3 destroy observations |

For every manual row record commit/APK hash, ABI, device model, OS/API, account
fixture, steps, expected result, actual result, PASS/FAIL/SKIP with reason,
timestamp and artifact path. Store runtime records under app/build/reports/device
and archive them outside source control. The generated preflight JSON contains
both ABI matrices, all eight case IDs, and explicit BLOCKED/NOT_RUN states.
Vendor-header/layout and audio/render verification also follow NATIVE_VALIDATION.md.
