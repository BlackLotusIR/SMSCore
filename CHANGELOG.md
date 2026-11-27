# Changelog

## 0.2 (versionCode 2), lab build

Built on the V0.1 source snapshot. The package name, receive path design, journal format and diagnostic counter names are kept.

### New
- Threaded Compose messenger: conversation list (pin, archive, mute, mark read/unread, multi-select, delete with confirmation), conversation view with delivery states, SIM labels, copy, forward, share, details, drafts, segment counter, contact names and photos, search across names and message text, new message with contact picker.
- Guard rules engine (`guard` module) with Persian normalization, AND/OR/NOT conditions, priorities, allowlist (Keep) rules, OTP and contact protection, regex time budget, fail-open, rule tester, templates, JSON import/export.
- Simulation (dry run) over existing messages, with preview-then-confirm historical hiding.
- Spam screen: review, restore, restore and always allow the sender. Hidden messages are never deleted.
- Notifications: MessagingStyle, quick reply, mark as read, "Copy code" for one-time codes, lock-screen privacy and preview levels, a quiet Guard channel.
- Diagnostics: role, permissions, notifications, SIMs, per-SIM receive counts, recovery queue, counters, last error, Guard audit log, sanitized shareable report.
- English and Persian (RTL) UI. Per-app language on Android 13+.

### Fixed or changed from V0.1
- Recovery records are now replayed automatically after 30 s (up to 5 attempts, then manual) and reconciled by address, receive time and exact text, so a crash between saving and cleanup no longer leaves an ambiguous duplicate. Records are never discarded unsaved.
- Guard runs only after the SMS is in the Android store (save first, filter later).
- Per-part send results are stored in SQLite. Partial multipart failures are shown as "x of y parts failed". Messages stuck in the outbox for more than 10 minutes show "Status unknown". Manual retry asks for a SIM and warns about duplicates.
- Respond-via-message now sends when the SIM is unambiguous (in the intent, or only one SIM active) and otherwise refuses with a notification.
- The 5-second polling refresh was replaced with content-change observation.

### Known limitations
See README > Known limitations (no MMS, no Direct Boot, no backup/restore yet).
