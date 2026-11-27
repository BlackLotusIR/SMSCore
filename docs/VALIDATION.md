# Validation report, V0.2

| Item | Result | Evidence |
|---|---|---|
| Guard unit tests (`./gradlew :guard:test`) | **Passed**: 21 tests, 0 failures | Run locally with Kotlin 2.1.0, JDK 21, JUnit 4.13.2 |
| Kotlin type-check of all app code against the Android 15 API (android.jar, API 35) | **Passed** | Compiled in a JVM harness with JetBrains Compose 1.7.3 desktop artifacts and small stubs for Android-only Compose APIs (`LocalContext`, `stringResource`, activity-result). This validates types and API usage, but is **not** an Android build. |
| Android Gradle build (AGP 8.7.3, `:app:assembleDebug`) | **Not run in the authoring environment** | Google's Maven and SDK download hosts were blocked there. The build runs in GitHub Actions; see the workflow run for the real result. |
| Resource linking (aapt2), manifest merge, lint | Not run (same reason) | Covered by the CI build |
| Instrumentation / emulator tests | None yet | |
| Real-device tests | **None yet** | Required before any daily-use recommendation |

Not tested at all: receiving on real SIMs, dual-SIM behavior, multipart delivery, process death around write boundaries, role loss, Direct Boot, OEM behavior.
