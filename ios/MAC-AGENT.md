# Instructions for the agent on the Mac: build, test and finish the iOS app

You are a Claude Code session on the owner's Mac, with Xcode and an iOS simulator installed. The iOS client of
Smoke Detector was written on a Linux machine. Its logic (the Swift package `ios/SmokeDetectorCore`) is built
and all 705 tests pass on Linux. **Nothing under `ios/App` (the SwiftUI app) was ever compiled or run.** Your
job is to make it compile, run it against a local server, test every screen for real, fix what breaks, and
write down what you verified and what you could not.

Work through the phases in order and do not stop between them to ask. The owner reviews afterwards.

## Read first

1. This file. The owner's working agreement (`CLAUDE.md`) is not in the repository, so its rules are repeated
   under "Rules" below.
2. `ios/README.md`, above all "A Mac's first build: the checklist" at the end and the four sections
   "What only a person with a Mac can check". They list the expected compiler errors and every behaviour to
   check per screen. This file tells you how to work; that file tells you what to check.
3. `docs/HLD.md` §6.5 (the iOS client's design and its known limits) and, for the state of the whole project,
   `HANDOFF.md` on the branch `docs/handoff-after-mobile` (`git show origin/docs/handoff-after-mobile:HANDOFF.md`).
   `docs/SRS.md` holds the requirements (ids `FR-…`, `NFR-…`), `api/openapi.yaml` the contract.

## Rules

- **Clone fresh.** The history was rewritten on 25 November 2026; an older clone must not be pulled.
  `git clone https://github.com/nebulai13/smoke-detector && cd smoke-detector && git checkout dev/ios`.
- **Work on `dev/ios` only** (it is draft pull request #58). Commit small, push often. Before every push:
  `ggshield secret scan commit-range origin/dev/ios..HEAD` (if ggshield is not installed or not logged in, say
  so and ask the owner; do not push without a scan, and never override a finding).
- **Never** merge into `main`, tag, deploy, sign with or change anything in an Apple account, connect to the
  owner's server, or put a real server address into the app, a test or a document (examples use
  `api.example.org`). Debug builds talk to `http://localhost:8080/api/v1` only. You need no secret for this
  work: no `.env`, no `server.info`. If you find one, do not read or print it.
- **The repository is public.** Nothing personal goes into a commit, an issue or a pull request: no name, no
  e-mail address, no host name, no path of the owner's machine. Test accounts are made up, `ios-…@example.org`.
- **Local only, never committed** (git ignores them): `reports/`, `instructions/`, `CLAUDE.md`, `.env`.
- **Hot zones** (auth, consent, export, account deletion, what friends see, scoring rules, migrations): do not
  change the backend or the API contract. If the app's side of a hot zone is wrong (for example the Keychain
  store or the logout), fix it on this branch, and list it in your report under "hot zone, for review" with
  the blast radius (what depends on it and what could break).
- **Tests first.** The package's tests are the specification. Never change or delete a test to get green.
  Compiler errors are fixed in `ios/App`, not in the package. If a bug is in the package, write the failing
  test first (its name carries the requirement id, e.g. `test_FR_LOG_05_…`), then fix it, and keep the package
  free of Apple-only API: it must go on building on Linux (Swift and Foundation only).
- **The string catalog is generated** by `ios/tools/make_catalog.py` from the web client's words. Never edit
  `ios/App/Resources/Localizable.xcstrings` by hand, and do not commit what Xcode rewrites in it when it
  builds (`git checkout -- ios/App/Resources/Localizable.xcstrings`). A missing text is added in the
  generator's table and the catalog made again (`python3 -I ios/tools/make_catalog.py`).
- **Report honestly.** "Verified" means you ran it and saw the result. Reading the code is not verifying.

## Phase 0: tools

Check and report versions: `xcodebuild -version` (Xcode 16 or later), `xcrun simctl list devices available`,
`swift --version`, `brew --version`, `docker version` (Docker Desktop, OrbStack or colima; needed for the
backend), `gh auth status`. Install what is missing with Homebrew (`xcodegen`, `ggshield`, and `colima docker
docker-compose` if there is no Docker). If Xcode's licence or first-launch setup is pending, tell the owner the
one command to run (`sudo xcodebuild -license accept`, `xcodebuild -runFirstLaunch`).

## Phase 1: the package on macOS and on the simulator

1. `cd ios/SmokeDetectorCore && SMOKE_DETECTOR_REPO="$(git rev-parse --show-toplevel)" swift test`: expect 705
   passing. (The catalog tests read the web client's words from the repository; the variable tells them where
   it is.) A failure here is a real finding (a difference between Linux and Apple's Foundation): investigate
   it, do not skip it.
2. The same tests on an iOS simulator, from the same folder:
   `xcodebuild test -scheme SmokeDetectorCore-Package -destination 'platform=iOS Simulator,name=<a device from the list>'`
   (check the scheme's name with `xcodebuild -list`). Tests that read files of the repository or change file
   permissions cannot work inside the simulator's sandbox: list which were skipped or failed for that reason
   alone.

## Phase 2: generate and compile the app

1. `cd ios/App && xcodegen generate`. It writes `SmokeDetector.xcodeproj` with one app target and scheme,
   `SmokeDetector` (bundle id `org.example.smokedetector`, a placeholder the owner replaces before the store).
   Check the generated project against the checklist's second step (German next to English,
   `PrivacyInfo.xcprivacy` in the bundle resources, `APIBaseURL`, `CFBundleURLTypes`,
   `ITSAppUsesNonExemptEncryption`). Fix `project.yml`, never a generated file; the generated project is not
   committed.
2. Build from the command line so you can read the errors:
   `xcodebuild -project SmokeDetector.xcodeproj -scheme SmokeDetector -configuration Debug -destination 'platform=iOS Simulator,name=<device>' build`
3. Fix the compiler errors (the checklist's third step lists the ones to expect). Swift 6 strict concurrency
   stays on: do not lower the language mode, and do not silence an error with `@unchecked Sendable` or
   `nonisolated(unsafe)` unless you say in a comment why it is safe. Zero warnings is the goal; list any you
   leave.
4. Remove the "NOT COMPILED" notes at the top of files once they compile.
5. If the system refuses the Debug build's plain `http://localhost` (App Transport Security), allow local
   networking for the Debug configuration only (`NSAllowsLocalNetworking`); never `NSAllowsArbitraryLoads`,
   and nothing for Release.

## Phase 3: a local server

The app's Debug build expects the backend at `http://localhost:8080/api/v1`. These commands were run on the
Linux machine on 15 December 2026 and work with any Docker; run them from the repository's root:

```sh
make setup      # builds the PHP image, installs the backend's dependencies
make migrate    # creates the tables in the local development database
make serve      # the API at http://localhost:8080/api/v1; keep it running in its own terminal, Ctrl-C stops it
```

`make serve` and `make mail` are development-only targets added for this work (`docker-compose.dev.yml`): the
API is served by PHP's built-in server, and a mail catcher (Mailpit) keeps every mail at
`http://localhost:8025`; nothing leaves the Mac. The credentials in `docker-compose.yml` are throwaway values
for this local database. The server answers the consent versions `draft-2`, which the app is built for.

Check it:

```sh
curl -s http://localhost:8080/api/v1/health          # {"status":"ok",…}
```

**An account must confirm its e-mail address before it can log in** (until then a login answers
`invalid_credentials`). Mails wait in the database until they are sent:

```sh
make mail                                            # "Sent 1 mail, …": now it is in the mail catcher
curl -s http://localhost:8025/api/v1/messages        # the newest first; each has an ID
curl -s http://localhost:8025/api/v1/message/<ID>    # its "Text" holds the link …/verify-email?token=<token>
```

The link points to the web client, which is not running. Confirm through the API instead, with the token of
the link and the account's password (this also logs in):

```sh
curl -s -H 'Content-Type: application/json' \
  -d '{"token":"<token>","password":"<the password>","refreshIn":"body"}' \
  http://localhost:8080/api/v1/auth/verify-email
```

To make a second account without the app (a friend for the first one), register it through the API
(`POST /auth/register`; the body is `RegisterRequest` in `api/openapi.yaml`: every consent is
`{"accepted":true,"version":"draft-2"}`), then `make mail` and confirm it the same way.

What friends see of each other (duel results, league ranks, feed entries, badges) comes from days that are
final, 48 hours old, made final by the cron command
(`docker compose run --rm php php bin/console cron:run`). On a fresh database these screens therefore show
their empty and "still running" states. Say in the report which states you could not reach for that reason;
do not write rows into the database by hand to get them.

`docker compose -f docker-compose.yml -f docker-compose.dev.yml down` stops everything; add `-v` to throw the
local database away and start clean (`make migrate` again).

### Sharing the Mac with the Android agent

The Android work (`android/MAC-AGENT.md` on the branch `dev/android`) may run on this Mac at the same time, in its own working copy (a second clone,
or `git worktree add`). Both use **one** local server and one database. Checked on the Linux machine on
16 December 2026: a second `make serve` cannot start while one runs (the container's name `smoke-detector-api`
and the ports 8080 and 8025 are taken) and does no harm to the first; started from two folders, Docker would
otherwise make two separate databases, which is not wanted.

- **Before `make serve`, ask whether a server already answers:** `curl -s http://localhost:8080/api/v1/health`.
  If it does, use it: skip `make setup`, `make migrate` and `make serve`, and **never stop it** or remove its
  database. If nothing answers, start it yourself and say in the report that this agent owns the server.
- **With a server you did not start,** run the server's commands inside its container, from any folder:
  `docker exec smoke-detector-api php bin/console mail:send` (instead of `make mail`) and
  `docker exec smoke-detector-api php bin/console cron:run`.
- **Test accounts carry your prefix:** `ios-…@example.org`. Never log in to, change or delete an account
  of the other prefix, and expect its mails in the mail catcher next to yours.
- **Tests that need the server stopped come last,** and only if you started the server yourself or the owner
  says the other agent is finished. Otherwise list them as not done. (Flight mode on your own emulator or
  simulator is no problem: it stops nothing for the other agent.)
- **One heavy job at a time** unless the Mac has memory to spare: do not build while the other agent builds.

## Phase 4: test the app for real

Three tools, in this order of preference:

1. **A UI test target (XCUITest)**, added through `project.yml`, that drives the real app in the simulator
   against the local server. Cover at least: registration with the three consents, onboarding, login, logout,
   logging and undo on the dashboard, check-in, a friend request between two accounts, a duel, a league, the
   feed, the progress screen, each settings part, the data export, deleting the account, a German run
   (`-AppleLanguages "(de)" -AppleLocale de_AT`), the plural forms and number formats of the checklist, and
   `performAccessibilityAudit()` on every screen. Give views stable accessibility identifiers where a test
   needs one. Test names carry the requirement id.
2. **`xcrun simctl`** for what a UI test cannot do:
   - `simctl openurl booted "smokedetector://invite#K7M2QX9RTB"` signed in, signed out, with the friends
     screen open, and twice in a row. A friend request from a link must be asked first, never sent by itself.
   - `simctl push booted org.example.smokedetector payload.json` for a tap on a notification of each type in
     each state (killed, background, front, login, offline start). The app reads only the top-level `type` of
     the payload. Asking the system for a device token fails without the push entitlement (it is commented
     out in `project.yml` until there is a paid developer account): the settings must then say that
     notifications could not be turned on, within the time limit.
   - `simctl get_app_container booted org.example.smokedetector data` to inspect the container after a logout,
     an account deletion and an export (the checklist says which files must be gone); the corrupt and the
     unreadable logbook file; delete and reinstall for the install marker.
   - `simctl io booted screenshot` for every screen in light and dark, English and German, saved under
     `reports/ios-shots/` (local only). Look at each picture yourself and fix what is visibly wrong: clipped
     text, overlaps, missing translations, unreadable contrast.
3. **No connection** (last, and only under the rule of "Sharing the Mac"): the simulator has no flight mode.
   Stop `make serve` to test the offline start, the
   waiting logs, "Log out anyway?" and the time limit of turning notifications on, and say in the report that
   this was a server that does not answer, not a phone without a network.

Every bug you find: reproduce, fix (test first where the package is concerned), re-run. Keep a table
"checklist item, how checked, result" as you go.

## Phase 5: finish what is not written

In this order, each a separate commit:

1. `BGAppRefreshTask`: sending the waiting logs in the background (`ios/README.md` names it as not written).
   The decision "send only for the account whose session is stored, show and log nothing" belongs in the
   package with tests; the registration with the system belongs in the app. Note what the README says about
   the Keychain while the phone is locked. Test it with the simulator's debug trigger and say what a real
   device still has to show.
2. Haptics (the `Feedback` type in the dashboard's view, marked TODO): a light one for a saved +1, and one per
   event of a check-in's `celebration.events`, simplified with Reduce Motion. They cannot be felt on a simulator: write it, say it
   is unverified. **Sounds are left out:** `docs/BRAND.md` describes them, but no sound file exists yet.
3. A CI job in `.github/workflows/ci.yml` that runs `swift test` and the simulator build on a macOS runner
   for changes under `ios/`, so the branch is checked from now on. It changes the project's CI: list it in the
   report for the owner's review.
4. Anything else `ios/README.md` names as not built that needs no decision. Leave the placeholder icon and
   launch screen (the artwork does not exist yet), and leave the bundle id.

## What you cannot do: leave it for the owner, listed

A real iPhone; VoiceOver heard by a person; real push through APNs and the early-launch test (both need the
paid Apple Developer Program and a device); haptics; the Organizer's privacy report (try
`xcodebuild archive CODE_SIGNING_ALLOWED=NO` and report whether it archives); a universal link that opens the
app from an `https` invite link (it needs a file on the web host: issue #52); TestFlight and the store.

## When you are done

1. Run everything once more from a clean checkout: `swift test`, the simulator tests, the UI tests.
2. Update `ios/README.md`: what is now compiled and verified, with the numbers; remove statements that are no
   longer true; keep the list of what only a device can show. Update `docs/HLD.md` §6.5 where the design
   changed.
3. Write `reports/ios-mac-first-build.<YYYYMMDD-HHMM>.md` (local only): tool versions; test counts; every
   class of compiler error and its fix; every bug found and fixed; the checklist table; hot-zone changes for
   review; decisions you took in the owner's absence; what stays unverified and why; what the owner should try
   by hand, as steps.
4. Scan, push, and add a comment with the report's summary to pull request #58 and to GitHub issue #53 (the
   summary itself, not a path on this Mac; nothing personal). Do not close the issue, and do not mark the pull
   request ready: that is the owner's step.

## Later, only if the owner asks: Android

The Android client (`dev/android`, pull request #60, `android/README.md` "First run on a real phone") can be
tried the same way on this Mac with Android Studio's emulator (its Debug build expects
`http://10.0.2.2:8080/api/v1`, which is the `make serve` of this branch: `dev/android` does not have the
target yet). Not part of this task.
