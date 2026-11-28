# Security policy

## Supported versions

Only the latest release receives fixes.

## Reporting a vulnerability

Please **do not open a public issue** for security problems.

Report them privately through GitHub: **Security → Report a vulnerability** on this repository (private vulnerability reporting). Include:

- the SMS Core version (Settings, at the bottom) and Android version
- steps to reproduce, and what an attacker could achieve
- **no real message content or phone numbers**. Use made-up examples.

You will get an answer within 7 days. Fixed issues are credited in the changelog if you wish.

## Design and review

- No `INTERNET` permission; CI fails the build if one appears.
- All data stays on the device. Android cloud backup and device transfer are disabled for app data.
- Backups are encrypted with a password (PBKDF2-HMAC-SHA256, AES-256-GCM).
- The full pre-1.0 review is in [docs/SECURITY_REVIEW.md](docs/SECURITY_REVIEW.md).
