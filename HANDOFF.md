# Handoff

Written on 1 December 2026 and brought up to date on 2 December 2026 (early afternoon, Vienna time), on
the branch `build/step-7-senders`. It describes the state of the work so that
somebody else (or a later session) can continue. `docs/SRS.md` says what the app must do, `docs/HLD.md` how it
is built; the build plan is HLD §10.

## Status

- **Backend, build steps 1 to 6: done and merged into `main`** (pull requests up to #16).
  - Step 3: accounts, consent, e-mail confirmation, data export, account deletion.
  - Step 4: log sync, check-in, the cron job that makes days final after 48 hours.
  - Step 5: friends, duels, leagues, the weekly XP ranking.
  - Step 6: badges, health milestones (own view, and for friends by each user's sharing setting), the activity
    feed, reactions, nudges.
  - After step 6: the plan can name the day of the last session before joining (`lastSessionBefore`).
- **Checks on this branch** at the last run: 4,245 backend tests pass, PHPStan at the strictest level is
  clean, mutation testing passes its 99 % gate, the web client's 70 tests pass and its API types match the
  contract. Every must-have requirement except FR-GAME-07 (a client setting) is named by a test.
- **Step 7, part 1 (devices and notification settings): done and merged** (pull request #21).
- **Step 7, part 2 without the senders: done and merged** (pull request #25): the table
  `notifications_outbox`, the rules of sending, the texts in German and English, `notifications:send` as a
  step of the cron job, export and erasure.
- **Step 7, part 2, the senders: done and merged** (pull request #27). `ApnsSender`, `FcmSender` and
  `WebPushSender` in `backend/src/Infrastructure/Push/`, tested against a fake network; the Web Push
  encryption (RFC 8291) on PHP's OpenSSL, tested with the example of the standard; the check that a Web Push
  endpoint leads to the public internet; push credentials as an optional section `push` of the settings file
  (documented in `backend/config/settings.example.php`); `GET /health` says which platforms have
  credentials. `.gitguardian.yaml` ignores one value by its fingerprint: the published example of the
  standard in `WebPushEncryptionTest.php` (decided by the owner).
- **A switch to stay out of the friends' feed: done and merged** (pull request #26, HLD §4.12).
- **Step 7, part 3a (the events that write notifications): done on the branch `build/step-7-events`.**
  Nudge, new reaction, duel proposed, accepted and decided, and badge earned write a row into the outbox
  (`QueueNotifications`, HLD §4.15 "Part 3a").
- **Step 7, part 3b (the reminders): built on the branch `build/step-7-reminders`** (on `build/step-7-events`).
  The cron step `notifications:remind` (`QueueReminders`, before `notifications:send`) queues the check-in
  reminder at the user's reminder time and "streak at risk" at 21:00, once per user and local day, through the
  new table `reminders_sent` (migration `create_reminders_sent`, export member `remindersSent`). The check-in
  reminder is no longer held back by the quiet hours (decided by the owner on 2026-12-02, HLD §4.15 "Part 3b",
  with the six answers to the questions of part 3). Some tests under `backend/tests` still expect the state
  before the new table (the fixtures of the privacy tests, one command test): see the report of this branch.
- **Step 7, part 3c (overtaken in a league): built on the branch `build/step-7-league-overtaken`** (on
  `build/step-7-reminders`). Once the days a run of `days:finalize` made final for a user are committed,
  `FinalizeDays` calls `NoticeOvertakes` with the last of them (outside their transactions, since the audit of
  2026-12-02: one transaction per pair of friends with both accounts locked, a failure costs a notification and
  never a day, weeks over for more than seven days and final leagues are left alone): the user and each friend
  are compared over the final days of the week of that day, as the league screen compares them
  (`LeagueComparison`, shared with `ShowLeague`), and a user whom a friend moved ahead of gets
  `league_overtaken`, once per friend and week. New table `league_overtakes` (migration
  `create_league_overtakes`, export member `leagueStandings`), HLD §4.15 "Part 3c". Some tests under
  `backend/tests` still expect the state before the new table (the lists of tables and the export fixture of
  the privacy tests), and one unit test has numbers that do not give what it says: see the report of this
  branch. With it, the backend of step 7 is complete.
- **No real delivery was ever tried:** that needs the credentials and the server of the first deployment.
- **Other work of 2 December, all merged into `main`:** #17 (an unknown stored `milestone_sharing` value is
  read as `private`), #18 (two dependency advisories), #19 (two follow-ups in the plan use case), #20, #23,
  #24 (accounts and progress of friends and accounts of blocked users in one query each), #22 (an index on
  `smoke_logs` by user and time). Each has its report in `reports/`.
- **Web client:** the core without screens exists (`web/src/core`, HLD §6.1). No screens yet.
- **iOS and Android clients:** not started.
- **Nothing is deployed.** Every migration has run on local and CI databases only.
- **There is no unfinished code on this branch.** What is missing is listed above.

## Open tasks

In the order they were planned:

1. (Done, pull request #17.) **A stored `milestone_sharing` value the code does not know** must be treated as `private`. Today it stops
   the friend lists that include that user with a server error (it shows nothing it should not). Decided by
   the owner; HLD §4.11 "Known limits". Test first.
2. (Done, pull request #21.) **Step 7, part 1:** devices (`POST /devices`, `POST /devices/remove`) and notification settings
   (`GET/PUT /me/notification-settings`), as designed in HLD §4.15. Built against fake push services.
3. (Done, pull request #26.) **A switch to stay out of friends' feeds** ("show my achievements in my friends' feed", on by default).
   Decided by the owner; HLD §4.12 "Known limits". It fits the settings work of step 7, part 1.
4. (Done, pull requests #25 and #27.) **Step 7, part 2:** the notifications outbox, the cron step that sends, and the senders for APNs, FCM and
   Web Push (tested against fakes), with quiet hours.
5. **Step 7, part 3:** the events that write notifications. (Done, part 3a, `build/step-7-events`: duel
   invitation, start and result, reaction or nudge received, badge earned. Done, part 3b,
   `build/step-7-reminders`: check-in reminder and streak at risk. Done, part 3c,
   `build/step-7-league-overtaken`: overtaken in a league, with the table `league_overtakes`, a pull request
   of its own; approved by the owner on 2026-12-02.)
6. **Step 8:** the web screens, on the draft in `docs/BRAND.md` (decided by the owner).
7. **Small follow-ups from audits**, none urgent:
   - (Done, `chore/plan-follow-ups`.) `Plan::changedTo()` takes the named day away when a caller leaves the
     argument out; make it required.
   - (Done, `chore/plan-follow-ups`.) `SavePlan` checks two errors in a different order on the onboarding and
     on a later change.
   - (Done, `perf/friend-accounts-in-one-read`.) The account rows of friends are read one by one in the friend
     list and the feed. The progress of each friend and the accounts in the list of blocked users followed on
     two more branches (see "Status").
   - (Done, pull request #22.) The log queries of the health milestones read all logs of a user; an index
     by time needed a migration of `smoke_logs`.

Waiting for the owner, not for code:

- **For the owner to look at, nothing blocks on it:** the copy of the 18 push texts
  (`backend/templates/notifications/de.php`, `en.php`); whether a push message may carry the ids of the friend
  and the duel it is about (it does; the push services can see them; HLD §4.15 "Payloads").
- **The audits by GitHub Copilot** run with `gpt-4.1`, the only model here that is not a Claude model. It
  needs the absolute path of the exported project in its prompt, or it reads nothing. When its rate limit is
  reached, a merge does not wait for it (the owner, 2 December).

- **The first deployment:** a mailbox for sending mail, the settings file on the server, the cron job in the
  hosting panel, push credentials (an APNs key, a Firebase project, VAPID keys), and an explicit go-ahead for
  the migrations on the production database.
- **A request to GitHub Support** to purge the old pull-request refs (see "Things to watch").

## Next steps

For whoever continues:

1. Read `docs/HLD.md` §4.15, both parts.
2. Once the owner has decided about the finding of `ggshield`: push `build/step-7-senders`, open its pull
   request, run the Copilot audit, merge when CI is green.
3. Part 3 (open task 5): the events that write notifications. Each writes its row in the transaction of
   what causes it (`NotificationOutbox::add`), with the ids its type names (`NotificationType::params()`)
   and `expires_at` as the table of lifetimes in HLD §4.15 says. All of it is built (parts 3a, 3b, 3c); what
   is left is to merge the three branches.
4. Work contract-first and test-first as every earlier slice did (the roles are in
   `instructions/meta.instructions`).
5. Before a push: `make check`, `make web-check`, `ggshield secret scan repo .`.

## Things to watch

- **Hot zones need the owner's word first:** authentication and rate limiting; consent, data export, account
  deletion and anything that changes what friends see; released scoring rules (`backend/config/rules/`);
  database migrations and the production database; deployment, cron and `.htaccess`; secrets.
- **Privacy rules that every slice so far follows** (HLD §4.7 to §4.14):
  - Friends see aggregates only: never a count, a limit, the baseline or the time of a log.
  - Everything shown about another user comes from final days (48 hours old), never from an open day.
  - No time reaches another user: feed entries and badges of friends have none, and feed ids are random.
  - No id of a person, duel or feed entry is in a URL path; ids travel in the request body.
  - Nothing a sender can observe may depend on whether a friend has checked in today (nudges).
- **Rewards need a reduction above zero**, in leagues and in duels. A rank or a win without one is stored
  with 0 XP.
- **A version of the rule table that was used is never edited.** New numbers go into a new version.
- **Every table that holds data of a user** must be registered for export and erasure; a guard test fails
  otherwise. One table can give the export more than one member (HLD §4.5).
- **The static analysis needs 512 MB** (set in the `Makefile` and in the CI workflow).
- **The history of this repository was rewritten on 25 November 2026.** Every commit hash on every branch
  changed. A clone from before that date must be cloned again, not pulled. The pull-request refs on GitHub
  still hold the old commits until GitHub Support purges them; the owner has the request text.
- **`main` is protected by a ruleset** against deletion and force pushes.
- **A stored notification holds ids only** (a friend, a duel). The friend's name is read when it is sent, and
  only if the two are friends then. A notification is done once one of the user's devices took it.
- **Mutation testing has ten known survivors** in code that was not touched since (`LevelCalculator`,
  `DayFinalizer`, `DuelSides`, `Projection`, `Reduction`); HLD §9 explains the documented ones. The gate
  still passes at 99 %.
- **The owner lifted the ask-first rule for migrations for 24 hours** on 2 December at about 01:50 Vienna
  time, for local and CI databases only. Three migrations were written under it: the two tables of part 1,
  the index on `smoke_logs`, and the outbox table of part 2.
- **A made-up value in a test can look like a secret to `ggshield`** (long base64-like strings, `token=`).
  Scan before committing: a finding in a local commit means rewriting that commit before any push.
- **Usage limits are read from `~/.claude/usage.json`** on this machine (the path in
  `instructions/meta.instructions` is the Mac's).
- **Push services are not connected.** Step 7 is built against fakes; real delivery can only be checked with
  the credentials of the first deployment. The production settings file then gets the optional section
  `push`; a platform without its part gets nothing, and `GET /health` shows which have one.
- **A device is removed only on an answer that can only mean "the app is gone from it"** (APNs 410, FCM 404
  `UNREGISTERED`, Web Push 404 or 410, an endpoint that points into a private network). Everything a wrong
  setting or a network that is down can cause is a failed try.
