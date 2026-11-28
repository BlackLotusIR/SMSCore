# Contributing to SMS Core

Thanks for helping. A few ground rules keep the app safe:

1. **Never risk a message.** Incoming SMS must be saved before any filter or UI code runs. Nothing may be deleted without an explicit user action.
2. **No network.** Pull requests that add `INTERNET` or any network library will not be accepted.
3. **No message content in logs**, Diagnostics or crash records. Use counters and exception class names only.
4. **English and Persian.** Every user-visible string needs both, and layouts must work right-to-left.

## Development

- JDK 17, Android SDK 35. Run `./gradlew :guard:test :backup:test :mms:test` before opening a pull request.
- Logic that does not need Android belongs in the pure-Kotlin modules (`guard`, `backup`, `mms`) with unit tests.
- Keep pull requests focused, and describe how you tested on a real device.

## Reporting bugs

Use the issue templates. Please remove real phone numbers and message text from screenshots. The Diagnostics report (Settings → Advanced → Diagnostics → Share) is safe to attach: it contains no message text or numbers.
