# Instructions for the agent on the Mac: run, test and finish the Android app

You are a Claude Code session on the owner's Mac (Apple silicon), with Android Studio installed. The Android
client of Smoke Detector was written on a Linux machine. Its logic (`android/core`) and its screen models
(`android/screens`) are plain Kotlin and all their tests pass there (162 and 623 test runs); the debug app
builds and lint has no errors. **The app itself (`android/app`: Compose, Room, the Keystore, WorkManager) has
no tests of its own and never ran on a phone or an emulator.** Your job is to run it on an emulator against a
local server, test every screen for real, fix what breaks, and write down what you verified and what you could
not.

Work through the phases in order and do not stop between them to ask. The owner reviews afterwards.

## Read first

1. This file. The owner's working agreement (`CLAUDE.md`) is not in the repository, so its rules are repeated
   under "Rules" below.
2. `android/README.md`, above all "First run on a real phone (checklist for the owner)", "What I expect to
   misbehave on a device (unverified)" and the sections "What only a person with a device can check" of each
   slice. This file tells you how to work; that file tells you what to check.
3. `docs/HLD.md` §6.4 (the Android client's design and its known limits) and, for the state of the whole
   project, `HANDOFF.md` on the branch `docs/handoff-after-mobile`
   (`git show origin/docs/handoff-after-mobile:HANDOFF.md`). `docs/SRS.md` holds the requirements (ids `FR-…`,
   `NFR-…`), `api/openapi.yaml` the contract.

## Rules

- **Clone fresh.** The history was rewritten on 25 November 2026; an older clone must not be pulled.
  `git clone https://github.com/nebulai13/smoke-detector && cd smoke-detector && git checkout dev/android`.
  If the iOS work has its own clone on this Mac, use a second folder (or `git worktree add`), not the same
  working tree.
- **Work on `dev/android` only** (it is draft pull request #60). Commit small, push often. Before every push:
  `ggshield secret scan commit-range origin/dev/android..HEAD` (if ggshield is not installed or not logged in,
  say so and ask the owner; do not push without a scan, and never override a finding).
- **Never** merge into `main`, tag, deploy, create or change anything in a Google Play or Firebase account,
  sign a release with a real key, connect to the owner's server, or put a real server address into the app, a
  test or a document (examples use `api.example.org`). Debug builds talk to the local server only. You need
  no secret for this work: no `.env`, no `server.info`, no `google-services.json`. If you find one, do not read
  or print it.
- **The repository is public.** Nothing personal goes into a commit, an issue or a pull request: no name, no
  e-mail address, no host name, no path of the owner's machine (write `$HOME/…`). Test accounts are made up,
  `android-…@example.org`.
- **Local only, never committed** (git ignores them): `reports/`, `instructions/`, `CLAUDE.md`, `.env`,
  `android/local.properties`.
- **Hot zones** (auth, consent, export, account deletion, what friends see, scoring rules, migrations): do not
  change the backend or the API contract. If the app's side of a hot zone is wrong (for example the Keystore
  token store, the logout or the erasure after an account deletion), fix it on this branch, and list it in
  your report under "hot zone, for review" with the blast radius (what depends on it and what could break).
- **Tests first.** The tests of `:core` and `:screens` are the specification. Never change or delete a test to
  get green. A bug in `:core` or `:screens` gets a failing test first (its name carries the requirement id,
  e.g. ``fun `FR-LOG-05 …`()``), then the fix; both modules stay plain Kotlin (no Android class in them). One
  rule of the screen models that every audit checked: a model never calls the session, a store or another
  model while it holds its own lock.
- **The words are generated.** `android/app/src/main/res/values{,-de}/strings.xml` come from the web client's
  words and `android/tools/native-strings.json` through `python3 -I android/tools/gen_strings.py`. Never edit
  the XML by hand; a new text is a new key in the JSON file (and in `Text.kt` and `Words.kt`), then generate.
- **Report honestly.** "Verified" means you ran it and saw the result. Reading the code is not verifying.
- **One heavy job at a time on this Mac.** Do not build or test while the iOS work (Xcode, the iOS simulator)
  is building, unless the Mac has memory to spare: an emulator, a simulator, Docker and two builds together
  are too much for 16 GB. The tracked `android/gradle.properties` is small on purpose (1.5 GB heap, no daemon,
  two workers): leave it as it is and raise the limits, if you want, in your own `~/.gradle/gradle.properties`.

## Phase 0: tools

Android Studio brings the SDK (normally `$HOME/Library/Android/sdk`) and a JDK
(`/Applications/Android Studio.app/Contents/jbr/Contents/Home`). Check and report:

```sh
export ANDROID_HOME="$HOME/Library/Android/sdk"
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
adb version; emulator -version; sdkmanager --version; java -version; docker version; gh auth status
```

- No `sdkmanager`: install "Android SDK Command-line Tools" (Android Studio → Settings → SDK Manager → SDK
  Tools), or `brew install --cask android-commandlinetools`; if Android Studio's first-run wizard was never
  finished, tell the owner to open it once.
- The build was made with **JDK 17** (`brew install openjdk@17`, then `export JAVA_HOME=…`). Try 17 first; if
  you use Android Studio's own JDK instead, say which version and whether everything passed with it.
- What the build needs from the SDK (the names can differ a little: check `sdkmanager --list`):
  `platform-tools`, `emulator`, `build-tools;36.1.0`, the platform `android-36.1` (the build asks for API 36
  with minor level 1), and two emulator images for Apple silicon: API 36 and API 31 (Android 12, for the
  notification permission), e.g. `system-images;android-36;google_apis;arm64-v8a`. Accept the licences with
  `sdkmanager --licenses` (tell the owner if that needs a person).
- Two emulators: `avdmanager create avd -n sd-36 -k "system-images;android-36;google_apis;arm64-v8a" -d pixel_8`
  and the same for API 31 as `sd-31`. Start one with `emulator -avd sd-36 -no-snapshot -no-boot-anim &`, wait
  with `adb wait-for-device` and until `adb shell getprop sys.boot_completed` answers `1`.
- Docker (Docker Desktop, OrbStack or colima) for the backend; `ggshield`; Python 3 for the generator.
- `cd android && echo "sdk.dir=$ANDROID_HOME" > local.properties`.

## Phase 1: what passed on Linux must pass here

From `android/`:

```sh
./gradlew :core:test :screens:test          # expect 162 and 623 runs, none failing
./gradlew :app:assembleDebug :app:lintDebug # the APK builds; lint has no errors
python3 -I -B -m unittest discover -s tools -p 'test_gen_strings.py'
```

A failure here is a real finding (a difference between the machines): investigate it, do not skip it. Run the
two test tasks three times; a test that fails only sometimes is a finding too.

## Phase 2: a local server

The emulator reaches the Mac itself as `10.0.2.2`, and the debug build's default address is
`http://10.0.2.2:8080/api/v1` (another one: `-Psmokedetector.apiBaseUrl=…`; the core accepts plain http only
for `localhost`, `127.0.0.1` and `10.0.2.2`). These commands were run on the Linux machine on 15 December 2026
and work with any Docker; run them from the repository's root:

```sh
make setup      # builds the PHP image, installs the backend's dependencies
make migrate    # creates the tables in the local development database
make serve      # the API at http://localhost:8080/api/v1; keep it running in its own terminal, Ctrl-C stops it
```

`make serve` and `make mail` are development-only targets (`docker-compose.dev.yml`, the same files as on the
branch `dev/ios`): the API is served by PHP's built-in server, and a mail catcher (Mailpit) keeps every mail at
`http://localhost:8025`; nothing leaves the Mac. The credentials in `docker-compose.yml` are throwaway values
for this local database. The server answers the consent versions `draft-2`, which the app is built for. If
the iOS work already runs this server on the Mac, use that one ("Sharing the Mac" below).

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

A second account (a friend for the first one) is made the same way through the API (`POST /auth/register`;
the body is `RegisterRequest` in `api/openapi.yaml`: every consent is
`{"accepted":true,"version":"draft-2"}`), then `make mail` and the confirmation.

What friends see of each other (duel results, league ranks, feed entries, badges) comes from days that are
final, 48 hours old, made final by the cron command
(`docker compose run --rm php php bin/console cron:run`). On a fresh database these screens therefore show
their empty and "still running" states. Say in the report which states you could not reach for that reason;
do not write rows into the database by hand to get them.

`docker compose -f docker-compose.yml -f docker-compose.dev.yml down` stops everything; add `-v` to throw the
local database away and start clean (`make migrate` again).

### Sharing the Mac with the iOS agent

The iOS work (`ios/MAC-AGENT.md` on the branch `dev/ios`) may run on this Mac at the same time, in its own working copy (a second clone,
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
- **Test accounts carry your prefix:** `android-…@example.org`. Never log in to, change or delete an account
  of the other prefix, and expect its mails in the mail catcher next to yours.
- **Tests that need the server stopped come last,** and only if you started the server yourself or the owner
  says the other agent is finished. Otherwise list them as not done. (Flight mode on your own emulator or
  simulator is no problem: it stops nothing for the other agent.)
- **One heavy job at a time** unless the Mac has memory to spare: do not build while the other agent builds.

## Phase 3: the first run

`./gradlew :app:installDebug`, then `adb shell am start -n org.smokedetector.app/.MainActivity`. Watch
`adb logcat` for a crash (`adb logcat -b crash`, `AndroidRuntime`). Go through the app once by hand-like
commands (`adb shell input …`, or `uiautomator dump` to find what is on the screen) far enough to see that it
starts, registers, logs in and logs a "+1". Every crash and every wrong screen: reproduce, find the cause, fix
(test first where `:core` or `:screens` is concerned), run again.

**Pictures.** The app sets `FLAG_SECURE` on its window, so `adb exec-out screencap` gives a black picture and
a UI test cannot capture the screen. That is intended and must stay so in every build a person gets. For this
work, add a switch that exists in debug builds only and is off unless asked for
(`-Psmokedetector.allowScreenshots=true` → a `BuildConfig` value read where the flag is set; a release build
must not be able to turn it on). The owner approved this switch on 16 December 2026, as described here; name
it in your report with the lines that guarantee a release build cannot use it. Test the recents screen and "a
screenshot is refused" with the switch off.

## Phase 4: test the app for real

1. **Instrumented tests** (`android/app/src/androidTest`, Compose UI test and UiAutomator, added through the
   version catalog `gradle/libs.versions.toml`), run with `./gradlew :app:connectedDebugAndroidTest` on the
   emulator against the local server. They are the app module's first tests. Cover at least: registration with
   the three consents, onboarding, login, logout (also with logs waiting: the question), logging and undo on
   the dashboard, check-in, the main menu and the back button through every screen, a friend request between
   two accounts, a duel, a league, the feed, the progress screen, each settings part (German switches the
   whole app at once), the data export through the "save as" picker (the file holds the server's JSON; a
   cancelled picker keeps the export ready), deleting the account, the plural forms and grouped numbers in
   both languages, and Compose's accessibility checks on every screen. Give composables test tags where a
   test needs one. Test names carry the requirement id.
2. **`adb`** for what a UI test cannot do, each from the README's checklist:
   - The invite link: `adb shell am start -a android.intent.action.VIEW -d "smokedetector://invite#K7M2QX9RTB"`
     signed in, signed out (also from the registration screen: it must not throw the form away), with the
     friends screen open, twice in a row, and a second link with another code while the question is open. A
     friend request from a link must be asked first, never sent by itself.
   - A notification tap without Firebase:
     `adb shell am start -n org.smokedetector.app/.MainActivity --es type duel_result` at a cold start signed
     in (the duels open once the account is loaded, never the login in between), at the offline start (nothing
     changes), signed out (the login, the target dropped), and with `--es type nonsense`.
   - No connection: `adb shell cmd connectivity airplane-mode enable` (and `disable`): log, then back online:
     sent without a tap; the offline start after a cold start; "Log out anyway?".
   - The background sync: with logs waiting in flight mode, send the app to the background and swipe it away
     (not "Force stop"), turn flight mode off; `adb shell dumpsys jobscheduler | grep org.smokedetector.app`
     for the job id, `adb shell cmd jobscheduler run -f org.smokedetector.app <id>` to run it at once; the
     logs reach the server without opening the app. Nothing about a token or a password in `adb logcat`.
   - Process death: `adb shell am kill org.smokedetector.app` with the app in the background (typed input is
     lost on purpose; nothing crashes; with the "save as" picker open nothing is written and nothing false is
     said).
   - What is left on the device: `adb shell run-as org.smokedetector.app ls databases/ no_backup/ shared_prefs/
     cache/` after a logout, after an account deletion and after an export (the README's steps 11, 13 and 14
     say what must be gone). `adb shell pm clear org.smokedetector.app`: signed out, nothing left.
   - The notification permission: on `sd-31` no question at all; on `sd-36` no question before the button.
     Without Firebase the settings say the device cannot get notifications yet.
   - Display: `adb shell settings put system font_scale 2.0`, `adb shell cmd uimode night yes`, a narrow
     screen (`adb shell wm size 720x1280`, `wm size reset` afterwards), a rotation while a request is busy,
     a change of date and time zone on the emulator for the dashboard's day change.
   - A release build: `./gradlew :app:assembleRelease -Psmokedetector.releaseApiBaseUrl=http://10.0.2.2:8080/api/v1`
     will be refused or cannot talk to the server (a release build is https only, and that is right): do not
     weaken it. Run `:app:minifyReleaseWithR8` as on Linux and say that the shrunk app as a whole stays
     unverified until there is an https test server.
3. **Pictures** of every screen in light and dark, English and German, at normal and 200 % font, saved under
   `reports/android-shots/` (local only), with the debug switch of Phase 3. Look at each picture yourself and
   fix what is visibly wrong: clipped text, overlaps, missing translations, unreadable contrast, content under
   the system bars or the keyboard.

Every bug you find: reproduce, fix (test first where `:core` or `:screens` is concerned), re-run. Keep a table
"checklist item, how checked, result" as you go.

## Phase 5: finish what is not written

In this order, each a separate commit:

1. A "Close" word for the picker dialogs of the settings (they borrow "OK" today): a new key through the
   generator, in English and German.
2. Where the accessibility focus goes after a screen change, an error and a dialog (the README says it is not
   built anywhere), as far as Compose's test checks can show it.
3. A CI job in `.github/workflows/ci.yml` that runs `:core:test`, `:screens:test`, `:app:assembleDebug` and
   `:app:lintDebug` for changes under `android/` (a Linux runner is enough; no emulator in CI), so the branch
   is checked from now on. It changes the project's CI: list it in the report for the owner's review.
4. Anything else `android/README.md` names as not built that needs no decision.

Leave alone: **Firebase and real notifications** (the owner's decision and account; `NoPushTokens` stays),
sounds and animations (`docs/BRAND.md` describes them, no asset exists), the placeholder icon, the application
id, a `SavedStateHandle` for typed input (left out on purpose for the password), and the move to SDK platform
37.

## What an emulator cannot show: leave it for the owner, listed

- A real phone's Keystore: hardware-backed keys, a key lost after a system update or a changed screen lock,
  makers whose Keystore fails now and then.
- Makers' battery savers and real Doze timing for the background sync; a phone that was restarted.
- TalkBack heard by a person (reading order, the voice's language against the account's language).
- Password managers and autofill of real phones on the login, the invite code and the deletion's password.
- Real TLS: the local server is plain http, so the stale-connection probe on a TLS socket and certificate
  errors stay unverified.
- Networks that are never validated (some company Wi-Fi), a weak mobile connection.
- Real notifications (Firebase, a notification of each type, a token renewal): README step 19.
- An https invite link that opens the app (a file on the web host: README step 20, issue #52).
- A second real phone for friends, and how the app feels in the hand: speed, the keyboard, edge-to-edge on
  different screens.
- Google Play: signing, the store listing, the data safety form.

## When you are done

1. Run everything once more from a clean checkout: `:core:test`, `:screens:test`, `:app:assembleDebug`,
   `:app:lintDebug`, `:app:connectedDebugAndroidTest`.
2. Update `android/README.md`: what now ran on an emulator, with the numbers; remove statements that are no
   longer true; keep the list of what only a real phone can show. Update `docs/HLD.md` §6.4 where the design
   changed.
3. Write `reports/android-mac-first-run.<YYYYMMDD-HHMM>.md` (local only): tool versions (the JDK used); test
   counts; every crash and bug found and its fix; the checklist table; hot-zone changes for review; decisions you took in the owner's absence; what stays unverified and why;
   what the owner should try by hand on a real phone, as steps.
4. Scan, push, and add a comment with the report's summary to pull request #60 and to GitHub issue #54 (the
   summary itself, not a path on this Mac; nothing personal). Do not close the issue, and do not mark the pull
   request ready: that is the owner's step.
