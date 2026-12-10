# Handoff

Written on 1 December 2026 and brought up to date on 10 December 2026 (evening, UTC), on `main`.
It describes the state of the work so that somebody else (or a later session) can continue. `docs/SRS.md` says
what the app must do, `docs/HLD.md` how it is built; the build plan is HLD §10.

## Status

- **`main` holds everything up to pull request #49** (backend, web client). **Four draft pull requests are
  open and wait for the owner's review; none may be merged without the owner's word:**
  - #57 `dev/legal-drafts`: drafts of the privacy policy, the Impressum and the store listings (German and
    English), with a list of open points for a lawyer and the owner.
  - #58 `dev/ios`: the iOS client.
  - #59 `dev/web-leftovers`: changing the plan in the settings, the health disclaimer in the onboarding, a
    session renewal that is tried again when the connection failed, and which day counts as "today".
  - #60 `dev/android`: the Android client.
  They were built on 9 and 10 December under the owner's rule "build first, ask later" for dev branches. Every
  decision made without the owner is listed in issue #50; everything the owner must review or do is in the
  issues #40 and #50 to #56 and #61.
- **Backend, build steps 1 to 7: done.**
  - Step 3: accounts, consent, e-mail confirmation, data export, account deletion.
  - Step 4: log sync, check-in, the cron job that makes days final after 48 hours.
  - Step 5: friends, duels, leagues, the weekly XP ranking.
  - Step 6: badges, health milestones, the activity feed, reactions, nudges; a switch to stay out of the
    friends' feed.
  - Step 7: devices and notification settings, the notifications outbox and the cron step that sends, the
    senders for APNs, FCM and Web Push (tested against a fake network), the events that write notifications,
    the reminders, "overtaken in a league" (#21, #25, #27 to #31).
  - After step 7, decided by the owner on 8 and 9 December:
    - Two members of a league are compared over the days that are final for both (#41, FR-COMP-08).
    - A check-in does not celebrate a streak that a later missed day has ended (#44, FR-GAME-06).
    - `GET /devices/web-push-key` gives a browser the server's public push key (#45).
    - The opponent's level per final day is shown while a duel runs too (SRS text; the code already did).
- **Web client, build step 8: the screens are built** (#32 to #39, #42, #43, #46 to #48; HLD §6), with the
  limits listed under "Open tasks". The staging pilot that step 8 of the build plan ends with has not happened.
  - Registration with the three consents, e-mail confirmation, login, password reset, onboarding.
  - Dashboard (logging with undo, check-in, earlier open days), friends, duels, leagues, feed with reactions,
    nudges, badges and health milestones, settings with the data export and account deletion.
  - A main menu with five entries and a bar at the bottom on a phone.
  - A hand-written service worker and a manifest: the app's own files are kept on the device, never an answer
    of the API (HLD §6.3).
  - Notifications in the browser (Web Push): the permission is asked on a button only; nobody inherits a
    subscription somebody else turned on in the same browser.
  - Starting without a connection: one screen to log for the account last signed in on the device, nothing
    stored is shown (the narrow form the owner decided).
- **Checks at the last runs:** 4,385 backend tests (run on the branch of #45 before it was merged; CI ran the
  suite on `main` since), PHPStan at the strictest level
  clean, 648 web tests, the web build, the API types matching the contract; CI on `main` is green. Every
  must-have requirement except FR-GAME-07 (a client setting) is named by a test.
- **Tried in headless Chromium only, never by a person in a browser or on a phone:** the web client was run
  against the local backend twice, and the service worker's install, update and offline page load were checked
  there (before account deletion, Web Push and the offline start were built). Everything since is tested
  against stand-ins, and the worker's glue to the browser's events has no automated test (HLD §6.3). Safari,
  Firefox, a screen reader, the install as an app, Web Push and the offline start need a try by hand.
- **No real delivery of mail or push was ever tried:** that needs the credentials and the server of the first
  deployment.
- **iOS client (#58, not merged): every screen the web client has.** A Swift package holds the logic and the
  screen models (705 tests, run on Linux in a container); the SwiftUI app around it (`ios/App`) **was never
  compiled or run**, because that needs a Mac. `ios/README.md` on the branch has the ordered checklist for the
  first build, with the compiler complaints to expect. HLD §6.5 on the branch describes the design and the
  known limits.
- **Android client (#60, not merged): every screen the web client has**, sync while the app is closed
  (WorkManager), notifications prepared without Firebase (the app says the phone cannot get them yet). Plain
  Kotlin modules hold the logic and the screen models (about 160 and 620 test runs); the debug app builds and
  lint has no errors; **nothing ran on a phone or an emulator, and the app module has no tests of its own.**
  `android/README.md` on the branch has the checklist "First run on a real phone". HLD §6.4 on the branch.
- **Both phone clients were built test-first from the web client's tests** (a test author ported them and
  wrote no product code, another agent wrote the code and no tests) and audited slice by slice; the findings
  and what was done are in the pull requests' comments.
- **Nothing is deployed.** Every migration has run on local and CI databases only.

## Open tasks

Waiting for the owner, not for code:

- **The text reviews, issue #40:** the health milestone texts (a source per milestone, against WHO and CDC),
  the push notification texts in both languages, the three consent drafts (version `draft-2`), and the privacy
  policy, which does not exist yet and which the third consent refers to.
- **A try of the web client by hand** (see "Status"), above all Web Push against a server with VAPID keys.
- **The first deployment:** a mailbox for sending mail, the settings file on the server, the cron job in the
  hosting panel, push credentials (an APNs key, a Firebase project, VAPID keys), and an explicit go-ahead for
  the migrations on the production database. For the web client the server must answer a missing file with
  404 and not with the app's page, must not redirect `index.html`, and must not cache `sw.js` and `index.html`
  for long (HLD §6.3).
- **A request to GitHub Support** to purge the old pull-request refs (see "Things to watch").
- **Taking a reaction back** is not possible: the API has no call for it. The owner put it off.
- **Step 11 of the build plan** (privacy policy, Impressum, the pilot): drafts exist in #57 and need a lawyer
  and the owner (issue #56); the pilot has not happened.
- **The four draft pull requests** (see "Status"): review, then merge in this order: #59 (web), #57 (texts),
  then #58 and #60. The phone branches carry the plan settings' words as their own until #59 is merged; after
  that their text generators must take them from the web's words (each README says how), or a test fails.
- **The first build of the iOS app on a Mac** (issue #53) and **the first run of the Android app on a phone**
  (issue #54). Expect a round of compiler and device fixes for each.
- **Two questions about rules** (issue #50): whether a friend's counted days, smoke-free days and check-ins
  may be shown while a duel or a league runs (the server and all three clients do; FR-COMP-08 as written
  does not allow it), and the server's ten-second rule for a replaced refresh token (issue #61).

Not built in the web client, each named in HLD §6 under "Not built yet":

- Changing the plan after the onboarding, naming the day of the last session before joining, back-dating a
  log and deleting an older log of today.
- Avatars (every account has the first one), the longest streaks and "friends since" on a friend's card, more
  than the 50 newest feed entries, a badge celebration outside the progress screen.
- A hint that a new version of the app is there, an icon for the iPhone's home screen, asking the browser to
  keep the app's storage.
- A Content Security Policy and a `Referrer-Policy` header for the web app's pages: they belong to the
  deployment's `.htaccess` (HLD §6.2).
- **Icons and the short name** of the installed app are placeholders (`web/public/icons`, "Smoke Detect").

Left by the audits as known limits, each written down in the HLD section named:

- Deleting the account: other tabs notice at their next request; a tab of the deleted account can put a
  logbook with new logs back on the device (§6.2).
- Notifications in the browser: a session that ends without a logout leaves the device with the account
  before until the next start of the app (§6.2).
- Offline start: whoever opens the browser without a connection can add a log to the remembered account, and
  cannot read anything; offline logs of an account that never signs in on that browser again stay there (§6.2).
- A league result stored under one rules version and read again under another: there is one version today
  (§4.9).
- Logging out is offered on the dashboard and in the onboarding only; a session that ends by itself leaves
  the account's keys on the device until the next logout there (§6.2).

## Next steps

For whoever continues:

1. Read `docs/HLD.md` §6 (the web client). The owner's decisions of 8 and 9 December are written where they
   apply, each with its date: SRS FR-COMP-08, FR-COMP-09 and FR-GAME-06, HLD §4.9, §6.2 and §6.3.
2. The phases left until the project is finished, in order: (a) the owner's review of #57 to #60 and the
   merges; (b) the first deployment of the backend and the web client (issue #52), with real mail and Web
   Push; (c) the iOS app compiled and tried on a Mac, the Android app tried on a phone, each with a fix round;
   (d) push credentials (an APNs key, a Firebase project) and real notifications on both phones; (e) the
   texts reviewed (#40, #56) and the pilot of step 11; (f) the stores. Only (a) and the fix rounds of (c) are
   work for an agent; the rest needs the owner's accounts, devices or decisions.
3. Work contract-first and test-first as every earlier slice did (the roles are in
   `instructions/meta.instructions`): tests by the main model, code by a subagent that may not touch tests, one
   read-only audit per pull request, every finding judged.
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
- **A stored notification holds ids only** (a friend, a duel). The friend's name is read when it is sent, and
  only if the two are friends then. A notification is done once one of the user's devices took it.
- **Mutation testing has ten known survivors** in code that was not touched since (`LevelCalculator`,
  `DayFinalizer`, `DuelSides`, `Projection`, `Reduction`); HLD §9 explains the documented ones. The gate
  still passes at 99 %.
- **Migrations need the owner's word again.** The 24 hours without asking of 2 December (local and CI
  databases only) are over; the migrations of step 7 were written under it or approved one by one. None has
  run on the production database.
- **The merged branches are still on GitHub** (about fifty, `build/…`, `perf/…`, `chore/…`). Deleting them is
  the owner's call.
- **A made-up value in a test can look like a secret to `ggshield`** (long base64-like strings, `token=`).
  Scan before committing: a finding in a local commit means rewriting that commit before any push.
- **The audits by GitHub Copilot run with `--model auto`** since 8 December (the named model of before is gone):
  one run per new pull request, none again after a fix round; a run costs about 1 to 7 of the plan's 200
  monthly AI credits, by the size of the change. It needs the absolute path of the exported project in its
  prompt, or it reads nothing. The read-only audit by a Claude subagent stays the one that counts.
- **A test that looks for something right after a screen appears can pass only sometimes.** Several tests of
  step 8 did (a region still loading, a text that arrives a moment later, test accounts made anew by every
  call, data left in the browser's database by the test before). Wait for what is looked for, use one account
  per test, and run a new test file several times.
- **Usage limits are read from `~/.claude/usage.json`** on this machine (the path in
  `instructions/meta.instructions` is the Mac's).
- **Push services are not connected.** Step 7 is built against fakes; real delivery can only be checked with
  the credentials of the first deployment. The production settings file then gets the optional section
  `push`; a platform without its part gets nothing, and `GET /health` shows which have one.
- **A device is removed only on an answer that can only mean "the app is gone from it"** (APNs 410, FCM 404
  `UNREGISTERED`, Web Push 404 or 410, an endpoint that points into a private network). Everything a wrong
  setting or a network that is down can cause is a failed try.
