# Security review plan (before V1.0)

Approved by the owner on 2026-11-28. It runs after V0.9.x device testing and before V1.0 is tagged.
Findings are fixed or written up as known limitations, and the results go into `docs/SECURITY_REVIEW.md`.

## 1. Attack surface (manifest)
- Every exported component: SMS_DELIVER / WAP_PUSH_DELIVER receivers (guarded by BROADCAST_SMS / BROADCAST_WAP_PUSH), HeadlessSmsSendService (SEND_RESPOND_VIA_MESSAGE), MainActivity intent filters (sms:, smsto:, mms:, mmsto:, text/plain).
- Check that each one requires the right permission and that internal receivers (scheduled send, recovery alarm, MMS result, Trash) are not exported.
- MmsFileProvider: not exported; only temporary grants to the system MMS service; path traversal.
- PendingIntents: all are immutable, except where a mutable one is required (inline reply); explicit targets.

## 2. Untrusted input
- External compose intents: recipients and body length limits, no file URIs accepted.
- MMS PDU parser: fuzz with malformed, truncated and oversized PDUs (extend the unit tests); limits on part count and size.
- Rule import (JSON): size limits, regex denial-of-service (catastrophic backtracking) and a time limit per rule.
- Backup files: header and iteration limits, decompression bomb (gzip size cap), wrong or forged files.

## 3. Data at rest
- Locations: SMS provider (Android), app database (rules, Spam, Trash, scheduled, categories), Direct Boot journal, Health counters.
- Trash and scheduled messages contain message text in app-private storage: allowBackup=false and no cloud backup; check that it is excluded from device-transfer backup (`dataExtractionRules`).
- The Direct Boot journal is device-protected: check that it is deleted after a record is saved.
- Backup crypto: PBKDF2 iteration count, AES-GCM nonce uniqueness, AAD coverage, password rules.

## 4. Privacy and logging
- Search for every `Log.` call, exception message and Diagnostics field: no message text, phone numbers or contact names.
- Crash recording stores only the exception type and frame.
- No INTERNET permission (verify on the merged manifest of the release APK, including libraries).
- FLAG_SECURE on all windows, including dialogs; notification lock-screen visibility.

## 5. App lock
- Content is not composed while locked; check that the task switcher, notifications and inline reply respect the lock.
- Process restart and configuration changes (rotation, language) must not bypass the lock.
- Timer edge cases: clock changes use elapsedRealtime.

## 6. Release integrity
- Signing key handling: key only in GitHub secrets and the owner's password manager. Delete the copy in project files once the owner confirms they saved it.
- Reproducible SHA-256 in CI logs; the release build is minified (R8) without breaking reflection.
- Dependency list and versions; check them against known CVEs.

## Tools
- Manual code review of the areas above.
- Unit tests and fuzz tests for the pure modules (`guard`, `backup`, `mms`).
- `aapt dump` / `apkanalyzer` on the release APK for the merged manifest and permissions.
- On-device checks with `adb shell am broadcast` / `am start` against exported components (owner's phone or an emulator).
