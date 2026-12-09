# Privacy policy — Smoke Detector (DRAFT, English translation)

> **This is a draft. It is not legal advice and it has not been reviewed.**
> It was written by an AI assistant (Claude Code) from the project's own design documents
> (`docs/SRS.md`, `docs/HLD.md`), not by a lawyer. It must not be published until the owner and a
> lawyer have reviewed and changed it (issues #40 and #56). Nothing here claims that it meets the law.
> The **German** version (`privacy-policy.draft.de.md`) is the one that would count; this English
> text is a translation of it.
>
> `[[…]]` marks a placeholder: information the drafter does not know or a decision that is not made.
> `> Note:` lines are for the owner and the lawyer and are removed before publication.
> The section "Open points for the owner and the lawyer" at the end is not part of the policy.

**Version:** [[VERSION OF THIS POLICY, e.g. 1]] · **Valid from:** [[DATE]]
**Belongs to the consent texts of version:** [[CONSENT VERSION, today `draft-2`]]

---

## 1. Who is responsible

Responsible for the processing of your data (controller, Art. 4(7) GDPR):

[[NAME OF THE CONTROLLER]]
[[POSTAL ADDRESS OF THE CONTROLLER]]
E-mail for privacy questions: [[E-MAIL ADDRESS FOR PRIVACY REQUESTS]]

> Note: whether a data protection officer must be named (Art. 37 GDPR) is for the lawyer to decide.
> If one is needed: [[NAME AND CONTACT OF THE DATA PROTECTION OFFICER]].

## 2. The short version

- Smoke Detector is an app for adults (18+) who want to smoke less, alone and against friends.
- What you log about your smoking is **health data**. We process it only because you explicitly
  agreed to it, and only to run the app for you.
- Your friends see **results** (reduction in percent, streaks, level, XP, badges and, as far as your
  setting allows, health milestones), and in a league or duel some figures per day: whether a final
  day was checked in and whether it was smoke-free. They never see your single entries, the number of
  sessions of a day, your daily limit or your baseline. Section 5 says exactly what they see, and what
  they can still work out.
- Everything is stored by our hosting provider in Germany. There is no advertising, no analytics and
  no tracking.
- You can download your data and delete your account in the settings. Deleting is immediate and is
  also how you withdraw your consent (section 12 names the cases where it can be blocked for up to an
  hour).

## 3. What the app does, in one paragraph

You log every smoking session (cigarette, rolled cigarette, cigar or cigarillo, pipe, shisha, vape,
heated tobacco or "other"). The app gives you a daily limit that goes down over time, rewards check-ins
with XP, streaks, levels and badges, and shows general health milestones. You can add friends by an
invite code, challenge one friend to a duel or compare yourself with all your friends in a league. All
rules are calculated on our server; the apps show the results.

## 4. What we process, why, and on which legal basis

### 4.1 Your account

| Data | Why |
|---|---|
| E-mail address (stored in lower case) | Login, confirmation of the address, password reset |
| Password | Login. We store only a hash (Argon2id), never the password itself |
| Display name, avatar (one of the preset pictures), language, time zone | Shown to you and your friends (name and avatar); language for texts and mails; time zone because every "day" of the app is your local day |
| When you registered, when you confirmed the address | Running the account; an unconfirmed registration expires |

**Legal basis:** Art. 6(1)(b) GDPR (performance of the contract: the use of the app).

**Registration that is never confirmed:** your registration must be confirmed by the link in the mail
within 24 hours of the newest link. Otherwise it is deleted, with its queued mails.

### 4.2 Your consents

At registration you confirm (a) that you are 18 or older, (b) your explicit consent to the processing of
your smoking data (Art. 9 GDPR) and (c) that you have read this policy. For each we store which consent it
was, the **version of the text** you were shown and the time.

**Legal basis:** Art. 6(1)(c) together with Art. 7(1) GDPR (we must be able to show that you consented).

> Note: these records are deleted together with the account (section 9). See open point P-4.

### 4.3 Your smoking data (health data)

| Data | Why |
|---|---|
| Each logged session: time, product type, count (1 to 50), when it was stored and last changed; a deleted session stays stored as "deleted" | The core of the app: your count, limit, streaks and results |
| Your days: count of the day, whether and when you checked in; once the day is final (48 hours after it ended): limit, XP and the events of that day | Daily limit, check-in, streaks, XP |
| Your plan: starting number per day (1 to 80), goal (smoke less or quit), target, pace, usual product, start date and, if you name it, the day of your last session before you joined | Your daily limit and the health milestones |
| History of your baseline (with the figures it was calculated from), of your plan and of your time zone | So that every past day can be recalculated exactly and nothing changes after the fact |
| Progress: streaks, streak freezes, XP (with a ledger of every award), level, badges (with the time they were awarded), health milestones reached | Gamification |
| Results of duels and leagues (per side: frozen baseline, exact totals, smoke-free days, check-ins, XP; rank in a league) | Competitions |

Data about smoking is data concerning health (Art. 9(1) GDPR).

**Legal basis:** your explicit consent, Art. 9(2)(a) and Art. 6(1)(a) GDPR. Without this consent the
app cannot be used.

**Corrections:** you can change or delete a logged session only while its day is open (48 hours after
the local midnight that ends the day). After that the day is final and cannot be changed by anybody,
also not by us, because duels and leagues are scored from it.

### 4.4 Settings

What friends see of your health milestones (from two weeks on — the default —, none, or all), whether
your achievements appear in your friends' feed (on by default), and your notification settings (which
kinds, reminder time, quiet hours). **Legal basis:** Art. 6(1)(b) GDPR.

### 4.5 Friends, duels, leagues, feed, reactions and nudges

| Data | Why |
|---|---|
| Your invite code | Others can send you a friend request with it. You can replace it at any time |
| Friendships and friend requests (who asked whom, when, when accepted), blocks you set | Friends list |
| Duels (who challenged whom, period, status, dates, result) | Duels |
| Feed entries about you (level reached, badge earned, duel won or drawn, health milestone reached) | Activity feed |
| Reactions (one of three preset reactions, who sent it, to which entry, when) | Reactions |
| Nudges (who nudged whom, which day, whether it was delivered) | Nudges |
| League standings compared with each friend for the week (only whether the friend was ahead, and whether you were told) | The notification "overtaken in a league" |

**Legal basis:** Art. 6(1)(b) GDPR; as far as what is shown is worked out from your smoking data
(results, badges, health milestones), your explicit consent under Art. 9(2)(a) GDPR, whose text names
what friends see.

## 5. What your friends see — and what they do not see

**Who can become your friend.** Anybody who has your invite code (or link) can send you a request; you
decide whether to accept it. There are no public profiles and no search for users. You can replace your
code at any time, and the old one stops working at once.

**Somebody with an open friend request** sees your display name and avatar, nothing else.

**Your friends see:** display name, avatar, level, XP (also the XP of the current week), your two streaks
(current and longest), since when you are friends, which badges you hold (not when you earned them), the
health milestones your setting allows (which ones you reached at some time, without a time), and your feed
entries if you have not switched them off.

**In a league** your friends see, for the running period: whether you are ahead of them, level, or behind,
and your number of smoke-free days, check-ins and counted days. Once a period is final: your rank and, for
a result over at least 7 days, your reduction in whole percent.

**In a duel** your opponent sees, for your days that are final: your smoke-free days, check-ins and counted
days, and for each day one of four levels (smoke-free, well under the baseline, under, not under). While
the duel runs: who is ahead. Once it is decided: the reduction of both sides in whole percent.

**Reactions and nudges.** When a friend reacts to one of your feed entries, you see who reacted and
with which reaction; nobody else sees it. When you react, you see your own reaction and the owner of the
entry sees your name, avatar and reaction. When you nudge a friend, the friend sees your name and avatar
(until they check in that day), but only if they had not checked in yet; you are not told whether it was
delivered.

**Nobody sees** your single entries, the number of sessions of a day, your daily limit, your baseline,
your streak freezes, your time zone or the time of any entry. A friend sees only days that are final (two
days old).

**But some figures are per day.** A smoke-free day is a day with no session, so the figures above are not
only totals:

- A league shows your smoke-free days and check-ins of the running period. Somebody who looks every day
  can tell, for each of your final days, whether you checked in and whether it was smoke-free.
- In a duel your opponent sees the level of each of your final days (see above), including "smoke-free".

**What friends can still work out.** We built the app so that friends cannot calculate the number of
sessions of your days. But some things can be worked out by somebody who looks closely and often:

- A final percentage narrows down what your baseline may be, without fixing it.
- "Ahead, level or behind" is one comparison per final day. Somebody who logs made-up values of their own
  for weeks, and waits two days for each answer, can narrow your reduction of a week down to about one
  session.
- A health milestone that newly appears tells roughly when you last smoked (for example, "2 weeks"
  appears about 14 days after it). You can choose "none" in the settings.
- Entries in the feed appear about two days after the day they are about.
- When you send a reaction, your XP goes up by 2 at once; friends can see that you reacted to
  something just then (not to what).
- That you changed a setting can be noticed (for example a milestone list that becomes empty).

## 6. Notifications

If you allow notifications on a device (the permission of the operating system or browser is the opt-in),
the app registers that device with our server. We store: a device id made by the app (it names the
installation, not you), the platform (iOS, Android, web), the push token or Web Push subscription, and when
it was registered and updated. At most 10 devices per account.

A device is removed when you log out on it or switch notifications off there, when the push service reports
it as gone, when an 11th device replaces it, and when you delete your account. It is **not** removed when a
session ends by itself (it ran out, or the password was reset): in the web app it stays registered until a
push to it fails, and the browser can show notifications of that account until the app is started there
again. [[TO BE CONFIRMED for the iPhone and Android apps, which are not built yet.]]

**Kinds of notification:** daily check-in reminder, streak at risk (no check-in by 21:00), duel invitation,
start and result, overtaken in a league, reaction received, nudge received, badge earned. Each kind can be
switched off; quiet hours (default 22:00 to 08:00) hold back everything except the check-in reminder.

**What a notification contains:** a short title and one sentence in your language, the kind of
notification, and where needed the internal id of the friend and of the duel it is about (so that the app
opens the right screen). The text can contain a friend's display name ("Anna sent you a cheer"). It never
contains a count, a limit, the time of an entry, a health milestone or the name of a badge.

**Push services:** notifications are delivered by the push service of the platform: Apple Push
Notification service (APNs) for iPhones, Google Firebase Cloud Messaging (FCM) for Android, and the push
service of your browser's vendor for the web. These services receive the token of your device and the
notification. APNs and FCM can read its title, text and ids. A Web Push message is encrypted for your
browser, so the browser's push service sees the message but not its content.

> Note: these providers may process data outside the EU. See open point P-6.

**Waiting notifications** are kept in an outbox until they are sent or no longer worth sending (at the
latest: the end of your local day for reminders and nudges; 24 hours for duel start and result, league,
reaction and badge; the end of the 72 hours for a duel invitation). We also note for 2 to 3 days which
daily reminders were dealt with, so that you get each one only once a day.

**Legal basis:** Art. 6(1)(b) GDPR. [[LAWYER: confirm; possibly Art. 6(1)(a), as the operating system's
permission is the opt-in.]]

## 7. E-mails

We send three kinds of mail only: the confirmation link after registration, "you already have an account"
(when somebody registers with your address again) and the password reset link. No newsletter and no
advertising. A mail never contains text that a user typed.

A mail is first stored in a queue (recipient, kind of mail, language, the link encrypted) and sent by a
background job, normally within one or two minutes. It is deleted as soon as the mail server has taken it.
A mail that cannot be delivered is tried again while its link is valid (24 hours for the confirmation,
1 hour for a reset) and then deleted; nothing waits longer than 24 hours.

The mail is sent through the mail server of our hosting provider [[CONFIRM: the mail server of the
hosting provider, HLD §2 "IONOS SMTP"]] and then reaches the mail provider of your address.

**Legal basis:** Art. 6(1)(b) GDPR.

## 8. Security, sessions and server logs

**Sessions.** When you log in, a session is made for that device: we store only hashes of its secret, a
device label, when it was made, last renewed and when it expires. A session runs out 60 days after it was
last renewed (the app renews it while you use it). At most 20 sessions per account. Links in mails (confirmation, reset) are stored as hashes with their
expiry and, for the confirmation, the number of wrong passwords typed with it.

**Protection against abuse (rate limits).** To stop password guessing and mail flooding we count attempts
per e-mail address, per account and per client address (your IP address; for IPv6 the /64 network). We do
not store the address itself, only a keyed hash of it, with the time window and the number of attempts.
This also happens for addresses that have no account. These counters are deleted after 2 days. When you
delete your account, those of your e-mail address and of your account are deleted right after the account;
if that step fails, the 2-day clean-up removes them. Counters of a client address alone (over all e-mail
addresses) are not yours alone and stay until the 2 days are over. The counters are not in your data
export (section 12).

**Server logs.** Our application writes a log file. Most of its lines are designed to name neither people
nor e-mail addresses nor links. One exception: when a request fails with an unexpected server error, the log
line holds the error message as the software produced it, with the method and path of the request (never
its query string or the arguments of the calls). Such a message can contain data of the request, for example
a value the database refused. The web server of our hosting provider also writes an access log, which as a rule
holds the IP address, the time and the address that was requested; the address of a page opened from a
mail link contains that link's one-time code.

**How long logs are kept:** [[NOT DECIDED: application log and web server access log, see open point P-2]].

**Legal basis:** Art. 6(1)(f) GDPR. Our legitimate interest is the security of the service and of your
account.

## 9. How long we keep your data

| Data | How long |
|---|---|
| Account, smoking data, plan, progress, friends, feed, reactions, nudges, settings, devices, consents | As long as your account exists. Deleted at once when you delete the account |
| Logged sessions | As long as your account exists (needed for competitions of up to 6 months) [[NOT DECIDED: a planned compaction of entries older than 12 months into daily totals, HLD §11]] |
| Registration that was never confirmed | 24 hours after its newest confirmation link |
| Sessions (login) | Until logout, expiry 60 days after its last renewal, or a password reset; ended sessions are deleted by a regular clean-up [[NOT DECIDED: exact time]] |
| Links in mails | Confirmation 24 hours, reset 1 hour; then removed by the clean-up [[NOT DECIDED: exact time]] |
| Queued mails | Until the mail server takes them; at most 24 hours |
| Queued notifications | Until sent, or at most until the end of the local day / 24 hours / 72 hours (section 6) |
| Rate-limit counters | 2 days; those of your e-mail address and account also right after a deletion (section 8) |
| Device registration for notifications | Until you log out on that device, switch notifications off, the push service reports the device as gone, an 11th device replaces it, or you delete the account (not when a session ends by itself, section 6) |
| Server logs | [[NOT DECIDED]] |
| Backups of the database by the hosting provider | [[UNKNOWN — see open point P-1]] |

**When you delete your account,** everything stored about you is deleted at once in one step, and all your
sessions end. What stays with others: a friend keeps the duels against you in their list (a running one ends as
"forfeited", without a winner), without your name or your figures; proposed duels are deleted; a friend's league rank of a past period is not recalculated.

## 10. What is stored on your device

**Web app** (in the browser):

| What | Where | Why | When it goes |
|---|---|---|---|
| Login session (renewal token) | Cookie, `HttpOnly`, `Secure`, `SameSite=Strict`, only for the login path | Stay logged in | Logout, or 60 days after the last renewal |
| Access token | Memory of the page only | Requests to the server | When the page closes; valid 15 minutes |
| Your logbook: sessions not yet sent, sessions the server refused (with the reason), the ids of sent sessions | IndexedDB, one database per account | Logging without a connection | Logout here, account deletion here |
| Id of the account last logged in here | `localStorage` (`smoke-detector.last-account`) | Logging when the app starts without a connection | When the session ends here |
| Product you logged last | `localStorage` (one key per account) | The "+1" button | Logout here, account deletion here |
| Badges already celebrated on this device | `localStorage` (one key per account) | Celebrate each badge once | Logout here, account deletion here |
| Note that a logout is still owed to the server | `localStorage` (a flag, no token) | Finish a logout made without a connection | At the next start |
| Device id for notifications | `localStorage` (`smoke-detector.device-id`) | Name this installation | Stays until you clear the browser's data |
| Whose notification permission this browser has | `localStorage` (an account id) | Nobody inherits somebody else's notifications | When notifications are switched off, at logout, at deletion |
| Push subscription | The browser and its push service | Notifications | When you switch notifications off or log out |
| Files of the app (no personal data) | Service worker cache | Opening the app without a connection | Replaced by the next version |

There are no cookies other than the session cookie, and the web app loads nothing from other
servers (no fonts, scripts or images from elsewhere).

What may stay on the device: logs made without a connection stay in this browser until that account logs in
here again, if the session ended by itself or the account was deleted on another device; a second open tab of a
deleted account can leave a logbook behind. Clearing the browser's data removes all of it.

**iPhone and Android apps** [[NOT BUILT YET — to be completed when the apps exist]]: by design, the login
tokens are kept in the Keychain (iOS) or in encrypted storage (Android), and logs not yet sent in a local
database of the app.

> Note: whether this storage needs no consent as "strictly necessary" (§ 165(3) TKG 2021) is for the
> lawyer to confirm.

## 11. Who receives your data

- **Our hosting provider** [[CONFIRM: IONOS, Germany]] runs the server, the database and the mail server
  for us, as a processor bound by a data processing agreement (Art. 28 GDPR) [[STATUS OF THE AGREEMENT,
  LEG-02]].
- **Apple, Google and your browser's vendor**, as push services, for notifications (section 6).
- **Your mail provider** receives the mails we send you (section 7).
- **Your friends** see what section 5 describes.
- **Nobody else.** We do not sell data. There is no advertising, no analytics, no third-party tracker,
  no access to your location and no access to your contacts.

**Where:** everything we store is stored in the EU, in Germany. Outside our storage: the push services
(section 6) and the mail on its way to your mail provider.

## 12. Your rights, and how to use them

| Right | How |
|---|---|
| Access and a copy (Art. 15 GDPR), data portability (Art. 20 GDPR) | In the web app: More → Settings → "Your data" → "Download my data". You get your data as one JSON file. Not in it: password and token hashes, push tokens, and the rate-limit counters (section 8), which are keyed hashes and not stored under your account [[OWNER/LAWYER: open point P-21]]. At most 5 downloads per hour |
| Rectification (Art. 16 GDPR) | In the settings: name, avatar, language, time zone. Logged sessions: while their day is open (48 hours). The e-mail address cannot be changed in the app: write to [[CONTACT]] |
| Erasure (Art. 17 GDPR) | In the web app: More → Settings → "Delete account", with your password. Immediate and final. A wrong password counts as a failed login: after many wrong passwords for your address from a few different client addresses (also somebody else's), deleting and logging in are blocked for up to an hour; then write to [[CONTACT]] or try again later |
| Withdrawal of consent (Art. 7(3) GDPR) | The app cannot work without your consent to the processing of smoking data, so withdrawing it means deleting your account (as above). Processing until then stays lawful |
| Restriction (Art. 18 GDPR), objection (Art. 21 GDPR, against processing on our legitimate interest, section 8) | Write to [[CONTACT]] |
| Complaint | You can complain to a data protection authority: [[COMPETENT SUPERVISORY AUTHORITY, NAME AND ADDRESS]] |

If you no longer know your password: reset it first via "Forgot password", then delete the account, or
write to [[CONTACT]].

XP, streaks, levels and ranks are calculated automatically. [[LAWYER: confirm that this is no automated
decision with legal or similarly significant effect under Art. 22 GDPR.]]

## 13. Only for adults

The app is for people of 18 and older. At registration you confirm that you are 18 or older; we do not check
it further. [[WHAT HAPPENS when we learn that a user is under 18: owner to decide.]]

## 14. Not medical advice

The health milestones are general information from published sources (World Health Organization, US
Centers for Disease Control and Prevention). They say nothing about your own health. The app is not a
medical device and gives no medical advice, diagnosis or therapy.

## 15. Changes to this policy

Each consent text in the app has a version. At registration the app sends, for each consent, the version
of the text it showed you, and our server accepts only the version in force and stores it with the time.
When we change this policy, we change its date and version above.
[[NOT DECIDED: how existing users are informed and, where needed, asked again when a text changes
(SRS OQ-13).]]

## 16. Contact

[[NAME OF THE CONTROLLER]], [[E-MAIL ADDRESS FOR PRIVACY REQUESTS]]

---

## Open points for the owner and the lawyer

*Not part of the policy. Each point says what is missing or where the system may not match what a policy
should promise, with the section of the design that it comes from.*

### Placeholders to fill

- Controller: name, postal address, e-mail for privacy requests; whether a data protection officer is needed (Art. 37).
- Version and date of the policy; the consent version it belongs to (today `draft-2`, `web/src/app/consents.ts`).
- The hosting provider and the mail server: confirm the name (SRS §2.3 and HLD §2 name IONOS and "IONOS SMTP").
- Status of the data processing agreement with the hosting provider (SRS LEG-02).
- The competent supervisory authority.
- The contact for rectification of the e-mail address, restriction and objection.
- What happens with an account of a person under 18.
- Retention of the server logs, of ended sessions and used links (exact times), and of backups.
- Legal basis for notifications and for storage on the device (Art. 6(1)(a) or (b); § 165(3) TKG 2021).
- Transfer of data to push services outside the EU: legal basis (Art. 44 ff.) and how it is described.
- The iPhone and Android apps are not built: section 10 says only what the design plans (HLD §6 table).

### Where the system may not match what a policy should promise

- **P-1. "Deleted at once, nothing kept" vs. backups.** HLD §4.5 deletes everything in one transaction, and
  HLD §7 says "immediate hard delete". But AD-2 (HLD §1) says the database is "managed and backed up" by the
  hosting. No document says how long backups are kept or how a deleted account is treated in them. The
  policy cannot promise that nothing remains until this is known.
- **P-2. Server logs.** The application log has no rotation yet ("not built yet", HLD §7), so no retention.
  The web server access log is the hosting's; its content and retention are not in the documents. It can hold
  the one-time code of a mail link (HLD §4.5 "Mail", §6.2 "Mail links") and every IP address. The application
  log's cron and sender lines are designed to name no user, address or link (HLD §4.5 "Mail", §4.6,
  §4.15), but there is no written rule that covers every log line, and see P-22.
- **P-3. What friends can work out.** The consent text (`draft-2`) says friends see "never single entries,
  counts". True for counts, but HLD §4.9 "Known limits" says a league, watched daily, tells for each day
  whether it was checked in and whether it was **smoke-free** (a count of zero); HLD §4.8 shows the opponent
  a level per final day; HLD §4.8 and §4.9 "Known limits" say final percentages narrow down the baseline and
  that someone logging made-up values for weeks can narrow a friend's weekly reduction to about one session;
  HLD §4.11 says a new milestone tells roughly when the user stopped. Section 5 of this draft says this
  openly. The lawyer should check whether the consent text must say it too.
- **P-4. Consent records are deleted with the account.** HLD §4.5 deletes all rows, `consents` included.
  After a deletion nothing proves the consent that the processing was based on. Decide whether a minimal record
  must be kept (and on which basis), or whether deletion is right.
- **P-5. Withdrawal = deletion (LEG-03).** Withdrawing the Art. 9 consent deletes the whole account, also the
  data that does not need that consent. Withdrawal also needs the password, and per SRS OQ-15 / HLD §4.5 a few
  client addresses can lock the password check (login and deletion) of an address for an hour. Check against
  Art. 7(3) ("as easy to withdraw as to give").
- **P-6. Push services.** NFR-08 says push providers receive "only device tokens and non-health text". In
  fact they also receive the friend's display name in the text and internal ids (HLD §4.15 "Payloads"), and
  the kind of notification ("streak at risk", "check-in reminder") shows that the person uses an app to smoke
  less. Whether that is health data in the sense of Art. 9, and the transfer to the US companies behind APNs,
  FCM and browser push services, need a decision. Web Push content is encrypted (HLD §4.15 "The senders"); APNs
  and FCM content is not.
- **P-7. Device rows that outlive a session.** HLD §6.2 "Notifications in this browser", "Known limits": when a
  session ends by itself (expiry, password reset in another tab), the device stays registered on the server
  until a push to it fails, and the browser can still show that account's notifications until the next start.
- **P-8. Data left on the device.** HLD §6.2 "Starting without a connection" and "Deleting the account",
  "Known limits": offline logs of a deleted account can stay in a browser for good; another tab can leave a
  logbook behind after deletion; the device id is never removed. Also: whoever opens the browser without a
  connection can add a log to the last account (HLD §6.2 "Starting without a connection").
- **P-9. Rectification of final days.** A day is final 48 hours after it ended and can never be changed
  (SRS FR-LOG-03, NFR-04). The e-mail address cannot be changed in the app (HLD §6.2 settings). The baseline
  can be set once (HLD §4.5). Check how Art. 16 requests are handled.
- **P-10. Retention without an end while the account exists.** Logs are kept indefinitely (HLD §7);
  feed entries and nudges are "kept for good" (HLD §4.12, §4.14); declined and expired duels are kept
  (HLD §4.8); `league_overtakes` rows of past weeks are kept (HLD §4.15 "Part 3c"). Decide whether this is
  necessary (Art. 5(1)(e)) or whether clean-up periods are needed. A planned compaction of logs older than 12
  months (HLD §11) is not built.
- **P-11. An inactive account** is never deleted automatically. No document has a rule for it.
- **P-12. Rate-limit data of people without an account.** Keyed hashes of their e-mail and IP address are
  stored for 2 days (HLD §4.3 `rate_limits`, §4.5). The policy must also reach people who never registered
  (they see the registration and login pages).
- **P-13. "Already registered" mail.** Anybody who types your address at registration makes us send you a mail
  (HLD §4.5 step 3); up to 10 per hour per address (NFR-05). Mention, and check.
- **P-14. Time zone.** NFR-07 says "no location". The time zone (sent at registration from the browser,
  HLD §6.2 registration) is a coarse hint of where somebody lives. The policy names it; check whether it must be
  called location data.
- **P-15. Age check** is a self-declaration only (SRS FR-ACC-02).
- **P-16. Consent versions after a change** (SRS OQ-13): not decided how existing users consent again.
- **P-17. Export lists undelivered nudges** about the receiver (HLD §4.14 "Known limits") — fine for Art. 15,
  just noted.
- **P-18. A deleted user's id** is removed from others' data (HLD §4.8, §4.12, §4.15), but a friend's stored
  league participants count may include them (HLD §4.9 "Known limits"). Probably no personal data; to confirm.
- **P-19. Push credentials and the APNs provider token** are stored on the server (HLD §4.15); not personal
  data of users, mentioned for completeness.
- **P-20. Web Push key** and Firebase project: using FCM requires a Google Firebase project (HLD §4.15
  `push.fcm`). Check whether Google acts as a processor and whether a further agreement is needed.
- **P-21. Rate-limit counters are not in the export.** `rate_limits` is not registered in
  `backend/src/Infrastructure/Privacy/UserDataTables.php`, and HLD §4.5 lists it nowhere in the export. Its
  keys are keyed hashes (HMAC) of the e-mail address, the user id or the client address (HLD §4.3), kept 2
  days, and HLD §4.3 already treats a key "as personal data". Decide whether Art. 15 covers them and whether
  the export (or the policy) must say more. The draft now says they are not in the export.
- **P-22. Exception messages in the application log.** `backend/src/Http/Error/ErrorHandler.php` logs, for
  every 5xx, `exception::class: getMessage()` of the exception and of every previous one, unredacted, with
  method and path (no query string, no call arguments). A database exception message can quote a value of the
  request (for example a duplicate key). So "the log names nobody" cannot be promised; the draft says
  "designed to" and names the exception. Decide: redact messages, or state it and set a retention (P-2).
- **P-23. Counter cleanup after deletion is best-effort.** `backend/src/Application/Privacy/DeleteAccount.php`
  deletes the counters of the e-mail address and the user id after the commit, each step on its own; a
  failure is not reported to the user and the 2-day clean-up removes the rest. Counters of a client address
  alone stay. The draft says so in section 8.
