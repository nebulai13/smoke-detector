# Handoff

Written on 1 December 2026, on the branch `build/step-7-devices`. It describes the state of the work so that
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
- **Checks on `main`** at the last run: 3,620 backend tests pass, PHPStan at the strictest level is clean,
  mutation testing passes its 99 % gate, the web client's 70 tests pass and its API types match the contract.
  47 of 53 must-have requirements are named by a test; the six without one are FR-GAME-07 (a client setting)
  and FR-NOTIF-01 to -05 (step 7).
- **Step 7 (notifications): design only.** This branch holds HLD §4.15 for its first part (devices and
  notification settings) and three decisions of the owner. There is no contract, test or code for it yet.
- **Web client:** the core without screens exists (`web/src/core`, HLD §6.1). No screens yet.
- **iOS and Android clients:** not started.
- **Nothing is deployed.** Every migration has run on local and CI databases only.
- **There is no unfinished code.** The working tree was clean when this file was written; this file is the
  only change of its commit.

## Open tasks

In the order they were planned:

1. **A stored `milestone_sharing` value the code does not know** must be treated as `private`. Today it stops
   the friend lists that include that user with a server error (it shows nothing it should not). Decided by
   the owner; HLD §4.11 "Known limits". Test first.
2. **Step 7, part 1:** devices (`POST /devices`, `POST /devices/remove`) and notification settings
   (`GET/PUT /me/notification-settings`), as designed in HLD §4.15. Built against fake push services.
3. **A switch to stay out of friends' feeds** ("show my achievements in my friends' feed", on by default).
   Decided by the owner; HLD §4.12 "Known limits". It fits the settings work of step 7, part 1.
4. **Step 7, part 2:** the notifications outbox, the cron step that sends, and the senders for APNs, FCM and
   Web Push (tested against fakes), with quiet hours.
5. **Step 7, part 3:** the events that write notifications: check-in reminder, streak at risk, duel
   invitation, start and result, overtaken in a league, reaction or nudge received, badge earned.
6. **Step 8:** the web screens, on the draft in `docs/BRAND.md` (decided by the owner).
7. **Small follow-ups from audits**, none urgent:
   - `Plan::changedTo()` takes the named day away when a caller leaves the argument out; make it required.
   - `SavePlan` checks two errors in a different order on the onboarding and on a later change.
   - The account rows of friends are read one by one in the friend list and the feed (about 55 queries for a
     user with 50 friends).
   - The log queries of the health milestones read all logs of a user; an index by time would need a
     migration of `smoke_logs`.

Waiting for the owner, not for code:

- **The first deployment:** a mailbox for sending mail, the settings file on the server, the cron job in the
  hosting panel, push credentials (an APNs key, a Firebase project, VAPID keys), and an explicit go-ahead for
  the migrations on the production database.
- **A request to GitHub Support** to purge the old pull-request refs (see "Things to watch").

## Next steps

For whoever continues:

1. Read `docs/HLD.md` §4.15 (step 7, part 1) and §4.10 to §4.14 (step 6), which it builds on.
2. Start from `main`, or continue on `build/step-7-devices` (it is `main` plus three documentation commits).
3. Do open task 1 first: it is small and has its own pull request.
4. For step 7, part 1, work contract-first as every earlier slice did:
   - add the operations and schemas to `api/openapi.yaml`, then run `npm run api:types` in `web/`;
   - write the tests (use cases with in-memory fakes, a contract test shared by the fake and the PDO
     repository, a schema test, an HTTP test);
   - write the code, the migration, and the registration for data export and account deletion in
     `Infrastructure\Privacy\UserDataTables`;
   - add the new table and export members to the privacy guard tests.
5. Before a push: `make test`, `make stan`, `make web-check`, and mutation testing of the changed folders
   (`make mutation` for everything).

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
- **Push services are not connected.** Step 7 is built against fakes; real delivery can only be checked with
  the credentials of the first deployment.
