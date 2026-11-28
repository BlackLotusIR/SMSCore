# V0.9 release-candidate test plan

V0.9 is the stability and compatibility release candidate. It adds no large features, only
the owner's two requests (schedule from New message, app lock timer), an on-device
self-test and crash recording. The goal is to show that what exists works, on more than one phone.

## How to report
1. Settings > Advanced > Diagnostics > **Run self-test**.
2. **Share report**. The report has counters, states and self-test results only, never message text or numbers.
3. Note the phone model, Android version and SIM setup.

## Regression checklist (run on every candidate)

| Area | Test | Pass when |
|---|---|---|
| Receive | 10 SMS from another phone, screen on and off | `received` = `saved`, all 10 visible once |
| Receive, locked boot | Reboot, do not unlock, send 3 SMS, unlock | All 3 visible once |
| Send | Send on each SIM, single and multipart (> 160 chars) | Delivered; `send_failed` unchanged |
| Guard | Enable a template, receive a matching SMS | In Spam silently; restore works |
| Spam/Trash | Move to Trash, restore, empty | Counts in Diagnostics match |
| Scheduled | From a conversation and from New message, 3 min ahead | Sent once, on time |
| Scheduled + reboot | Schedule 5 min ahead, reboot, unlock | Sent once |
| App lock | 30 s, 1, 2 and 5 min | Locks after the chosen time only |
| Backup | Create, restore on same phone | Verified; 0 added on restore |
| Update | Install the next build over this one | Rules, Spam, Trash, categories, scheduled kept |
| Role loss | Switch default SMS app away and back | Notification on loss; works after return |
| Battery | Battery optimized, 30 min screen off, receive SMS | Arrives on time |
| Self-test | Run self-test | All PASS (Scheduled may warn if exact alarms are not allowed) |

## Compatibility matrix (fill in)

| Phone | Android | SIMs | Self-test | Checklist | Notes |
|---|---|---|---|---|---|
| Samsung SM-S918B | 17 (API 37) | 2 (physical) | | | Owner's phone |
| (second OEM, e.g. Pixel/Xiaomi) | | | | | Needed before 1.0 |
| (Android 10-12 phone, minSdk 29) | | | | | Needed before 1.0 |

## Known limitations at V0.9
- MMS not validated (MMS not active on the owner's SIM).
- Guard does not filter MMS; MMS are not kept in Trash; backups do not include MMS.
- Only one OEM tested so far.
