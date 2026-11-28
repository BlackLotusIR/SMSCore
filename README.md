# SMS Core

A native Android SMS messenger (Kotlin, Jetpack Compose) that can replace Samsung Messages or any other default SMS app, with **Guard**, a local, explainable spam filter.

> **Status: V0.9.2 release candidate (lab build).** Not for everyday use yet. Test on a spare phone or with non-essential SIMs only. See [Known limitations](#known-limitations).

- Package: `com.smscore.app` · versionName `0.9.2` · versionCode `13`
- Android 10+ (minSdk 29), compile/target SDK 35
- No `INTERNET` permission, no ads, no telemetry, no cloud processing

## Design principles

1. **Save first, filter later.** Every incoming SMS is journaled, then written to the Android SMS store synchronously in the receiver. Guard runs only after that, so a filter bug cannot lose a message.
2. **No automatic deletion.** Guard "quarantine" is app-level metadata that hides a message inside SMS Core. The SMS stays in the Android store, so switching back to another messenger shows everything.
3. **Fail open.** Any filter error keeps the message in the inbox and is counted in Diagnostics.
4. **Explicit SIM.** With two active SIMs you always choose one. A chosen SIM that is no longer active causes a refusal, never a silent fallback.
5. **No automatic resend.** Failed or uncertain sends are shown as such. Retry is a user action with a duplicate warning.

## Modules

| Module | What it is |
|---|---|
| `guard/` | Pure Kotlin rules engine (no Android). Persian normalization, conditions, priorities, protection, regex timeout, simulation. Unit-tested. |
| `app/` | The Android app: telephony receivers, recovery journal, SMS store access, sending, notifications, Compose UI. |

Key app files:

- `sms/SmsDeliverReceiver.kt`: incoming SMS path (journal, store, then Guard).
- `sms/RecoveryJournal.kt`, `sms/Recovery.kt`: crash-safe journal (V0.1-compatible format) plus replay and reconciliation.
- `sms/SmsSender.kt`, `sms/SmsStatusReceiver.kt`: per-SIM sending, per-part results, delivery reports, manual retry.
- `data/GuardRepository.kt`: Guard decisions, quarantine metadata, simulation, restore.
- `data/AppDatabase.kt`: app-private SQLite (rules, quarantine flags, thread flags, outgoing part state, audit log without message bodies).

## Guard

Rules are evaluated in priority order (top of the list first):

1. Guard off: keep.
2. Any matching **Keep** / **Keep silently** rule wins (allowlist).
3. Otherwise the first matching **Hide in Spam** rule applies, **unless** protection keeps it: messages that look like one-time codes, and saved contacts (both on by default, with a warning before turning off).
4. No match: keep.

Conditions: body or sender text (contains, exact, starts/ends with, whole word, wildcard, regex, optional case sensitivity), sender is a contact / short code / alphanumeric ID, looks like OTP, contains a link, received on a given SIM. Each can be negated (NOT) and combined with ALL (AND) or ANY (OR).

Persian matching normalizes Arabic ي/ك/ى to Persian ی/ک, Persian and Arabic-Indic digits to Latin, removes diacritics, tatweel and zero-width/bidi marks, turns ZWNJ into a space and collapses whitespace. The original text is never changed. Regex runs on the original text with a 50 ms budget per message, so a pathological pattern stops and does not match.

**Simulation** runs every rule over the newest 2,000 incoming SMS and writes nothing. You can then hide exactly the listed messages after a confirmation. Rules can be imported and exported as JSON. Imported rules start switched off.

## Build

Requirements: JDK 17, Android SDK Platform 35 (Android Studio installs it).

```bash
./gradlew :guard:test          # Guard unit tests (JVM only)
./gradlew :app:assembleDebug   # app/build/outputs/apk/debug/app-debug.apk
```

**CI:** `.github/workflows/build-apk.yml` runs the tests and builds `SMSCore_V<version>-debug.apk` with `SHA256SUMS.txt` on every push to `main`. Download it from the run's **Artifacts**.

**Signing:** to install each new build over the previous one (keeping rules and Spam), CI needs a stable test key in repository secrets: `SMSCORE_KEYSTORE_B64` (base64 of a .jks), `SMSCORE_KEYSTORE_PASSWORD`, `SMSCORE_KEY_ALIAS`, `SMSCORE_KEY_PASSWORD`. Without them, CI signs with a throwaway debug key and shows a warning. Keys are never committed.

## Test and rollback (summary)

1. Back up SMS with your current trusted method and check that the backup is readable.
2. Install the APK. Open SMS Core **without** making it default first, and check Diagnostics.
3. Settings > Set as default (read the lab warning). Grant the permissions.
4. Use an independent phone to send numbered test messages to each SIM, including long Persian text. Compare them against the app and the Diagnostics counters.
5. **Switch back:** Settings > Open default apps / switch back, then choose Samsung Messages. Your messages live in the Android SMS store, so they appear there. Messages hidden by Guard become visible there too.
6. Do not clear app data or uninstall while Diagnostics shows pending recovery records.

Persian step-by-step instructions are in [`docs/TESTING_FA.md`](docs/TESTING_FA.md).

## Known limitations

- **Scheduled send, app lock, statistics (V0.8):** schedule text messages from a conversation (+ > Schedule message); optional fingerprint/face/screen-lock app lock; on-device statistics. Scheduled messages more than 6 hours late (phone off or locked) are not sent automatically.
- **Delete and Trash (V0.7):** deleting from Spam or conversations moves text messages to Trash, after you confirm. They stay there until you restore them or delete them permanently; nothing is removed automatically. MMS are not kept in Trash.
- **MMS (V0.5, not yet device-tested):** receive, download, view and save pictures; send up to 3 pictures with text; optional group MMS. Video, audio, contact cards and slideshows are stored but only pictures and text are shown. Guard does not filter MMS yet. Identifying your own number in group MMS depends on the SIM reporting it; if it does not, you may appear as a participant in group threads.
- **Direct Boot:** implemented (V0.3) but not yet verified on a device. On most devices Android holds incoming SMS until the first unlock and then delivers them; the Diagnostics counter `received_locked` shows whether this device delivered any while locked.
- Apps installed from an APK file must be allowed once under App info > ⋮ > Allow restricted settings (Android 13+). The setup card explains this.
- Encrypted backup and restore cover SMS, rules, Spam status, conversation flags and settings, but not MMS yet. No scheduled send, categories or app lock yet.
- Sender and incoming SIM come from platform metadata. When the platform does not report the SIM it is shown as unknown, never guessed.
- SIM-scoped rules use subscription IDs, which can change after a SIM swap.
- The OTP heuristic is intentionally broad, so some ads that contain "code" plus a number stay in the inbox (fail-safe direction).
- Not yet validated on a real device. See `docs/VALIDATION.md`.

## Third-party software

AndroidX, Jetpack Compose, Material 3, Navigation and Kotlin coroutines (Apache License 2.0). No code was copied from other messengers.
