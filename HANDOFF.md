# Handoff

Written on 1 December 2026 and brought up to date on 2 December 2026 (midday, Vienna time), on the
branch `build/step-7-devices`. It describes the state of the work so that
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
- **Checks on this branch** at the last run: 3,819 backend tests pass, PHPStan at the strictest level is
  clean, mutation testing passes its 99 % gate, the web client's 70 tests pass and its API types match the
  contract.
- **Step 7, part 1 (devices and notification settings): done, pull request #21.** Contract, web types, domain
  rules, use cases, one migration (tables `devices` and `notification_settings`), repositories, the four
  endpoints, and the registration of both tables for data export and account deletion. The owner confirmed
  the design choices on 2 December. See `reports/build-step-7-devices.*.md`.
- **Step 7, part 2 (outbox and senders): in work on the local branch `build/step-7-outbox`**, which is this
  branch plus more commits. The owner confirmed the proposal in HLD §4.15 and its three questions on
  2 December. Built there: the outbox table, the rules of sending, the texts in German and English,
  `notifications:send` as a step of the cron job, export and erasure. Missing: the three senders (APNs, FCM,
  Web Push) and `GET /health` saying which platforms can send. That branch has its own, newer copy of this
  file.
- **Other work of 2 December:**
  - Merged into `main`: #17 (an unknown stored `milestone_sharing` value is read as `private`) and #18
    (two dependency advisories).
  - Open pull requests, each with full local checks, a Sonnet audit and green CI: #19 (two follow-ups in the
    plan use case), #20 (the accounts of friends in one query), #22 (an index on `smoke_logs` by user and
    time).
  - Pushed, pull requests to open once #20 is merged, because they build on it:
    `perf/friend-progress-in-one-read` and `perf/blocked-accounts-in-one-read`.
  - Each has its report in `reports/`.
- **Web client:** the core without screens exists (`web/src/core`, HLD §6.1). No screens yet.
- **iOS and Android clients:** not started.
- **Nothing is deployed.** Every migration has run on local and CI databases only.
- **There is no unfinished code on this branch.**

## Open tasks

In the order they were planned:

1. (Done, pull request #17.) **A stored `milestone_sharing` value the code does not know** must be treated as `private`. Today it stops
   the friend lists that include that user with a server error (it shows nothing it should not). Decided by
   the owner; HLD §4.11 "Known limits". Test first.
2. (Done, pull request #21.) **Step 7, part 1:** devices (`POST /devices`, `POST /devices/remove`) and notification settings
   (`GET/PUT /me/notification-settings`), as designed in HLD §4.15. Built against fake push services.
3. **A switch to stay out of friends' feeds** ("show my achievements in my friends' feed", on by default).
   Decided by the owner; HLD §4.12 "Known limits". It fits the settings work of step 7, part 1.
4. (In work, branch `build/step-7-outbox`.) **Step 7, part 2:** the notifications outbox, the cron step that sends, and the senders for APNs, FCM and
   Web Push (tested against fakes), with quiet hours.
5. **Step 7, part 3:** the events that write notifications: check-in reminder, streak at risk, duel
   invitation, start and result, overtaken in a league, reaction or nudge received, badge earned.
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

- **Open decisions of 2 December:** whether `build/step-7-outbox` may be pushed; one rule of part 2 that
  differs from the confirmed proposal (a notification is done once one device took it; HLD §4.15 on that
  branch); the copy of the 18 push texts (`backend/templates/notifications/` on that branch).
- **The audits by GitHub Copilot** run with `gpt-4.1`, the only model here that is not a Claude model. It
  needs the absolute path of the exported project in its prompt, or it reads nothing.

- **The first deployment:** a mailbox for sending mail, the settings file on the server, the cron job in the
  hosting panel, push credentials (an APNs key, a Firebase project, VAPID keys), and an explicit go-ahead for
  the migrations on the production database.
- **A request to GitHub Support** to purge the old pull-request refs (see "Things to watch").

## Next steps

For whoever continues:

1. Read `docs/HLD.md` §4.15, both parts.
2. Continue on `build/step-7-outbox`: read its copy of this file and `reports/build-step-7-outbox.*.md`.
3. Work contract-first and test-first as every earlier slice did (the roles are in
   `instructions/meta.instructions`).
4. Before a push: `make check`, `make web-check`, `ggshield secret scan repo .`.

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
