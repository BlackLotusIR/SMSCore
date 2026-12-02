<p align="center">
  <img src="docs/icon.svg" width="96" alt="SMS Core icon">
</p>

<h1 align="center">SMS Core</h1>

<p align="center">
  <b>A private, offline SMS app for Android with a spam filter you can actually read.</b><br>
  English and Persian (فارسی) · Dual SIM · No internet permission
</p>

<p align="center">
  <a href="https://github.com/BlackLotusIR/SMSCore/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/BlackLotusIR/SMSCore?label=release"></a>
  <a href="https://github.com/BlackLotusIR/SMSCore/actions/workflows/build-apk.yml"><img alt="Build" src="https://github.com/BlackLotusIR/SMSCore/actions/workflows/build-apk.yml/badge.svg"></a>
  <img alt="Android 10+" src="https://img.shields.io/badge/Android-10%2B-3DDC84">
  <a href="LICENSE"><img alt="License" src="https://img.shields.io/github/license/BlackLotusIR/SMSCore"></a>
</p>

---

SMS Core replaces your phone's default messaging app (such as Samsung Messages). It keeps every message on your phone, never connects to the internet, and filters spam with **Guard**: your own rules plus a smart filter that learns from your answers, all running on the device and explaining every decision.

## Screenshots

<table>
  <tr>
    <td align="center" width="25%"><img src="docs/screenshots/1_inbox.png" width="200" alt="Inbox"><br><sub><b>Inbox</b><br>Conversations, pinned chats and unread filter</sub></td>
    <td align="center" width="25%"><img src="docs/screenshots/2_spam.png" width="200" alt="Spam"><br><sub><b>Spam</b><br>Hidden, not deleted, with the reason for each message</sub></td>
    <td align="center" width="25%"><img src="docs/screenshots/3_smart_filter.png" width="200" alt="Smart filter"><br><sub><b>Smart filter</b><br>Off, Preview only or On, and it learns from your answers</sub></td>
    <td align="center" width="25%"><img src="docs/screenshots/4_mark_as_spam.png" width="200" alt="Mark as spam"><br><sub><b>Mark as spam</b><br>Long-press a message to move it to Spam</sub></td>
  </tr>
</table>

<p align="center"><sub>Shown in English. The app is also fully available in Persian (right-to-left). All names, numbers and messages are made up.</sub></p>

## Why SMS Core

- **Nothing leaves your phone.** The app has no `INTERNET` permission at all. CI fails the build if one ever appears.
- **Save first, filter later.** Every incoming SMS is saved before any filter runs, so a filter mistake can never lose a message.
- **Nothing is deleted automatically.** Spam is hidden, not deleted. Deleted messages go to Trash until you remove them yourself.
- **Made for Persian.** The UI is fully right-to-left. Text direction follows each message's own language. Filters understand Persian/Arabic letter variants and digits.

## Features

| | |
|---|---|
| 💬 **Messaging** | Conversations, dual-SIM send with a SIM picker, delivery reports, drafts, pinned and archived chats, categories, search, scheduled messages |
| 🛡️ **Guard spam filter** | Custom rules (contains, whole word, regex and more), keyword templates, protection for one-time codes, bank transactions and contacts, simulation on past messages |
| 🧠 **Smart filter** | Three levels: High hides silently, Medium hides with a notification, Low stays in the inbox without one. Also weighs links, sender type and scam topics, and learns on the phone from **Mark as spam** / **Not spam**. Starts in preview mode |
| 🗑️ **Spam and Trash** | Review, restore or permanently delete. Messages deleted together stay grouped |
| 🔒 **Privacy** | Optional app lock (fingerprint, face or screen lock) with a timer, hidden lock-screen previews, an encrypted backup format |
| 🔗 **Safe links** | Links and phone numbers are tappable in normal chats (with a confirmation) and plain text in Spam and Trash |
| 🖼️ **MMS** | Receive, view and send pictures; optional group MMS |
| 🩺 **Diagnostics** | Counters and a self-test, shareable without any message text or numbers |
| 👤 **Names** | Give unsaved numbers a name inside the app, or add them to Contacts |
| ⬆️ **Updates** | When installed from Cafe Bazaar, asks the Bazaar app on the phone for a newer version (Settings → Updates). SMS Core itself still has no internet permission |

## Install

1. Download `SMSCore_V<version>-release.apk` from the [latest release](https://github.com/BlackLotusIR/SMSCore/releases/latest).
2. Optionally, check its SHA-256 against the one in the release notes.
3. Open the file and install it. On Android 13 and later you may need to allow restricted settings once: App info → ⋮ → Allow restricted settings.
4. Open SMS Core and choose **Set as default SMS app**.

**Switching back** is always possible: Settings → Open default apps. Your messages live in Android's own SMS storage, so your previous app shows all of them, including those hidden by Guard.

Persian install and test guide: [`docs/TESTING_FA.md`](docs/TESTING_FA.md)

## Privacy

SMS Core collects nothing, sends nothing and has no servers. Read the [privacy policy](https://blacklotusir.github.io/SMSCore/privacy.html) and the [security review](docs/SECURITY_REVIEW.md).

## Design principles

1. **Save first, filter later.** Every incoming SMS is journaled, then written to the Android SMS store synchronously in the receiver. Guard runs only after that, so a filter bug cannot lose a message.
2. **No automatic deletion.** Guard "quarantine" is app-level metadata that hides a message inside SMS Core. The SMS stays in the Android store, so switching back to another messenger shows everything.
3. **Fail open.** Any filter error keeps the message in the inbox and is counted in Diagnostics.
4. **Explicit SIM.** With two active SIMs you always choose one. A chosen SIM that is no longer active causes a refusal, never a silent fallback.
5. **No automatic resend.** Failed or uncertain sends are shown as such. Retry is a user action with a duplicate warning.

## Modules

| Module | What it is |
|---|---|
| `guard/` | Pure Kotlin rules engine (no Android). Persian normalization, conditions, priorities, protection, regex timeout, simulation, link/phone detection, recipient validation. Unit-tested. |
| `backup/` | Pure Kotlin encrypted backup format (PBKDF2-HMAC-SHA256 + AES-256-GCM, bounded parsing). Unit-tested. |
| `mms/` | Pure Kotlin MMS PDU encoder/parser with bounds checks. Unit-tested. |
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
3. Otherwise the first matching **Hide in Spam** rule applies, **unless** protection keeps it: messages that look like one-time codes, bank transactions (an amount and no link), and saved contacts (all on by default, with a warning before turning off).
4. No rule matched: the **smart filter** decides (if it is on), with the same protections.
5. Otherwise keep.

### Smart filter

Off, **Preview only** (the default: hides nothing, and the simulation shows what it would hide) or **On**. It gives each message a level:

- **High**: hidden in Spam silently. **Medium**: hidden in Spam with a notification. **Low**: kept in the inbox without a notification.
- The level comes from the built-in keyword lists (for service senders such as advertising lines, short codes and named senders) and from a score: links (short links, unusual addresses, a link from a personal number), scam topics with a link, advertising lines, percent discounts and what you said about the sender.
- **Learning on the phone.** Mark as spam, Not spam and deleting from Spam teach a small Naive Bayes model. It stores only hashed counts in a fixed 512 KB file, never message text, numbers or senders, and starts helping after 20 examples of each kind. **Learn from my messages** can teach it from Spam and from your contacts' messages; each message is counted once. **Forget what it learned** clears it.
- Every hidden message shows why, for example "Smart filter (score 82): link from a personal number, short link".

Conditions: body or sender text (contains, exact, starts/ends with, whole word, wildcard, regex, optional case sensitivity), sender is a contact / short code / alphanumeric ID, looks like OTP, contains a link, received on a given SIM. Each can be negated (NOT) and combined with ALL (AND) or ANY (OR).

Persian matching normalizes Arabic ي/ك/ى to Persian ی/ک, Persian and Arabic-Indic digits to Latin, removes diacritics, tatweel and zero-width/bidi marks, turns ZWNJ into a space and collapses whitespace. The original text is never changed. Regex runs on the original text with a 50 ms budget per message, so a pathological pattern stops and does not match.

**Simulation** runs every rule over the newest 2,000 incoming SMS and writes nothing. You can then hide exactly the listed messages after a confirmation. Rules can be imported and exported as JSON. Imported rules start switched off.

## Build from source

Requirements: JDK 17 and Android SDK Platform 35.

```bash
./gradlew :guard:test :backup:test :mms:test   # unit tests (JVM only)
./gradlew :app:assembleRelease                 # minified release APK
```

CI (`.github/workflows/build-apk.yml`) runs the tests on every push, then builds and signs the release and debug APKs. It also checks the final APKs for forbidden permissions. Signing keys live only in repository secrets and are never committed.

## Known limitations

- **MMS:** receive, download, view and save pictures; send up to 3 pictures with text; optional group MMS. Not tested on a device yet, because MMS is not active on the owner's SIM. Video, audio, contact cards and slideshows are stored, but only pictures and text are shown. Guard does not filter MMS.
- **Backups** cover SMS, rules, Spam status, conversation flags, categories, names for numbers and settings. They do not include MMS.
- **Scheduled messages** that are more than 6 hours late (phone off or locked) are not sent automatically. Messages with pictures cannot be scheduled.
- **Trash:** MMS are not kept in Trash.
- **Direct Boot:** on most devices Android holds incoming SMS until the first unlock and then delivers them. The Diagnostics counter `received_locked` shows whether this device delivered any while locked.
- **Installing from an APK file:** on Android 13+, the app must be allowed once under App info > ⋮ > Allow restricted settings. The setup card explains how.
- **SIM:** the sender and incoming SIM come from platform metadata. When the platform does not report the SIM, it is shown as unknown, never guessed. SIM-scoped rules use subscription IDs, which can change after a SIM swap.
- **One-time codes:** the OTP heuristic is deliberately broad, so some ads that contain "code" plus a number stay in the inbox. This errs on the safe side.

## Contributing

Bug reports and ideas are welcome. Please use the [issue templates](https://github.com/BlackLotusIR/SMSCore/issues/new/choose) and read [CONTRIBUTING.md](CONTRIBUTING.md). Report security problems privately as described in [SECURITY.md](SECURITY.md).

## License

[Apache License 2.0](LICENSE). AndroidX, Jetpack Compose, Material 3, Navigation and Kotlin coroutines are also Apache 2.0. No code was copied from other messengers.
