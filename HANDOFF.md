# Handoff

Written on 1 December 2026 and brought up to date on 2 December 2026 (early afternoon, Vienna time), on
the branch `build/step-7-outbox`. It describes the state of the work so that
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
- **Checks on this branch** at the last run: about 4,010 backend tests pass, PHPStan at the strictest level
  is clean, mutation testing passes its 99 % gate, the web client's 70 tests pass and its API types match the
  contract. Every must-have requirement except FR-GAME-07 (a client setting) is named by a test.
- **Step 7, part 1 (devices and notification settings): done and merged** (pull request #21).
- **Step 7, part 2, without the senders: done on this branch.** The owner confirmed the proposal in HLD §4.15
  and its three questions on 2 December. Built: the table `notifications_outbox`, the rules of sending
  (`SendNotifications`), the texts in German and English (`backend/templates/notifications/`),
  `notifications:send` as a step of the cron job, export and erasure. **No platform has a sender yet**, so
  every row the cron step finds is dropped as "no device". See `reports/build-step-7-outbox.*.md`.
- **Step 7, part 3a (the events that write notifications): done on the branch `build/step-7-events`.**
  Nudge, new reaction, duel proposed, accepted and decided, and badge earned write a row into the outbox
  (`QueueNotifications`, HLD §4.15 "Part 3a"). The two reminders and "overtaken in a league" are part 3b.
- **Step 7, part 2, the senders: not started.** `ApnsSender`, `FcmSender`, `WebPushSender` behind
  `Application\Notification\PushSender`, tested against a fake HTTP client, and `GET /health` saying which
  platforms can send (HLD §4.15 "The senders", "Where the server connects").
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
3. **A switch to stay out of friends' feeds** ("show my achievements in my friends' feed", on by default).
   Decided by the owner; HLD §4.12 "Known limits". It fits the settings work of step 7, part 1.
4. (Done except the senders, branch `build/step-7-outbox`.) **Step 7, part 2:** the notifications outbox, the cron step that sends, and the senders for APNs, FCM and
   Web Push (tested against fakes), with quiet hours.
5. **Step 7, part 3:** the events that write notifications. (Done, part 3a, `build/step-7-events`: duel
   invitation, start and result, reaction or nudge received, badge earned.) Part 3b: check-in reminder,
   streak at risk (a cron step and a table `reminders_sent`), overtaken in a league.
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
2. Build the three senders (open task 4), tests first: one implementation of `PushSender` per platform
   behind an HTTP client that tests replace by a fake; the check of a Web Push endpoint's address before the
   connection; the credentials in the settings (secrets: ask first); `GET /health`. What can only be found out
   on the server is listed in HLD §4.15 "To be found out with the first deployment".
3. Then part 3: the events that write notifications. Each writes its row in the transaction of what causes
   it, with `expires_at` as the table of lifetimes in HLD §4.15 says.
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
  the credentials of the first deployment.
