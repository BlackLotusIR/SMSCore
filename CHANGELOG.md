# Changelog

## 1.8 (versionCode 23): smart spam engine

### Added
- **Three spam levels from the keyword lists** (owner's choice). **High**: hidden in Spam silently. **Medium**: hidden in Spam with a notification. **Low**: stays in the inbox without a notification. The smart filter uses these levels when it is **On**; links, the kind of sender and what it learned can raise a message to a higher level. Keywords alone set the level only for service senders (advertising lines, short codes, named senders): from a personal 09xx number, or from a sender you said "Not spam" for, they only add points, so everyday chat is not hidden by one word.
- **Keyword lists reviewed by the owner**: new High words for loans and Hajj deposits; everyday chat phrases removed or kept Low; words that real operator, delivery, pay-later and Hajj messages also use are Medium (hidden with a notification).
- **Discount codes are no longer treated as one-time codes**, so «کد تخفیف 5050» is not protected from the filter. Real verification codes still are.
- **Learning on the phone.** Mark as spam, Not spam and deleting from Spam now also teach a small on-device model (Naive Bayes on words and word pieces). It only stores hashed counts in a fixed 512 KB file, never message text, numbers or senders, and it starts helping after 20 spam and 20 wanted messages. Guard → Smart filter → **Learn from my messages** teaches it from what is already on the phone: messages in Spam as spam, messages from your contacts as wanted. Each message is counted once: tapping it again only learns new messages, and changing your answer for a message moves it instead of counting it twice. **Forget what it learned** clears it.
- **Rule templates follow the levels.** The High template hides silently and the Medium template hides with a notification. Low words stay in the inbox through the smart filter, so the Low template is gone and an existing Low template rule is switched off once. Template rules you already added get the new keyword lists once (their on/off switch and order are kept). The rule actions you can pick are unchanged.
- **Smart filter (preview first).** When no Guard rule matches, SMS Core now gives the message a spam score on the phone. The score uses the owner's keyword lists (high, medium and low), links (short links, unusual addresses, a link from a personal 09xx number, scam topics such as ابلاغیه or یارانه with a link), advertising lines (1000/2000/3000/5000…), percent discounts, what you said about the sender before, and what the on-device model learned from your answers. Guard has a new **Smart filter** card with **Off**, **Preview only** (the default) and **On**. Preview only hides nothing, and "Simulate on existing messages" lists what it would hide with the reasons. On applies the High, Medium and Low levels above. Rules still come first, and protected messages are never hidden. Everything runs on the phone: SMS Core has no internet permission and nothing leaves the phone.
- **Mark as spam.** Long-press a received SMS: **Mark as spam** moves it to Spam (nothing is deleted). "Not spam" and deleting from Spam also count as answers. Only per-sender counts are kept, never message text, and Guard can **Forget what it learned**.
- **Bank transactions are protected** like one-time codes: deposit, withdrawal and balance messages with an amount and no link are never hidden by rules or the smart filter. It can be turned off in Guard → Protection.
- Matching now also treats ة and ۀ as ه.

### Fixed
- **"Hide in Spam + notify" now shows a visible notification.** It used the quiet Guard channel, which many phones (Samsung included) put under "Silent" with no status bar icon, so it looked like nothing appeared. It now uses a new **Spam with notification** channel (normal importance; you can change its sound in Android's notification settings). The "notify about hidden messages" switch stays quiet as before.

## 1.6 (versionCode 21): separate conversations, in-app updates

### Added
- **In-app updates through Bazaar** (Cafe Bazaar's BazaarUpdater SDK 1.2.0). When the app opens, SMS Core asks the Bazaar app on the phone whether a newer version exists and offers "Update" or "Later". If Bazaar already downloaded the update but could not install it (seen on some Xiaomi phones), the prompt offers "Install" instead. Settings has a new **Updates** card: check now, turn the start-up check off, and turn on Bazaar's daily automatic updates (Bazaar 26.2.0+).
- SMS Core still has **no INTERNET permission**: it only talks to the Bazaar app on the phone, and Bazaar does the download. Without Bazaar nothing is shown. The start-up check runs at most every 6 hours, and "Later" keeps it quiet for a day.

### Fixed
- **A new message to a second person no longer joins the first person's conversation.** Sending a new message to one number and then another new message to a different number put both into one conversation with both names, and every later reply went to both. New SMS used a conversation id from Android's `getOrCreateThreadId`, which on the tested Samsung phone returned the same conversation for two different new numbers. SMS Core now lets the SMS store file each sent SMS by its own number, as it already does for received SMS. If the store ever files a new SMS with another number, Diagnostics counts it as `thread_mixed`.
- **Conversations that were already mixed can be separated.** A one-to-one conversation (no MMS) that holds SMS of several numbers shows a card: "Messages to different people", with **Separate**. Each number then gets its own conversation. Every SMS is copied first and the original is removed only after its copy is saved; messages hidden by Guard stay where they are. If the phone puts two numbers together again, it stops and nothing is lost.
- **Deleting an unread message now clears its notification and the app-icon badge.** After a delete, the conversation's notification is removed when nothing unread is left (or quietly updated), and the Spam notice goes once Spam is empty.
- In Persian, Spam, Guard simulation and the rule test showed the reason in English ("Matched rule ..."). Reasons now follow the app language.

### Changed
- **Back cancels a selection.** With conversations, Spam or Trash items selected, the Back key or gesture now clears the selection, like Samsung Messages, instead of leaving the app with the items still selected.
- **Selected rows show a check instead of the avatar.** The whole avatar turns into a filled circle with a check mark, like Samsung Messages, instead of a small tick on the picture.
- **Shorter delete warnings** for conversations, single messages and Spam.

## 1.5 (versionCode 20): one-line previews, share as SMS

### Changed
- **Previews read as one line of text.** In the conversation list, search, Spam, Trash, scheduled messages and Guard simulation, line breaks and repeated spaces become a single space, like Samsung Messages. For example, "Line one / line two" shows as "Line one line two". An opened conversation still shows every message exactly as received.

### Fixed
- **"Share as SMS" from other apps** now opens SMS Core's New message with the chosen number(s) and the text filled in. You can still add more recipients, change the text, or pick the SIM before sending. Supported forms:
  - `sms:` / `smsto:` / `mms:` / `mmsto:` links, opened with SEND, SENDTO or VIEW (before, VIEW was not handled)
  - the older `vnd.android-dir/mms-sms` type with an `address` extra
  - several numbers separated by commas or semicolons
  - text from `?body=`, `sms_body` or the shared text
- Only real phone numbers and service codes are taken from other apps; anything else is dropped.
- A second share while New message is already open now replaces it, instead of being ignored.
- A link such as `sms:0912…?body=Hi` could fail to read its text. Fixed.

## 1.4 (versionCode 19): New message fixes

### Fixed (from V1.3 test)
- **Messages to several recipients ended up in an "Unknown" conversation.** Each copy was filed under one shared multi-recipient thread. Now:
  - Each recipient's SMS goes into that person's own one-to-one conversation, where replies also arrive.
  - With one recipient, the conversation opens after sending. With several, you return to the list.
- **A conversation shows its numbers instead of "Unknown"** when the phone does not resolve its recipient list. The numbers are taken from the messages themselves, which also fixes the old "Unknown" thread on your phone.
- **Recipients must be phone numbers.** Typed text such as "abcde" is refused, with a message under the field.
  - Accepted: mobile and landline numbers (spaces, dashes and brackets are ignored), Persian digits, a leading "+", short codes, and service codes such as *4444#.
  - Pick names from the contact list.
  - 12 new unit tests.

### Changed
- **New message preselects a SIM:** Android's default SMS SIM, or else the SIM you used last time. You can still change it.

## 1.3 (versionCode 18): test-phase leftovers removed, list closer to Samsung Messages

### Removed
- The "Lab build: use a spare phone or test SIM" dialog. "Set as default" now opens Android's own confirmation directly.
- Outdated "not supported yet" wording:
  - Backups now say plainly that they contain SMS, not MMS.
  - Scheduling now says plainly that pictures can't be scheduled.
  - The Diagnostics MMS line now reads "MMS waiting for recovery".
- README status updated from "lab build" to stable, and the limitations list was rewritten.

### Changed
- **Denser conversation list.**
  - Avatar 46 dp (was 50).
  - Name 16 sp; preview 13.5 sp with tighter line spacing.
  - Less row padding.
- **New avatars.**
  - Saved contacts and named numbers get soft pastel circles with a light gradient and white initials: two letters for Latin names (e.g. "ST"), the first letter for Persian names.
  - Unknown numbers and sender IDs (e.g. bank names) get a light grey circle with a person; groups get a group icon.

## 1.2 (versionCode 17): one-line names, screenshots allowed

### Fixed
- **Names no longer wrap in the conversation list.** In V1.1 an empty spacer took half the row, so even short names went to two lines. The name now uses all the width except the time, on one line like Samsung Messages. Only a name too long for the whole row ends with "…".

### Changed
- **Pinned card shows full rows.** Each pinned conversation shows its name, time, a two-line preview and the pin icon, the same as the main list. Before, the card showed only large avatars with names.
- **Screenshot protection removed** at the owner's request. Screenshots and screen recording work everywhere in SMS Core.
  - With App lock on, the Recents preview stays blank on Android 13 and later.

## 1.1 (versionCode 16): names for numbers, full titles, pinned card

### New
- **Names for numbers that are not contacts.** In a conversation, the ⋮ menu has "Add name". The name is shown in place of the number in the list, the conversation, notifications and search. It is kept in SMS Core backups.
  - "Add to contacts" opens the phone's Contacts app with the number filled in, so the name also shows in other apps.
  - Samsung Phone's "tags" cannot be read. They are stored in Samsung's own data, and Android gives other apps no way to reach it.
- **Pinned card.** In "All", pinned conversations appear as large avatars in one card at the top, showing unread counts. Tap to open, long-press to select.

### Changed
- The conversation list shows the full contact name or number, on two lines if needed.
- The inbox card saying Guard is hiding messages was removed. The Spam tab already shows the count.
- Database version 6 adds a `nicknames` table. The migration adds the table and changes nothing else.

## 1.0 (versionCode 15), first stable release

- Same features and code as 0.9.3, which the owner tested on the release APK and found no problems. Only the version and the About line in Settings changed (it no longer says "Lab build").
- The **release APK** (`SMSCore_V1.0-release.apk`: minified, not debuggable, signed with the stable key) is the build to install. The debug APK is still built for troubleshooting.
- Every build checks that the INTERNET, network-state and storage permissions are absent.
- Security review: `docs/SECURITY_REVIEW.md`.

## 0.9.3 (versionCode 14), release candidate: security review fixes

The full report is in `docs/SECURITY_REVIEW.md`.

### Security
- **Backups and device transfer:** Android's Google backup and the phone-to-phone transfer tool can no longer copy SMS Core's private data (Trash, scheduled messages, settings). Use SMS Core's own encrypted backup to move data.
- **Restoring a backup file:** a damaged or crafted file can no longer use up the phone's memory (size caps on the file and its contents).
- **Importing rules:** files over 1 MB, more than 500 rules, or more than 50 conditions in one rule are refused.
- **MMS download:** files over 16 MB are refused before reading.
- **Other apps** can no longer make SMS Core open a specific conversation or the Spam folder; only SMS Core's own notifications can.
- **Diagnostics:** two error paths now keep only the error type, never any error text.
- **Release build:** CI now also builds a minified, non-debuggable release APK and fails the build if INTERNET or storage permissions ever appear.

### Fixed
- App lock: rotating the phone just after unlocking no longer asks to unlock again.

## 0.9.2 (versionCode 13), release candidate: tappable links and phone numbers

### New
- **Links and phone numbers are tappable in normal conversations.** They are underlined.
  - Tapping a link shows the full address with a warning. You choose Open in browser, Copy or Cancel.
  - Tapping a phone number offers Call, Send message, Copy or Cancel. Call opens the dialer and does not place the call.
  - SMS Core never opens anything by itself.
- **Never tappable:** messages in Spam, hidden messages shown in a conversation, and Trash all stay plain text.
- Detection handles:
  - links with http/https, www., or a bare domain such as `shop.ir/x`
  - Iranian and international numbers, including Persian digits and spaces
- These are ignored: one-time codes (fewer than 7 digits), card numbers (more than 15 digits), dates and email addresses.
- New pure-Kotlin `TextLinks` in the guard module, with 12 unit tests.

## 0.9.1 (versionCode 12), release candidate: text direction, Trash grouping

### Fixed (from V0.9 test)
- **Text direction for every language.** Message text now takes its direction from its own content, not from the app language. Persian, Arabic, Hebrew, Urdu and other right-to-left scripts read and align right-to-left even in an English UI, and English stays left-to-right in a Persian UI. This applies to:
  - message bubbles
  - conversation previews
  - search results
  - Spam, Trash and scheduled messages
  - the message box while you type
- **Trash groups a deleted conversation.** When a conversation is deleted, its messages show in Trash as one item ("3 messages from one conversation"), and one Restore brings them all back. Single deleted messages still show on their own. Items deleted before this version stay separate. Database schema 5.
- **Bigger icons:** the add-category + is now a larger icon, and the search icon on Messages is one size larger.

### Docs
- `docs/SECURITY_REVIEW_PLAN.md`: the security review that runs before V1.0.

## 0.9 (versionCode 11), release candidate: stability and compatibility

### New
- **Schedule from New message.** The New message screen now uses the same message box as conversations: + > Picture or Schedule message. After scheduling, the conversation opens; for a brand-new contact, the Scheduled list opens.
- **App lock timer:** choose 30 seconds, 1, 2 or 5 minutes before the app locks again (Settings > Privacy).
- **Self-test** (Settings > Advanced > Diagnostics > Run self-test). These are read-only checks, and nothing is changed or sent:
  - database integrity
  - SMS store access
  - default-app role
  - recovery journals
  - Guard rules
  - an in-memory backup encryption round trip
  - notifications
  - scheduled-message alarms
  - Trash
  - recorded crashes

  The results are added to the shared Diagnostics report.
- **Crash recording.** An app crash is recorded as its type and SMS Core code location only (never the error message, which could contain text or numbers). Diagnostics shows the count and the last one.
- `docs/RC_TEST_PLAN.md`: regression checklist and compatibility matrix for the release candidate.

## 0.8.1 (versionCode 10), lab build: categories and V0.8 fixes

### New
- **Categories.** On Messages, tap the "+" chip to create a category; it appears as a chip next to All and Unread. Select conversations, then ⋮ > Move to category. Long-press a category chip to rename or delete it. Deleting a category keeps its conversations. A conversation has at most one category. Categories are included in backups (matched by name on restore).
- Database schema 4 (adds categories; existing data kept).

### Fixed (from V0.8 test)
- **App lock did not turn on.** The required USE_BIOMETRIC permission was missing, so the fingerprint/PIN prompt was refused silently. Added, and a message now appears if verification fails.
- **Diagnostics blank space.** A long "last error" value squeezed its label to zero width, and the label wrapped one letter per line. Labels and values now share the row.
- **All Guard templates hide silently** (High, Medium and Low priority), as requested. Rules already added from the Medium/Low templates are switched to silent once on update.

## 0.8 (versionCode 9), lab build: scheduled send, app lock, statistics

### New
- **Scheduled send.** In a conversation, tap + and choose Schedule message. You can pick "In 1 hour", "Tonight", "Tomorrow" or any date and time.
  - The message waits in the conversation with Send now and Cancel. ⋮ > Scheduled messages lists all of them.
  - Each message is sent once at most. It moves from "pending" to "sending" in one database step, so a crash can never send it twice. A send that was interrupted is marked failed and is not retried automatically.
  - If the phone was off or locked and a message is more than 6 hours late, it is not sent. It is marked "missed" and you get a notification. Failed messages notify you too.
  - Exact timing needs "Alarms and reminders" access. The dialog offers a link to allow it. Without it, Android may send a few minutes late.
  - Text only; pictures can't be scheduled yet.
- **App lock** (Settings > Privacy). It asks for your fingerprint, face or the phone's screen lock when SMS Core opens and after 30 seconds in the background. Turning it on asks you to authenticate first. It needs a screen lock on the phone.
- **Statistics** (Messages ⋮), computed on the phone, counts only:
  - Totals for received, sent and failed messages, and conversations.
  - The last 30 days, and a 6-month chart.
  - Hidden, Trash and Scheduled counts.
  - The Guard rules that matched most, and the most frequent senders in Spam.
- Database schema 3 (adds the scheduled table; existing data kept). New permission: SCHEDULE_EXACT_ALARM (still no INTERNET).
- Diagnostics counters: `scheduled_created`, `scheduled_sent`, `scheduled_failed`, `scheduled_missed`, `app_unlocked`.

### Changed (from V0.7 test)
- **Message box redesigned.** The blank band under the text box is gone; the navigation-bar space was being added twice (this also tightens the bottom of other screens). The text box is now a filled rounded field without an outline. The send button is a round button that turns colored when there is something to send. The + button opens Picture and Schedule message.
- Backup and restore and Diagnostics are only in Settings > Advanced. Trash is no longer in Settings; it is in Messages ⋮ and Spam ⋮. Activity log is no longer in the Guard menu; it is in Settings > Advanced.
- Guard templates replaced with the owner's three lists:
  - High priority (19 phrases) hides matches.
  - Medium priority (21 phrases) hides matches and notifies you.
  - Low priority (11 phrases) hides matches and notifies you.
  - All are added switched off.

## 0.7 (versionCode 8), lab build: Trash, activity log and V0.6 fixes

### New
- **Trash.** Deleting text messages, from Spam, a conversation or a single message, no longer removes them for good. A copy is saved in SMS Core first, then the message leaves the phone's SMS store. Trash is reached from ⋮ on Messages and Spam, or from Settings.
  - Restore puts messages back. Messages that came from Spam go back to Spam; others go back to their conversation. A message that is already back (for example from a backup) is not duplicated.
  - Delete permanently and Empty Trash ask for confirmation and show your last backup time.
  - Nothing is ever removed from Trash automatically.
  - MMS (pictures) are not kept in Trash; deleting them is still permanent, and the confirmation says so.
- **Activity log** (Guard ⋮ or Settings): what Guard, Spam, Trash and backup did, newest first. It holds counts only, never message text.
- **Guard templates replaced** with the owner's two Persian keyword lists:
  - "Promotional keywords (high likelihood)" has 25 phrases and hides matches.
  - "Promotional keywords (medium likelihood)" has 30 phrases. It hides matches and notifies you. "OFF" only matches as a whole word.
  - Both are added switched off so you can preview them first. Contacts and one-time codes stay protected.
- Diagnostics: "In Trash" line and counters `trashed`, `trash_restored`, `trash_purged`, `trash_restore_failed`.
- Database schema 2 (adds the trash table; existing data is kept).

### Fixed (from V0.6 test)
- Pin, Archive, Mark as read/unread and Mute in the conversation list did nothing: the selection was cleared before the action ran. They now act on the selected conversations.
- "Mark as unread" has an icon.
- Spam: "Select all" is no longer in the ⋮ menu; it appears in the selection bar once a message is selected, as in the inbox.

## 0.6 (versionCode 7), lab build: new look and Spam cleanup

### New
- **Delete from Spam, on request only.** In Spam, long-press to select messages, then Delete; or use ⋮ > Empty Spam. A single hidden message can also be deleted from its "Restore" dialog. Every delete asks for confirmation first, says it cannot be undone from SMS Core, shows when the last backup was made, and offers "Back up first".
- **Safe delete.** Before deleting, each message is looked up again in the Android SMS store and must still have the same receive time and sender; otherwise it is skipped. Only the selected hidden messages are touched. The audit log records the count (no content) and Diagnostics counts `spam_deleted`.
- **New look, in the style of stock Samsung apps** (own icons and colors, not a copy):
  - Large centered screen titles with space above, so the top of the list is easy to reach one-handed. The small title appears in the action row when you scroll.
  - Conversations and Spam are shown as rounded cards on a light grey background (pure black in dark mode), with inset dividers.
  - Filter chips "All" and "Unread" on the Messages screen.
  - Orange unread count badges; grey person avatar for numbers that are not contacts.
  - Round floating compose button.
  - Floating pill-shaped bottom bar with three tabs: Messages, Guard, Spam (with count). Settings moved to the ⋮ menu of each tab.
  - Guard and Settings use the same large title and rounded groups.
- Messages ⋮ menu now also links to Backup and restore.

### Unchanged rules
- Nothing is ever deleted automatically. Guard only hides; deleting needs your explicit confirmation each time.

## 0.5 (versionCode 6), lab build: MMS

### New
- **Receiving MMS, save first.** The WAP push is journaled, then the MMS notification is saved in the Android MMS store as a placeholder (it appears in the conversation as "MMS · Not downloaded yet · size"), and only then is the journal record retired. The download never decides whether the MMS is kept.
- **Download through Android's MMS service** (`SmsManager.downloadMultimediaMessage`), so SMS Core still has no INTERNET permission. The full message (text, pictures, other parts, sender, recipients) is stored, then the placeholder is removed. The carrier is told the message was retrieved (M-NotifyResp.ind).
- **Download button, retry and expiry.** If a download fails (e.g. mobile data off), the placeholder stays with Retry; an alert explains why. Expired MMS are marked as expired. Auto-download can be turned off in Settings > MMS.
- **Recovery:** MMS notifications journaled by earlier versions (V0.1 to V0.4) or interrupted by a crash are turned into placeholders on the next start, so they can still be downloaded if the carrier has not expired them.
- **Group MMS receive:** conversations include the sender and other recipients (your own number is removed when the SIM reports it).
- **Sending pictures:** attach up to 3 pictures in a conversation. They are resized and compressed to fit the carrier's MMS size limit (300 KB if the carrier does not say). Stored in the outbox first, then sent; never retried automatically. Failed MMS show Retry.
- **Optional group messaging** (Settings > MMS): with several recipients, send one group MMS instead of separate SMS. Off by default.
- **Pictures:** tap to view full screen and save to a place you choose.
- Notifications show "Picture" or "MMS" for messages without text.
- Diagnostics counters: `mms_received`, `mms_download_started`, `mms_downloaded`, `mms_download_failed`, `mms_recovered`, `mms_send_requested`, `mms_sent`, `mms_send_failed`.
- New `mms` module (pure Kotlin): MMS PDU reader/writer (M-Notification.ind, M-Retrieve.conf, M-Send.conf, M-Send.req, M-NotifyResp.ind) with 8 unit tests. Written for SMS Core; no third-party code.

### Known limitations
- Not yet device-tested; MMS behavior depends on the carrier (APN/MMSC settings come from the phone).
- Guard does not filter MMS yet.
- Backups still do not include MMS (planned).
- Only pictures and text are displayed; other attachment types are stored but not shown.


## 0.4 (versionCode 5), lab build: encrypted backup and restore

### New
- **Encrypted backup** (Settings > Backup and restore). One file with all SMS (inbox, sent, drafts, failed), Spam status, Guard rules, conversation pin/archive/mute and settings. Protected by a password: PBKDF2-HMAC-SHA256 (200,000 iterations) and AES-256-GCM, with the file header authenticated. The payload also carries its own SHA-256 and record counts.
- **Saved only where you choose** (Storage Access Framework). SMS Core keeps no copy and sends nothing.
- **Verified after writing.** Every backup is read back from the chosen file, decrypted and compared with what was meant to be saved. The result ("verified" or "NOT verified") is shown, remembered, and included in Diagnostics.
- **Restore with preview.** Shows backup date, how many SMS will be added, how many are already on the phone and will be skipped, how many go back to Spam, new rules, and optional settings. Nothing changes until you confirm.
- **No duplicates, no losses.** Messages are matched by box, sender, time (ms) and exact text, never text alone. If the backup has a message k times and the phone has it e times, k − e copies are added, so identical legitimate messages are kept and restoring twice adds nothing the second time.
- **Restore never deletes or overwrites.** Outbox/queued messages are stored as failed, so a restore can never send anything. Rules already on the phone are not duplicated. Conversation flags are only turned on, never off.
- Clear errors for a wrong password or damaged file (indistinguishable by design), a non-backup file, or a backup from a newer version.
- New `backup` module (pure Kotlin) with 15 unit tests, run in CI.

### Known limitations
- MMS are not included yet (their count is shown and stored in the backup). MMS support is planned for V0.5.
- The whole backup is held in memory while encrypting and decrypting. This is fine for SMS history (text only) but is not yet tested on very large histories (100,000+ messages).


## 0.3.1 (versionCode 4), lab build

From the owner's V0.3 device test (Samsung SM-S918B, Android 17, two SIMs: 20 received, 20 saved, 0 receive errors; 2 locked boots with 0 messages delivered while locked, confirming Android held SMS until unlock).

### Changed
- SIM indicator in conversations is now a small SIM-card icon in the SIM's color with its slot number (1 or 2), next to the message time, as in stock Samsung/Android messengers. The send-SIM selector and the new-message SIM picker use the same icon plus the SIM's name.

### New
- Send-failure diagnostics: per-SIM counters `sent_sim_X` and `send_failed_sim_X`, and the last failure reason (SIM slot plus the Android result name and error code, never text or numbers) in "Last error".


## 0.3 (versionCode 3), lab build: Direct Boot and safe background delivery

### New
- **Direct Boot.** The SMS and MMS receivers now run before the first unlock after a reboot. A message delivered then is journaled in device-protected storage, saved to the Android SMS store, and shown as a content-free notification. Guard checks it after unlock (save first, filter later). On unlock the Direct Boot journal is moved into the main journal and replayed if needed.
- **Reboot, update and role events.** A boot receiver (locked boot, boot completed) and an app-update receiver run a catch-up recovery pass. SMS Core now notices when another app becomes the default SMS app, records it, and shows a notification that leads back to setup.
- **No waiting for the next app start.** When a recovery record is too fresh to replay safely, or a replay fails, an inexact alarm runs another pass about 45 seconds later.
- **"App was denied access" help.** If Android blocks the SMS role or permissions (restricted settings for apps installed from an APK file), the setup card explains how to allow them and opens App info.
- **Diagnostics:** battery usage (optimized or unrestricted), background restriction, app standby bucket, messages saved before unlock that are waiting for Guard, and counters `received_locked`, `saved_locked`, `locked_filtered`, `boot_locked`, `boot_completed`, `app_updated`, `role_gained`, `role_lost`.
- **New app icon** ("Shield Bubble"), with a monochrome layer for themed icons and a matching notification icon.

### Changed
- Diagnostic counters moved to device-protected storage so they also work before unlock. Existing V0.2 counts are merged automatically on first start (added, not reset).
- App components are created only once the user is unlocked. This is internal; nothing changes for the user.

### Incompatible changes
None. Upgrades in place from 0.2 when signed with the same key. Journal format unchanged (adds an optional `locked` field).

### Known limitations
- Direct Boot behavior is implemented but **not yet device-tested**.
- MMS and backup/restore are still missing (planned for V0.5 and V0.4).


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
