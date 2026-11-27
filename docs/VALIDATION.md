# Validation report, V0.3

| Item | Result | Evidence |
|---|---|---|
| Guard unit tests (`./gradlew :guard:test`) | **Passed**: 21 tests, 0 failures (Guard module unchanged since V0.2) | Re-run in GitHub Actions for this commit |
| Kotlin type-check of all app code against the Android 15 API (API 35) | **Passed** | Same JVM harness as V0.2 (Compose desktop 1.7.3 plus stubs). Not an Android build. |
| Android Gradle build (`:app:assembleDebug`, AGP 8.7.3) | See the GitHub Actions run for this commit | Real result, with APK SHA-256 in the log |
| Real-device tests | V0.2: first test on Samsung SM-S918B, Android 17 (API 37), one SIM. 4 received, 4 saved, 0 errors, 1 send confirmed, Guard hide and restore worked. **V0.3 not yet device-tested.** | Owner's sanitized Diagnostics report |

## V0.3 items that need a device

| Test | How | Expected |
|---|---|---|
| Before first unlock | Reboot, do **not** unlock, send 3 numbered SMS, wait 1 minute, then unlock | All 3 appear exactly once. Either `received_locked` = 3 (delivered while locked) or 0 (Android held them until unlock). Both are fine. |
| Guard after unlock | Repeat with one message that matches a Guard rule | It ends up in Spam after unlock; `locked_filtered` increases |
| App update | Install the next build over this one | `app_updated` increases; rules and Spam are kept |
| Role loss | Set Samsung Messages as default, then come back | `role_lost` and `role_gained` increase; a notification appears on loss |
| Process killed | Force stop is a special case (Android stops all broadcasts until the app is opened again). Instead, swipe the app away from Recents and send SMS | Messages are saved |
| Battery | Set battery to Optimized, screen off for 30 minutes, then send SMS | Messages arrive on time; Diagnostics shows the battery state |

Not tested at all: dual-SIM, multipart delivery, provider failures injected around each write boundary, OEMs other than Samsung.
