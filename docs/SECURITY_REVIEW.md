# Security review, V0.9.3 (before V1.0)

Done on 2026-11-28 by code review of every area in `docs/SECURITY_REVIEW_PLAN.md`, plus new unit tests and a new CI check.
On-device `adb` probing of exported components is **not done yet** (needs the owner's phone or an emulator); see "Still open".

## Summary

| # | Finding | Severity | Status in V0.9.3 |
|---|---|---|---|
| F1 | Backup restore read the whole file and un-gzipped it with no size limit (memory exhaustion / decompression bomb from a crafted file) | Medium | **Fixed**: file capped at 128 MB, decompressed payload at 256 MB; read in chunks. 2 new unit tests. |
| F2 | Regex rules could hang on catastrophic backtracking | Medium | **Already mitigated** (V0.2): time budget per match (`DeadlineCharSequence`), pattern length ≤ 500. A timeout counts as "no match", so the message is saved normally. |
| F3 | Rule import (JSON) had no size or count limits | Low | **Fixed**: file ≤ 1 MB (read in chunks), ≤ 500 rules, ≤ 50 conditions per rule. Imported rules still start disabled. |
| F4 | `allowBackup=false` does not cover Android 12+ device-to-device transfer, so Trash, Spam metadata, scheduled message text and settings could be copied to a new phone by the transfer tool | Medium | **Fixed**: `dataExtractionRules` excludes every domain for cloud backup and device transfer; `fullBackupContent` excludes everything on Android 11 and older. Users move data with SMS Core's own encrypted backup. |
| F5 | MainActivity is exported (it must be, for the launcher and `sms:` links). Any app could send it "open thread N" or "open Spam" extras | Low | **Fixed**: those extras are honoured only with a random per-install token that only SMS Core's own notifications carry (constant-time compare). External `sms:`/share intents still only open the composer with a validated recipient and text ≤ 5,000 chars. The app lock still applies to every launch. |
| F6 | Two diagnostics paths could keep exception text: the receiver error log printed a full stack trace, and the MMS download error kept 40 chars of any exception message | Low | **Fixed**: only the exception class name is logged; for MMS only our own fixed texts are kept. |
| F7 | Only a debuggable debug APK was built; nothing in CI enforced "no INTERNET" | Medium (release integrity) | **Fixed**: CI now also builds the minified (R8) release APK with the same key, and fails if either APK requests INTERNET, ACCESS_NETWORK_STATE or storage permissions, or if the release APK is debuggable. |
| F8 | App lock: rotating the phone (or any configuration change) right after unlocking asked to unlock again | Low (usability, not a bypass) | **Fixed**: the unlocked state and stop time survive a configuration change; after process death the timer still decides, so it cannot be used to skip the lock. |
| F9 | Misleading manifest comment above `ScheduledSendReceiver` | Info | **Fixed** |

Nothing was found that exposes message content to other apps or the network.

## What was checked and passed

### 1. Attack surface
- `SmsDeliverReceiver` requires `BROADCAST_SMS`; `MmsWapPushReceiver` requires `BROADCAST_WAP_PUSH`; `HeadlessSmsSendService` requires `SEND_RESPOND_VIA_MESSAGE`. Other exported receivers only get protected system broadcasts (boot, package replaced, role changes), which other apps cannot send.
- Internal receivers (scheduled send, notification actions, MMS results, recovery) are `exported="false"` and are only reached through explicit PendingIntents.
- All PendingIntents are explicit. Only the inline-reply one is mutable, as Android requires for `RemoteInput`, and it still has an explicit target.
- `MmsFileProvider` is not exported. File names must match `[A-Za-z0-9_.-]{1,64}` with one path segment, so `../` traversal is not possible. Only the system MMS service gets temporary grants.

### 2. Untrusted input
- Compose intents: recipients are filtered to phone-number-like values ≤ 40 chars; the body is cut to 5,000 chars; no file or content URIs are accepted.
- MMS PDU parser: every length is bounds-checked (`need()`), part count ≤ 1,000, truncated input fails cleanly (unit tests). New: a downloaded PDU over 16 MB is refused before it is read.
- Backup files: magic, format version, KDF id and iteration count (≤ 5,000,000) are checked before any work; AES-GCM authenticates the header (AAD) and the content; the payload also has a SHA-256 and per-string length limits. Wrong password, flipped bytes, truncation and wrong files are covered by unit tests.

### 3. Data at rest
- Message text lives in Android's SMS provider (as for every SMS app) and, for Trash and scheduled messages, in the app's private database. Neither is backed up or transferred now (F4).
- The Direct Boot journal (device-protected storage) holds a record only until the message is saved after unlock; then it is deleted (`RecoveryJournal.retire`). Unreadable records are kept, never deleted automatically.
- Backup crypto: PBKDF2-HMAC-SHA256 with 200,000 iterations and a 16-byte random salt, AES-256-GCM with a fresh 12-byte random nonce per file, password ≥ 8 chars.

### 4. Privacy and logging
- Every `Log.*` call and every Diagnostics/Health field was read: they hold counters, states, error codes and class names only. No message text, numbers or contact names.
- Crash records keep only the exception type and the first SMS Core frame (`Class.method:line`).
- No INTERNET permission in the manifest; the new CI step checks the final merged APKs, libraries included.
- V1.2: `FLAG_SECURE` was removed at the owner's request, so screenshots and screen recording are allowed. Notifications use `VISIBILITY_PRIVATE` with a content-free public version on the lock screen.

### 5. App lock
- While locked, no app content is composed at all (only the lock screen).
- V1.2: with App lock on, the Recents thumbnail is blank on Android 13+ (`setRecentsScreenshotEnabled(false)`). On Android 10–12 it can show the last screen.
- The timer uses `elapsedRealtime`, so changing the clock does not affect it.

### 6. Release integrity
- The signing key exists only in GitHub secrets and the owner's password manager. The copy in project files was deleted after the owner confirmed it was saved. Keys and passwords are not in source ZIPs.
- SHA-256 of each APK is printed in the CI log and recorded in `docs/VALIDATION.md`.
- Dependencies are current stable AndroidX/Compose/Kotlin releases (Compose BOM 2024.12.01, Kotlin 2.1, coroutines 1.9.0); none adds network access.

## Accepted risks (known limitations)
- **Screenshots are allowed (V1.2).** Message content can be captured by screenshots, screen recording and other apps with screen-capture permission the user grants.
- **Inline reply from a notification works while the app is locked.** This is how Android notifications work. The reply shows only the last messages that are already visible in the notification. To hide previews completely, turn off notification content on the lock screen in Android settings.
- **Notification previews** show message text when the phone is unlocked (private on the lock screen). Users who want no previews can turn them off in Android notification settings.
- **The SMS provider is shared with the system.** Any app the user grants READ_SMS can read messages; this is Android's design, not something SMS Core can change.
- **Backup password strength** depends on the user; only a minimum length is enforced.

## Status at V1.0
- On-device probing with `adb shell am start` / `am broadcast` against the exported components (should all be rejected or harmless).
- ~~First device test of the release APK~~: done on V0.9.3 by the owner, with no problems found; V1.0 ships it.
- On-device `adb` probing was not done before V1.0. The code review covers these paths; it stays a follow-up.
