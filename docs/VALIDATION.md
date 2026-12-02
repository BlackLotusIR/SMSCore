# Validation report, V1.5

| Item | Result | Evidence |
|---|---|---|
| Guard unit tests (`./gradlew :guard:test`) | **Passed locally**: 45 tests, 0 failures (21 engine, 12 link/phone detection, 12 recipient validation) | Re-run in GitHub Actions for this commit |
| Backup format unit tests (`./gradlew :backup:test`) | **Passed locally**: 17 tests, 0 failures (new in V0.9.3: decompression bomb and oversized file rejected; round trip incl. Persian, emoji and 20,000-char text, 5,000 messages; wrong password; flipped bytes across header and ciphertext; truncation; non-backup file; newer format; short password; restore planning with identical messages and repeated restore) | Kotlin 2.1.0, JDK 21; also run in CI |
| MMS PDU unit tests (`./gradlew :mms:test`) | **Passed locally**: 8 tests, 0 failures (notification-ind built byte-by-byte from the spec; send-conf; send-req round trip with Persian text, subject and emoji; retrieve-conf with unknown headers; notify-resp; 200 KB part; truncated input) | Also run in CI |
| Kotlin type-check of all app code against the Android 15 API (API 35) | **Passed** | Same JVM harness as V0.2 (Compose desktop 1.7.3 plus stubs). Not an Android build. |
| Android Gradle build (`:app:assembleDebug`, AGP 8.7.3) | **Passed** for V1.5 (commit 32ec12e, run 46406632072 in the private test repo): unit tests passed; debug and release APKs built and signed with the stable key; permission check passed. `SMSCore_V1.5-release.apk` SHA-256 `9f5e007474a819b7698fc4f43867d2ab725c16cbce438e0810e78f15a88e3b2a`; `SMSCore_V1.5-debug.apk` SHA-256 `9feb71657961bf2a72d306ad8a79941a370294152dd1ceb84ac6fb1452b79e26`. The public release APK is rebuilt by the Publish release workflow; its checksums are in that release's SHA256SUMS.txt. Previous: V1.4 (commit a43e543, run 46161438231): unit tests passed; debug and release APKs built and signed with the stable key; permission check passed. `SMSCore_V1.4-release.apk` SHA-256 `1f018a695b3bd1a67799dd025368ac3dcec87ce4c0ebed82396985794a978508`; `SMSCore_V1.4-debug.apk` SHA-256 `4cdddbeb4ca6df53e8103e287f3096d04e9436bcdd1570c2b295d570c81ada07`. Previous: V1.3 (commit 959deb1, run 46159160131): unit tests passed; debug and release APKs built and signed with the stable key; permission check passed. `SMSCore_V1.3-release.apk` SHA-256 `b6932b27e2a16d7a2deb1e85efb10ec09fcc524939073d41e6ba428b58ab8499`; `SMSCore_V1.3-debug.apk` SHA-256 `15dc01dd9a72253ee934db535da90fc3b6a810f8a2946bd4d2aadd0ae271896c`. Previous: V1.2 (commit cb1ce4f, run 46147219365): unit tests passed; debug and release APKs built and signed with the stable key; permission check passed. `SMSCore_V1.2-release.apk` SHA-256 `4d162f00aedb38c3f04271afe7b973b3d282aa965fd2c94d30cf0d8403ddeb8c`; `SMSCore_V1.2-debug.apk` SHA-256 `c16cad03b9a9bb9ef7a68934df90244d144dabdf71a653af31324603c60229fc`. Previous: V1.1 (commit 1d08c04, run 46145039828): unit tests passed; debug and release APKs built and signed with the stable key; permission check passed. `SMSCore_V1.1-release.apk` SHA-256 `ae30b7bb7e3ac96177341374d4b7b005ff009b0cd912d4ba0f7abc807c66504f`; `SMSCore_V1.1-debug.apk` SHA-256 `34a749548454ad5c847594f4d07a777b4bbf88f1510844044cf99621f8b488ab`. Previous: V1.0 (commit cb9a93d, run 46142621392): unit tests passed; debug and minified release APKs built and signed with the stable key; CI check confirmed no INTERNET/network-state/storage permission and a non-debuggable release APK. `SMSCore_V1.0-release.apk` SHA-256 `fe3173bc2df086b079a0d74589ecdb5c038dcda08231bcc6ded420f3b6a64d79`; `SMSCore_V1.0-debug.apk` SHA-256 `4d35ecc1949559dd5a6d9a22b3e7bc421ab122bbf70dd19ccf11b5adfbea8db8`. Previous: V0.9.3 (commit 70db7a4, run 46140305198): unit tests passed; debug and minified release APKs built and signed with the stable test key; new CI check confirmed no INTERNET/network-state/storage permission in either APK and a non-debuggable release APK. `SMSCore_V0.9.3-release.apk` SHA-256 `d5cc3f450a9adb597c15e76d0619c6a71cd78418c811f8e522b9481d971a3596`; `SMSCore_V0.9.3-debug.apk` SHA-256 `517ea899492eabdb52f6c92510d1f61119b3ed7d83e57251e04ee5351e3c97b7`. Previous: V0.9.2 (commit a66e5a8): unit tests passed, APK built and signed with the stable test key. `SMSCore_V0.9.2-debug.apk` SHA-256 `58b2248f96d6f2907b9972aa2a4ca705942ff09113e9d6706c59f6e76ba639e7` (run 46137703131). Previous: V0.9.1 (commit ccbdc5a): unit tests passed, APK built and signed with the stable test key. `SMSCore_V0.9.1-debug.apk` SHA-256 `c9a347f417b07905f7ea7bd94432fc80608a54685ad0d5bb10b4da4180c67b75` (run 46136364093). Previous: V0.9 (commit 38937fb): unit tests passed, APK built and signed with the stable test key. `SMSCore_V0.9-debug.apk` SHA-256 `d61b8c4b04ac12e698469d331ff4270ee19b44e4c1dd5766d7c51c2f08d177cd` (run 46134470307). Previous: V0.8.1 (commit 07a77e1): unit tests passed, APK built and signed with the stable test key. `SMSCore_V0.8.1-debug.apk` SHA-256 `09e809e101b5987840f44d32f8de90ace75ff87579aac43d80a8a23ee1eea671` (run 46132295455). Previous: V0.8 (commit 8fcb362): unit tests passed, APK built and signed with the stable test key. `SMSCore_V0.8-debug.apk` SHA-256 `2e1905688bd01511af14b538541a3366022f539999f8af5c2608e4a17094d4f3` (run 46129015848). Previous: V0.7 (commit 538d55c): unit tests passed, APK built and signed with the stable test key. `SMSCore_V0.7-debug.apk` SHA-256 `ca7501bb23131a87c283afbb84417ffd35992c111d8076d26b451ed26a744791` (run 46125079624). Previous: V0.6 (commit d81d360): unit tests passed, APK built and signed with the stable test key. `SMSCore_V0.6-debug.apk` SHA-256 `72410e43799247eda522f70c38570bc879ef85750467d308909fea14254976db` | GitHub Actions run 46072829403 |
| Security review (`docs/SECURITY_REVIEW.md`) | **Code review done**: 9 findings, all fixed or already mitigated; accepted risks listed. On-device `adb` probing of exported components not done yet. | Commit 70db7a4 |
| Emulator smoke test (`.github/workflows/device-test.yml`, `.github/scripts/smoke-test.sh`) | **Passed** for V1.5 on Android 10, 12, 13, 14 and 15 (API 29, 31, 33, 34, 35; Pixel 6 profile, x86_64): install, default SMS app role, app starts, incoming SMS (sent by the emulator) saved to the SMS store, SENDTO smsto: opens SMS Core directly, VIEW sms:, legacy mms-sms type and plain-text share offer SMS Core and open without a crash, no crash, no ANR. Screenshots per version, Persian layout on API 33+. Emulators have no real SIM network, so real sending and delivery are not covered. | Run 46406631299 (private test repo, commit 32ec12e) |
| Real-device tests | V0.3/V0.3.1: Samsung SM-S918B, Android 17, two SIMs. 20 received, 20 saved, 0 receive errors; 2 locked reboots with 0 SMS delivered while locked (Android held them until unlock); owner reported no problems after V0.3.1, including SIM 2. V0.2: first test on Samsung SM-S918B, Android 17 (API 37), one SIM. 4 received, 4 saved, 0 errors, 1 send confirmed, Guard hide and restore worked. V0.4: owner's report shows 1 verified backup and 7 SMS restored with 0 failures. V0.5: owner could not test MMS (MMS not active on the SIM); picture send ended as "failed". V0.6: owner's report shows 41 received, 41 saved, 0 receive errors, 3 Spam deletes, 3 restores; Pin/Archive found broken (fixed in V0.7). V0.7: owner's report shows Trash used (1 trashed, 1 restored, 0 failures); composer gap and menus reported (changed in V0.8). V0.8: owner found App lock not turning on and a Diagnostics layout gap (both fixed in V0.8.1). V0.8.1: owner asked for scheduling from New message and an app lock timer (added in V0.9). V0.9: owner reported RTL direction, Trash grouping and small icons (fixed in V0.9.1). V0.9.1: owner asked for tappable links/numbers outside Spam (added in V0.9.2). V0.9.2: owner reported no problems. V0.9.3: owner tested the release APK and reported no problems. V1.0 has the same code as V0.9.3 except the version number and the Settings About text. Owner tested V1.0 and asked for names, full titles and a pinned card (added in V1.1). V1.1: owner reported names wrapping, a pinned card without previews, and asked to remove screenshot protection (all changed in V1.2). V1.2: owner found a leftover lab-build dialog and asked for a denser list with Samsung-like avatars (changed in V1.3). V1.3: owner found invalid recipients accepted, sends filed under "Unknown", and no default SIM in New message (fixed in V1.4). V1.4: owner asked for one-line previews and working "share as SMS" from other apps (added in V1.5). V1.5: owner tested the test build and reported no problems. See docs/RC_TEST_PLAN.md. | Owner's sanitized Diagnostics report |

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

## V0.4 items that need a device

| Test | How | Expected |
|---|---|---|
| Backup | Settings > Backup and restore > Create, save to Downloads | "Backup verified" with the right SMS count |
| Wrong password | Restore with a wrong password | "Wrong password, or the file is damaged"; nothing changes |
| Restore on the same phone | Restore the backup just made | Preview says 0 to add, all already on the phone |
| Real restore | Delete one test conversation, restore | Only that conversation's messages come back, once; hidden ones return to Spam |
| Restore twice | Restore the same file again | 0 added |
| Rollback | See docs/TESTING_FA.md | Messages stay in the Android SMS store |

## V0.5 items that need a device

| Test | How | Expected |
|---|---|---|
| Receive picture MMS | Send a picture from another phone (mobile data on) | Placeholder appears, then the picture within a minute; `mms_downloaded` increases |
| Data off | Turn mobile data off, receive an MMS | "Download failed" with Retry; turn data on and tap Retry |
| Send picture | Attach a photo and send on each SIM | Arrives on the other phone; `mms_sent` increases |
| Group MMS | Receive a group MMS (3+ people) | One conversation with all participants |
| Locked boot | Reboot, do not unlock, receive an MMS, then unlock | Downloads after unlock |

## V0.6 items that need a device

| Test | How | Expected |
|---|---|---|
| Delete selected | Spam > long-press 2 messages > Delete > Delete permanently | Confirmation shows count and last backup; both disappear from Spam and from the phone's SMS store; `spam_deleted` = 2 |
| Cancel | Same, but press Cancel | Nothing changes |
| Empty Spam | ⋮ > Empty Spam > Delete permanently | Spam is empty; other conversations untouched |
| Restore still works | Hide a message with a rule, tap it > Restore | Back in the conversation |
| Look | Light and dark theme, English and Persian (RTL) | Large title, cards, pill bottom bar, compose button above the bar; nothing cut off |

## V0.7 items that need a device

| Test | How | Expected |
|---|---|---|
| Pin / Archive | Long-press a conversation > Pin; another > Archive | Pinned one moves to top; archived one moves to ⋮ > Archived |
| Spam to Trash | Spam > select 2 > 🗑 > Move to Trash | Gone from Spam; both in Trash marked "From Spam"; `trashed` = 2 |
| Restore from Trash | Trash > tap one > Restore | Spam message returns to Spam; a conversation message returns to its conversation |
| Delete a conversation | Delete a test conversation | Its SMS appear in Trash; restoring brings them back |
| Empty Trash | Trash > ⋮ > Empty Trash > Delete permanently | Trash empty; `trash_purged` increases |
| Templates | Guard > ⋮ > Templates | Two Persian keyword templates; add one, preview with Simulation, then enable |
| Update | Install over V0.6 | Rules, Spam and settings kept (database upgraded to schema 2) |

## V0.8 items that need a device

| Test | How | Expected |
|---|---|---|
| Message box | Open a conversation | No empty band under the box; with the keyboard open the box sits right above it |
| Schedule | + > Schedule message > In 1 hour (or pick a time 3 minutes ahead) | Card "Scheduled for …" in the conversation; sent at that time; `scheduled_sent` = 1 |
| Cancel / Send now | Schedule, then Cancel; schedule again, then Send now | Cancel removes it; Send now sends once |
| Reboot | Schedule 5 minutes ahead, reboot, unlock before it is due | Still sent on time |
| Missed | Schedule, turn the phone off for longer than 6 hours past the time | Marked "Not sent"; notification; not sent automatically |
| App lock | Settings > Privacy > App lock; leave the app for 1 minute | Asks for fingerprint/face/PIN; cancel keeps it locked |
| Statistics | Messages ⋮ > Statistics | Numbers match roughly what you expect |

## V0.8.1 items that need a device

| Test | How | Expected |
|---|---|---|
| App lock | Settings > Privacy > App lock | Fingerprint/PIN prompt; after success the switch stays on; leaving for 1 minute locks the app |
| Diagnostics | Open Diagnostics | No blank area between Status and SIM cards |
| Categories | "+" chip > name "Bank"; select 2 conversations > ⋮ > Move to category > Bank | "Bank" chip shows only those 2 |
| Delete category | Long-press "Bank" > Delete category | Chip gone; conversations still in All |
| Silent templates | Add Medium template, enable, receive a matching SMS | Goes to Spam with no notification |
