# iOS client

Step 9 of the build plan. **Everything in the package is built, and all 705 of its tests pass on Linux** (Docker,
`swift:6.1-noble`, three full runs in a row with the same result, no warnings). The tests were not changed to get
there.

- **The core** (session, API, logbook, auto-sync, the logbook's file store; ported from the web core, HLD §6.1,
  §6.5), including what three audits of the built code found.
- **The screens**: slice 1 (start and account gate, login, registration, asking for a password reset, onboarding,
  offline start, logout), slice 2 (the dashboard), slice 3 (friends, duels, leagues, the main menu, the invite link)
  and slice 4 (the feed, the progress, the settings with push on the device, the data export and deleting the account,
  "More"): the screen models, with what the audits found, the final one included (G1 to G9, "The final audit" below).
- **The SwiftUI side** (`App/Sources`) is written and **has never been compiled** (no Xcode on Linux).

**What was never run** (it cannot be on Linux): every line under `ios/App` (the views, the tab bar, the Keychain, the
`UserDefaults` stores, the install marker, push with `UNUserNotificationCenter` and APNs, the app delegate, the share
sheet, the connection watch), and with it **all accessibility code of the views** (VoiceOver focus, announcements,
labels, selected states): it is written, it was never heard. Also never run: the package on an Apple platform. The
checklist at the end ("A Mac's first build: the checklist") is the order in which to find out.

## The server address (`SMOKE_DETECTOR_API_BASE_URL`)

No server is named in the code. The app reads its API root from the Info.plist key `APIBaseURL`, which `project.yml`
fills from the build setting `SMOKE_DETECTOR_API_BASE_URL`:

- **Debug** builds: `http://localhost:8080/api/v1` (the simulator reaches the Mac as localhost; the core accepts plain
  http only for `localhost` and `127.0.0.1`).
- **Release** builds: no default. Give it on the command line
  (`xcodebuild … SMOKE_DETECTOR_API_BASE_URL=https://<host>/api/v1`) or in an untracked `.xcconfig`. Without it the app
  stops at its first start with "This build names no server: set SMOKE_DETECTOR_API_BASE_URL (see ios/README.md)."
  Any address that is not https (other than localhost) makes every request fail with `InsecureBaseURL`.

## Layout

```
ios/
  SmokeDetectorCore/            Swift package: Swift + Foundation (+ Observation), builds on Linux and Apple platforms
    Package.swift               swift-tools-version 6.0, iOS 17 / macOS 14, Swift 6 language mode, no dependencies;
                                two libraries: SmokeDetectorCore and SmokeDetectorScreens
    Sources/SmokeDetectorCore/
      HTTP.swift                HTTPRequest, HTTPResponse, protocol HTTPTransport, URLSessionTransport
      Errors.swift              APIProblem (problem+json, Retry-After), NetworkError, WrongAccountError, InvalidPathParameter
      Contract.swift            the shapes of api/openapi.yaml the core needs (Session, LogItem, LogSyncResult, Day, …)
      AccessToken.swift         AccessToken.userId(of:): the `sub` of a JWT, unchecked
      Session.swift             Session, protocol TokenStore, protocol DeviceFlags
      API.swift                 API, Endpoint
      Logbook.swift             Logbook, protocol LogbookStore, InMemoryLogbookStore
      FileLogbookStore.swift    the app's store: a versioned JSON file per user (moved here by the second audit)
      AutoSync.swift            AutoSync, AppEvent
      Services.swift            Services: session, api, api(for:), logbook(for:)
      Protected.swift           a value behind a lock (Session, Logbook, Services and AutoSync share state through it)
    Sources/SmokeDetectorScreens/   what the screens do, without SwiftUI (see "The screens")
      AppModel.swift            the shell and the account gate: Route, start, offline start, guards, logout, language
      LoginModel.swift, RegisterModel.swift, ForgotPasswordModel.swift, OnboardingModel.swift, OfflineStartModel.swift
      Route.swift               where the app is (the web's addresses)
      Phrase.swift              Phrase (a key of the catalog and its arguments), TextKey, Language
      Problems.swift            FieldName, the rules that turn an error into words
      Contract.swift            the shapes the core lacks: Me, PlanRequest, RegisterRequest, ConsentVersions, ConsentTexts, …
      DeviceStorage.swift       protocols LastAccountStore, AccountDeviceData
      DashboardModel.swift      the dashboard (slice 2), Celebration, OpenDayRow, RejectionNote
      DashboardContract.swift   Dashboard, GameProgress, DayList, DayEvent(Type), CheckInResult, PublicUser, NudgeList
      LastProductStore.swift    protocol LastProductStore: the product an account logged last on this device
      LocalDate.swift           LocalDate (days from the server's date string), NumberWords
    Tests/SmokeDetectorCoreTests/
      Support/                  FakeTransport (the fake server), FakeTokenStore, FakeFlags, JSONValue, helpers
      *Tests.swift              see "The tests, ported from the web"
    Tests/SmokeDetectorScreensTests/
      Support/                  copies of the core's fakes; Phone (a phone with its server, Keychain, flags and logbooks);
                                Catalog (reads the catalog and the web's words; SHA-256)
      *Tests.swift              see "The screens: the tests"
  App/                          the app (SwiftUI); NOT COMPILED so far (each file says so at its top)
    project.yml                 XcodeGen spec: no hand-written .xcodeproj is committed
    Sources/SmokeDetectorApp.swift   puts the parts together; install marker; NWPathMonitor → `.connectionRestored`
    Sources/Storage/            KeychainTokenStore; DeviceDefaults (the UserDefaults notes: DeviceFlags, LastAccountStore,
                                LastProductStore, ShownBadgesStore, PushOwnerStore, DeviceIdentity, AccountDeviceData);
                                InstallMarker; LogbookFiles (the directory of the package's FileLogbookStore, excluded
                                from backups) and LoggerStorageReporter (fixed log lines, never a file name or an id)
    Sources/Push/               SystemPush: the system's permission, APNs registration, the app delegate (token, tap)
    Sources/Views/              RootView (switches on Route), MainTabs (the tab bar of Route.mainMenu, More and the pages
                                behind it), one thin view per screen model (DashboardView, FriendsView, DuelsView,
                                LeaguesView, FeedView, ProgressScreenView, SettingsView, …), Words (Phrase → text,
                                plurals through LocalizedStringResource, numbers grouped in the app's language)
    Resources/Localizable.xcstrings  the string catalog: English and German for every TextKey (generated)
    Resources/PrivacyInfo.xcprivacy  the privacy manifest
  tools/make_catalog.py         writes the catalog from TextKey and the web's words (see "The catalog")
```

The app target holds everything that needs Apple frameworks: the SwiftUI views (thin: they bind to the screen
models), the Keychain `TokenStore`, `DeviceFlags`, `LastAccountStore`, `LastProductStore` and `AccountDeviceData` on
`UserDefaults`, the badges shown, the push owner and the device id on `UserDefaults`, the install marker, where the
logbook files live, the connection watch (`NWPathMonitor`), the scene phase and the device's midnight (both fed to the
dashboard), push (`UNUserNotificationCenter`, APNs, the app delegate). Not written yet: `BGAppRefreshTask`.

**What the device keeps in `UserDefaults`, and what a logout forgets**: per account the product logged last and the
badges shown (forgotten by `AccountDeviceData.forget` at a logout and an account deletion); the push owner (forgotten
by the logout itself, before the session ends, and when push is turned off); the account last signed in (removed
whenever the session ends). Kept across logouts: the device id (it names the installation, not a user), the install
marker, and the core's note "a logout is owed" (cleared once the logout is delivered).

**The logbook is a file, not SwiftData**: `FileLogbookStore` of the package (tested on Linux against the same store
contract as the in-memory store, and for what a file adds): one JSON file per user, with a `version`, written whole
and atomically after every change by an actor. A failed write changes nothing; the sequence never goes back (the
counter is in the file and `clear()` does not lower it); a file of an older build still opens; a file that cannot be
read or decoded is moved aside as `.corrupt` (kept for a person to look at, never deleted), reported once, and the
logbook starts empty instead of being blocked for ever. The app keeps the files in Application Support/Logbooks,
excluded from backups (a failed exclusion is logged).

**File protection: `completeUntilFirstUserAuthentication`, not `complete`.** With `complete` the file cannot be read
while the phone is locked, so a background refresh (`BGAppRefreshTask`, to come) could not send the outbox, and a log
made from a notification on the lock screen could not be kept. The file is encrypted on disk until the first unlock
after a boot, like the Keychain item (`AfterFirstUnlockThisDeviceOnly`); the cost is that it is readable while the
phone is locked after that, which is what the background sync needs.

## Build and test

### On Linux (how step 9 is built and tested so far)

Docker with the image `swift:6.1-noble`, from `ios/SmokeDetectorCore`. The tests of the screens read the string
catalog (`ios/App/Resources`) and the web's words (`web/src/i18n`), which lie outside the package: the repository is
mounted read-only as well and named in `SMOKE_DETECTOR_REPO` (without it, those tests fail and say so; on a Mac they
find the files from their own path):

```sh
cd ios/SmokeDetectorCore
docker run --rm --user "$(id -u):$(id -g)" -e HOME=/tmp -v "$PWD":/pkg -w /pkg swift:6.1-noble swift build
docker run --rm --user "$(id -u):$(id -g)" -e HOME=/tmp -v "$PWD":/pkg -v "$PWD/../..":/repo:ro \
  -e SMOKE_DETECTOR_REPO=/repo -w /pkg swift:6.1-noble swift test
```

`--user` keeps the files in `.build/` owned by you; `HOME=/tmp` gives SwiftPM a writable home. To run one test
class or test: `swift test --filter SessionTests` or `--filter SessionTests/test_NFR_05_…`.

### On a Mac (Xcode 16 or later, macOS 14 or later)

```sh
cd ios/SmokeDetectorCore && swift test          # the core, on macOS
brew install xcodegen
cd ios/App && xcodegen generate && open SmokeDetector.xcodeproj   # the app
```

The core's tests also run on an iOS simulator: open `ios/SmokeDetectorCore/Package.swift` in Xcode, pick a
simulator and press ⌘U.

### What cannot be verified on Linux

- That the package builds for iOS and macOS (only Linux is built here; the core uses nothing Apple-only, and
  `URLSession` is imported from `FoundationNetworking` where it lives on Linux).
- `URLSessionTransport` against a real server (the session's tests use a fake transport). It is kept small on
  purpose: an ephemeral `URLSession` without cookies and without a cache, and a session delegate that refuses
  redirects (tested against a loopback server, on Linux too). That it really sends no cookie and that a cancelled
  task stops the request are for a Mac to check.
- Everything in `App/`: SwiftUI, XcodeGen, the Keychain, `BGAppRefreshTask`, `NWPathMonitor`, APNs, and that Xcode
  compiles the string catalog (`Localizable.xcstrings`, written by hand as JSON) with its plurals.
- That the logbook survives a real restart of the app on a device, with iOS's file protection (`FileLogbookStore` is
  tested on Linux, restart included).
- **The Keychain outlives the app, `UserDefaults` does not.** A refresh token stored in the Keychain survives
  deleting and reinstalling the app, while `UserDefaults` (where `DeviceFlags` keeps the note "a logout is owed") is
  deleted with it. Without care, a reinstalled app finds a token without its note and renews a session the user
  logged out of (or one whose logout was never delivered). Decided: the app target clears the Keychain items of the
  app on the first launch after an install, detected by a marker in `UserDefaults` that is missing (it is written
  right after the clearing). Never before the first unlock: iOS may launch the app then (prewarming, a background
  launch), when `UserDefaults` can read as empty and the Keychain answers `errSecInteractionNotAllowed`; the marker
  does nothing while `isProtectedDataAvailable` is false and takes that Keychain answer as "cannot tell", so a valid
  session is never wiped or logged out by it. When the item cannot be removed for another reason, the logout is noted
  as owed instead. All of this is UNVERIFIED (see the checklist).

## Where the native core differs from the web core

Each point is also written in the doc comments of the code.

- **Refresh token** (contract: `LoginRequest.refreshIn`, `Session.refreshToken`, `RefreshTokenRequest`). The app
  asks for `refreshIn: body`. The answer of login, verify-email and refresh carries `refreshToken`; the session
  writes it to the `TokenStore` (the Keychain), replacing the one before (rotation). Refresh and logout send it in
  the JSON body. There is no cookie anywhere. An answer without `refreshToken` is `unexpected_response`.
- **Without a stored refresh token** `restore()` and `refresh()` answer "signed out" without a request, and
  `logOut()` sends nothing (on the web the browser may hold a cookie, so the web always asks).
- **A logout that is owed** keeps the refresh token in the store until the server took it, because the delivery must
  carry it; while it is owed nothing renews the session with it. The note itself is a flag in `DeviceFlags`
  (`UserDefaults`; the web: `localStorage`).
- **The token is removed from the store** on a delivered logout (only a `204`; a logout the server refused with its
  own problem document for 400 or 422 is given up the same way), on `end()`, and when the server refuses a renewal as
  the contract says (`401 invalid_refresh_token`, or `422 validation_failed`, each with the server's problem
  document). It stays on a missing connection, a failure of the server (5xx), and any other 400, 401 or 422 (the page
  of a proxy, `401 unauthorized`): those throw `APIProblem` and keep the session.
- **A refresh whose connection failed is asked again** (`NetworkError.kind == .connectionFailed`) at once, with the
  same token, while less than 8 seconds have passed since its first try (the injected clock `now`), at most three
  tries, inside the one shared refresh. Each try keeps the normal time limit; a try that ran out of time
  (`.timedOut`) and any answer are final; a logout, `end()` or login in between ends the tries. (A first version gave
  each try a short time limit of its own: that abandons slow answers whose token rotation the server has already
  made, which is how a login gets lost on a slow network. Removed.)
- **A rotated token the Keychain refuses** is kept in memory for this run: the refresh succeeds, the next refresh
  writes it again before it is sent, and a logout carries it (and tries to store it for an owed delivery).
- **Late answers are dropped:** a login or verify-email answer that arrives after `logOut()`, `end()` or a login
  started later throws `CancellationError` and leaves the Keychain and the note of an owed logout as they were (also
  when it had already written its token: that is put back). An owed logout is read together with its token in one
  step, so it is delivered with the token it was owed for, never with a newer one.
- **A login over an owed logout** clears the note before the session counts as signed in (an app ended in between
  must not log the new session out at its next start), and does not deliver the old logout: the old token is replaced
  in the Keychain and its session on the server runs out by itself (60 days after its last use).
- **A listener that unsubscribed** is not called, also not for a change queued before it unsubscribed.
- **The session answer is checked against the contract**: `tokenType` `Bearer`, `expiresIn` at least 1, both tokens
  not empty; otherwise `unexpected_response`, and nothing is stored.
- **https only:** a `Session` or an `API` made with a base URL that is not https (plain http only to `localhost` and
  `127.0.0.1`) sends nothing; every call that would send throws `InsecureBaseURL` (`logOut()` sends nothing).
  `URLSessionTransport` follows no redirect (a delegate of the session answers `nil`): a 3xx is the answer.
- **Never logged** (NFR-06): requests, responses, endpoints, the session, the session answer and the auth bodies
  print no token, no password and no body, and the login request no e-mail address, also through `Mirror`, `dump`
  and the debugger (`CustomReflectable`).
- **The logbook after `clear()`:** a sync asked after `clear()` does not join the run from before it. An answer of a
  newer server does not block the outbox: an item with a `status` this version does not know stays pending, a day
  with an unknown `status` is left out. An `AutoSync` that is let go without `stop()` stops listening.
- **Storage and network behind protocols:** `LogbookStore` (`FileLogbookStore` in the app, `InMemoryLogbookStore` in the
  tests; each store call is one atomic step, what was one IndexedDB transaction) and `HTTPTransport`.
- **Ids** of logs are UUIDv7, lowercase, made on the device (the web uses a v4).
- **No tabs:** no Web Locks, no `storage` event. One `Logbook` per user per process (`Services.logbook(for:)`), so
  the foreground and a background refresh share its one-at-a-time sync.
- **Calls are typed by hand** (`Endpoint<Response>` and the structs in `Contract.swift`), not generated with
  `swift-openapi-generator` as HLD §6 plans: the generator is a build plugin with package dependencies, and the
  core is meant to have none. To be revisited when the screens need many more operations.
- **Time limit** is a `Duration` (default 30 s). The core gives a request up after it even when the transport does
  not stop (the tests use a fake request that ignores cancellation): the transport runs in a task of its own,
  raced against a timer, and the loser is cancelled but not awaited.
- **A logout is noted as owed before it is sent** (the web notes it after the answer). An app that is ended while
  the logout is in the air delivers it at the next start, instead of renewing the session the user ended. A
  delivered logout clears the note.
- **A `TokenStore` that cannot be read** is "cannot tell", not "signed out": `restore()` and `refresh()` throw its
  error and the status stays as it was. A store that refuses the token of a login makes the login throw (nobody is
  signed in). `logOut()` and `end()` never throw; when the store cannot be read at a logout, the logout is noted as
  owed.

### Concurrency

- `Session`, `Logbook`, `Services` and `AutoSync` are `final class`es whose state sits behind an `NSLock`
  (`Protected`), not actors: `Session.status`, `Session.end()` and `Services.logbook(for:)` answer synchronously,
  as on the web. `Mutex` (Synchronization) would need iOS 18. Nothing is awaited while a lock is held, and no
  listener or callback is called inside one.
- **The session has two locks.** `state` guards what is in memory and is held only for a few assignments, never
  while the Keychain or `UserDefaults` is called: `status`, `accessToken`, `userId` and `generation` answer at once,
  also while the Keychain is slow. `storeTurn` orders the calls of the `TokenStore` and the `DeviceFlags`: a step
  checks `generation`, writes, then commits to `state` and checks `generation` again. Only `logOut()` and `end()` raise
  `generation` without taking `storeTurn` first, and each does its own store step after the one under way, so the
  store ends in the state of the last change. Lock order: `storeTurn`, then `state`, never the other way. The risks:
  `end()` (synchronous) waits for a store step under way (a slow Keychain); a login answer that passed its check
  just before a `logOut()` writes its token, which that logout then delivers (the right token to end).
- **Listeners hear changes in the order they happened**: the calls a change makes due are queued in the same locked
  step as the change, and whoever finds nobody calling them calls them all, after both locks are released. Normally
  that is the thread of the change, before its call returns; when another thread is still calling the listeners of an
  earlier change, that thread calls the later ones too. A listener may use the session.
- One refresh and one sync at a time: the one in the air is a `Task` kept in the locked state, and whoever asks
  meanwhile awaits the same task (the refresh's tries included). A sync after `clear()` starts a run of its own.
- `Logbook`: settling a batch and `clear()` take turns (a small first-come-first-served lock across `await`s), so
  an answer that arrives at the moment of a logout cannot bring back rejections that `clear()` removed. The network
  request itself is never made inside a turn.
- `InMemoryLogbookStore` and `FileLogbookStore` are actors, so each call is one atomic step.
- The screen models are `@MainActor`. `AppModel` follows the session with a listener that may run on any thread: it
  forgets the account last signed in at once (synchronous `UserDefaults`) and hops to the main actor for the route.
  While `start()` or `tryAgain()` runs, they decide the route, not the listener. An account (`GET /me`, `PUT /me/plan`)
  that arrives after the session's `generation` changed is dropped.
- `DashboardModel` is a port of the web's `useToday` onto the main actor, whose suspension points play the part of
  JavaScript's awaits: one sync at a time (a `Task` kept in the model), one more queued behind it for whoever asks
  meanwhile; a stamp raised with every day taken over, so an older answer of the dashboard does not replace a newer
  day; a number for the newest question for the nudges. `open()` counts what waits before it asks anything: the
  account gate sends the same logs when it opens the home screen, and its sync could empty the outbox after the
  dashboard was answered but before the dashboard's own sync looked (found by a full test run that failed once in
  three; fixed, not by changing the test).
- `FriendsModel`, `DuelsModel` and `LeaguesModel` are main-actor models too: one change at a time per screen (`working`),
  and of overlapping loads (and league questions) only the answer to the newest is shown.

## The tests, ported from the web

One Swift test per web test, in the same order, with the same requirement id and meaning. Web tests without a
requirement id keep none. XCTest (it runs in the Linux container).

| Web test file | Swift test file | Web tests | Ported | Adapted (same meaning, other means) | Changed in meaning | Dropped | New |
|---|---|---|---|---|---|---|---|
| `web/src/core/api/api.test.ts` | `APITests.swift` | 18 | 18 | "sends cookies and the token to the app's own origin only" → `test_NFR_05_sends_the_token_to_the_API_root_only_and_never_a_cookie` | – | – | – |
| `web/src/core/session/session.test.ts` | `SessionTests.swift` | 27 | 26 | cookie → stored token in the body (restore, login, verify-email, logout); `localStorage`/`document.cookie` empty → only the refresh token is in the `TokenStore`, nothing owed | "a logout that reached the server leaves nothing to deliver" and "a logout that could not reach…": the start after a delivered logout sends no refresh (no token left); "after end() the next start asks the server as usual" → `…_after_end_the_next_start_sends_no_logout_and_is_signed_out` (no token left to ask with; what it checks, no logout owed, is the same) | "a logout in one tab that is still owed signs the other tabs out too" (no tabs) | – |
| – | `SessionTokenStoreTests.swift` | – | – | – | – | – | 12: token written on login and refresh, rotated token replaces the old, removed on refused renewal / delivered logout, kept on no answer / 5xx / owed logout, no request without a token, answer without `refreshToken`, late refresh answer after a new login, nothing printed |
| `web/src/core/logging/logbook.test.ts` | `LogbookTests.swift` | 24 | 23 | IndexedDB → `InMemoryLogbookStore`; "survives a restart" = a new `Logbook` over the same store; "every user has a logbook of their own" via `Services` and a store per user; the count `1.5` case cannot be written (a count is an `Int`) | – | "two tabs take turns, so an old item cannot overtake its correction" (no tabs, no Web Locks) | 2: ids are UUIDv7 of the time of logging; a logbook sends nothing with another user's token and keeps its logs |
| `web/src/core/logging/autosync.test.ts` | `AutoSyncTests.swift` | 3 | 3 | `online` / `visibilitychange` → `AppEvent` (`connectionRestored`, `becameActive`, `enteredBackground`) | – | – | – |
| `web/src/app/account-guard.test.ts` | `AccountGuardTests.swift` (`WhoseTokenItIsTests`, `APIOfOneAccountTests`) | 16 (the `it.each` has 9 cases) | 16 | `createServices` → `Services`; `apiFor` → `api(for:)` | – | – | – |
| **Total** | | **88** | **86** | | | **2** | **14** |

100 Swift tests in all.

**Tests of two audits (built: all pass).** 50 more tests check what two audits found wrong or untested
(file by file: `SessionRefreshRetryTests` (a refresh whose connection failed is asked again), `SessionStoreFailureTests`
(a Keychain that refuses or is slow), `SessionAuditTests` (late answers, owed logouts, refusals as the contract defines
them, the session answer checked against the contract, the order of notifications), `RedactionTests` (nothing prints
a secret, not even by reflection), `TransportSafetyTests` (no redirects, https only; the redirect test runs against a
loopback server, on Linux too), and new tests at the end of `LogbookTests` and `AutoSyncTests`). The declarations
they needed were marked `NOT BUILT YET` in the sources; they are built now. The core's fake server answers on
`https://api.test`.

## The screens (step 9, second part)

### The design

- **Everything a screen does lives in the package**, in the library `SmokeDetectorScreens` (depends on
  `SmokeDetectorCore`; Swift, Foundation and `Observation` only, so it builds and is tested on Linux). One **screen
  model** per screen: a `@MainActor @Observable final class` (`import Observation` and `@Observable` compile and work
  in the `swift:6.1-noble` container, checked before this was decided). It holds the screen's state as plain values,
  its actions as `async` methods that do not throw (what goes wrong is state), the checks of a form, the mapping of
  errors to words (`Problems.swift`) and where the app goes next (`Route`). No SwiftUI in it.
- **`AppModel`** is the shell and the account gate (the web's `AppShell` and `AccountGate`): it restores the session,
  loads the account, decides the `route` (loading, cannot start, offline start, login, registration, forgot password,
  onboarding, home), follows the session (a session that ends leads to the login), applies the guards to whatever a
  screen asks for (`show(_:)`), logs out (the web's `logOutHere`), and says which language the screens speak. The
  other screen models are made with it: `LoginModel(app:)`, `RegisterModel(app:)`, `ForgotPasswordModel(app:)`,
  `OnboardingModel(app:)`, `OfflineStartModel(app:accountId:)`.
- **The SwiftUI views** in `ios/App/Sources/Views` are thin: they bind fields, call actions and show state. Each view
  makes its screen model in a `@State` when it appears (a new visit starts fresh). Written, never compiled.
- **Words**: a screen model never builds a sentence. It gives a `Phrase`: a `TextKey` (a key of the string catalog)
  and its arguments (`.number` for `%lld`, which also chooses a plural form; `.text` for `%@`; `.key` for the words of
  another key in the same language, such as a product's name). What is always the same on a screen (a title, a label,
  a hint) the view takes from `TextKey` itself; what depends on what happened (a problem, a notice, a message at a
  field) comes from the model as a `Phrase`. The view looks the key up in the language of `AppModel.language`.
- **One string catalog**, `ios/App/Resources/Localizable.xcstrings` (JSON), English and German for every key, with the
  web's keys and the web's words (`web/src/i18n/en.ts`, `de.ts`) wherever the web has the same sentence. The tests
  check it (see below), so the clients cannot drift apart unnoticed.
- **What the device keeps** is behind protocols: `LastAccountStore` (the account last signed in here: its id only) and
  `AccountDeviceData` (what the app keeps per account besides the logbook; nothing yet, the dashboard will add to it).
  In the app both are `UserDefaults`.
- **Mail links are not handled by the app in this step.** The confirmation link and the reset link open the web page
  (which confirms the address, or sets the new password); afterwards the user comes back and logs in. Two lines of the
  app's own say so (`inbox.thenLogIn`, `forgot.linkOpensWeb`). Universal links and the screens behind them come later,
  with the tests of the web's "page behind the reset link" and the confirmation page.

### Where the screens of the app differ from the web

- **Addresses and the back button are `Route` values.** No "page not found" (no addresses). The guards are the
  web's: signed out only login, registration and forgot password; signed in without a plan only the onboarding; with
  a plan never those.
- **Outdated consent texts** (LEG-03): the web offers "Load the page again" (a reload brings the new texts); an app gets
  new texts only by an update, so the app says "This version of the app is out of date. Update it in the App Store to
  register." (`register.outdatedApp`, the app's own words) and shows no form.
- **The health disclaimer** (SRS LEG-04: "Disclaimer shown in onboarding") is on the iOS onboarding
  (`onboarding.disclaimer`, the app's own words, a DRAFT to be reviewed with the consent texts). The web's onboarding
  does not show one yet: a gap of the web, not changed here.
- **The logs made without a connection are sent by the account gate**: on the web the dashboard sends what waits when
  it opens; the app has no dashboard yet, so `AppModel` sends the account's logbook once when it opens the home screen
  of an account with a plan. It is never sent with another account's token (the core's `api(for:)`).
- **Logout** (`AppModel.logOut()`, the web's `logOutHere`): empties the account's logbook, forgets what the device
  keeps for it (`AccountDeviceData`), then ends the session; the session's end makes the device forget the account
  last signed in. The web also removes the push device first: the app has no notifications yet. "Log out anyway?" with
  logs waiting belongs to the dashboard (a later slice).
- **The language**: signed out and at the offline start the device's (German when German comes before English in the
  preferred languages, as the web does with the browser's); signed in the account's `locale`.
- **Nobody signed in asks the server nothing at the start**: without a refresh token in the Keychain the core answers
  "signed out" at once (the web always asks, because the browser may hold a cookie).
- **The time zone of a registration** is the device's (`TimeZone.current.identifier`, given to `AppModel`).

### The screens: the tests

One Swift test per web test, in the same order, with the same requirement id and meaning (each case of an `it.each`
is a test of its own). The fake server answers as the contract says; a request no test expects fails the test. 87
tests: 79 ported from the web, 8 new. A web address (`app.where()`) checked as a `Route` value, and a link clicked as
`AppModel.show(_:)`, count as ported: the meaning is the same.

| Web test file | Swift test file | Web tests | Ported (same meaning) | Adapted (other means) | Dropped, and why | New |
|---|---|---|---|---|---|---|
| `web/src/app/start.test.tsx` | `StartTests.swift` | 9 | 6 | 2: `document.documentElement.lang` → `AppModel.language` (German, English) | 1: "an address that does not exist says so and leads back" (no addresses) | 1: the logout empties the account's logbook and forgets what the device keeps (NFR-03) |
| `web/src/app/login.test.tsx` | `LoginTests.swift` | 15 | 11 | 2: the refresh token is asked for in the body, not as a cookie; "NFR-09: a problem that belongs to no field is where the screen reader is next" → the button is usable again and the problem is there (the focus itself is the view's: hand check) | 2: "the fields say what they are to the browser and to a screen reader", "each screen has a title of its own and takes the focus to its heading" (the view's job: hand checks) | – |
| `web/src/app/register.test.tsx` | `RegisterTests.swift` | 12 | 10 | 2: LEG-03 "offers no form but a reload" and "lead to the same reload" → "says to update the app" | – | – |
| `web/src/app/consents.test.ts` | `CatalogTests.swift` (`ConsentTextsTests`) | 4 (the `it.each` has 3 cases) | 4: the same versions and the same fingerprints as the web, of the catalog's words | – | – | 1: the fingerprint is SHA-256 (test vectors) |
| `web/src/app/password.test.tsx` | `ForgotPasswordTests.swift` | 15 | 2 (asking for the link) | – | 13: the 12 tests of "the page behind the reset link" (the app does not handle the link in this step: it opens the web page), and "NFR-09: after asking for the link, the focus is on the heading" (the view's job: hand check) | – |
| `web/src/app/onboarding.test.tsx` | `OnboardingTests.swift` | 27 (two `it.each` of 5 cases) | 23 | 4: "whatever page they asked for" → whatever `Route`; `plan_required` of the dashboard → `AppModel.planIsMissing()` (no dashboard yet); the language of the account → `AppModel.language`; "says that the number cannot be changed later" → the words of the hint in the catalog | – | 1: the onboarding shows the health disclaimer (LEG-04) |
| `web/src/app/offline-start.test.tsx` | `OfflineStartTests.swift` | 14 | 11 | 2: the browser's `online` event → `AppEvent.connectionRestored`; "in German, the language of the browser" → of the device, with the German words checked in the catalog | 1: "after the connection is back the app opens at its start" (it opened the app at `/settings`; the app has no addresses, and that the logs go out is the next test but one) | – |
| `web/src/app/account-guard.test.ts` | – (ported with the core: `AccountGuardTests.swift`) | 16 | – | – | – | – |
| – | `CatalogTests.swift` | – | – | – | – | 5: every `TextKey` is in the catalog in English and German with its placeholders and plural forms; no other key is; the words equal the web's; the app's own keys are not on the web; the disclaimer says "no medical advice" in both languages |
| **Total** | | **112** (96 without account-guard) | **67** | **12** | **17** | **8** |

All 87 pass (three of them were corrected by the test authors to answer a session the server ended with the
contract's `401 invalid_refresh_token`).

### What only a person with a Mac can check for these screens

- That the app builds with Xcode: the views, the `@Observable` models bound with `@Bindable`, the package's two
  libraries linked (`project.yml`), and the catalog compiled (`Localizable.xcstrings` was written as JSON by hand from
  the web's words: Xcode may reformat it on the first edit; its plurals `problem.rateLimited` and `offline.logged` must
  give "1 minute" / "9 minutes" and "1 Minute" / "9 Minuten"). German must be a known region of the project.
- That the view fills a `Phrase` right: `%lld` and `%@` in order, a `.key` argument looked up in the same language
  (`+1 Zigarette`), and the language of `AppModel.language`, not only the device's.
- The fields: content types (`.username` and `.password` at the login, `.emailAddress`, `.nickname` and
  `.newPassword` at the registration), secure fields for passwords, AutoFill and the iCloud Keychain's offer to save
  the password, the number pad on the onboarding, no autocorrection or capitalisation in the address.
- VoiceOver and the focus (NFR-09): every field has a label, its hint and its problem are read with it; after a
  refusal the focus is on the problem (`AccessibilityFocusState`), after a check that failed on the first field with a
  problem, after "Send the link" on the heading, after "Ask again" on the address field, after "Undo" disappears on
  the log button; a notice (`login.resent`, `inbox.resent`, `forgot.sent`, `offline.logged`, `offline.stillOffline`) is
  announced; the screen's title is read when it opens.
- Dynamic Type up to the largest sizes (the long consent text and the disclaimer scroll, nothing is cut), and the
  colours of BRAND.md in light and dark mode.
- That a button is disabled while its request is on its way (`busy`), so a second tap sends nothing.
- That the three consent toggles are off when the registration opens, and each says its own text to VoiceOver.
- The connection: `NWPathMonitor` feeding `AppModel.handle(.connectionRestored)` at the offline start; a real start in
  flight mode with an account remembered (the offline start), and without one (cannot start).
- That the links of the mails open in the browser and the user can come back and log in.

## Slice 2: the dashboard

### The catalog

`ios/App/Resources/Localizable.xcstrings` is written by `ios/tools/make_catalog.py` (until slice 2 it lived outside the
repository): `python3 ios/tools/make_catalog.py . > ios/App/Resources/Localizable.xcstrings` from the root. It takes
the keys from `TextKey`, the words from `web/src/i18n/en.ts` and `de.ts` (a `{{…}}` becomes the placeholder of the
argument at its position, a plural takes the web's `_one` and `_other`), and the app's own words from a table in the
script. The placeholders of each key are listed there as in `TextKey.argumentKinds`; `CatalogTests` checks the result.
Slice 2 added 54 keys (the dashboard, the events of a check-in, the progress, the refused logs, the logout question);
the 108 keys of slice 1 came out unchanged. Two of them are the app's own:

- `dashboard.notKept` in place of the web's `dashboard.noStorage` ("This browser does not let the app keep your logs. Is
  it in private mode?"): "This device could not keep your log, so it is not counted. Is its storage full?"
- `dashboard.streakEndedOn` in place of the web's `dashboard.streakEndedDay`, whose English names the day twice and
  whose German names it once: a catalog entry with positional `%@` cannot say both. English "%@ is not checked in yet,
  and that ended your check-in streak. Check it in while it is open, and the streak goes on.", German the web's words.
  (Only reachable when the server's today changed while the dashboard was open: the hint is about a later open day,
  and of the two earlier days only yesterday can be later than the one checked in.)

### Where the dashboard of the app differs from the web

- **The events of the app** are `DashboardModel.handle(_:)` with the core's `AppEvent` (`connectionRestored` from
  `NWPathMonitor`, `becameActive` from `scenePhase`): the web's `online` and `visibilitychange`.
- **Midnight**: the web accepts that a tab left open over midnight shows the day before (HLD §6.2 "Known limits"). The
  app calls `dayMayHaveChanged()` on `significantTimeChangeNotification` (midnight, a new zone, the clock set): the
  dashboard is asked again and shows the server's new today. The device's clock still decides nothing: "yesterday" and
  the earlier days come from the server's date string (`LocalDate`).
- **The logs of the offline start** go out when the dashboard opens (the dashboard sends the outbox once). `AppModel`
  keeps sending them when it opens `.home` too, because the tests of slice 1 rely on it; the logbook makes the two
  one run, and the count must include them whoever sent them (`DashboardNativeTests`).
- **The product logged last** is behind `LastProductStore` (per account; `UserDefaults` in the app). A logout of the
  dashboard forgets it before the session ends; the app's `AccountDeviceData` must forget the same key, so a logout of
  the onboarding does too.
- **The question "Log out anyway?"** is `logoutQuestion` (the view: an alert); dismissing it is "Stay logged in".
- **Numbers and dates**: the view formats XP, level and freezes with `NumberWords` (`12.500`), and `%lld` of a `Phrase`
  must be grouped the same way; a day by its date is `LocalDate.dayAndMonth`, English in the British order as on the
  web ("30 November").
- **Sounds and haptics** of a check-in are the view's: the model gives `celebration.events`, the known events in the
  order of the answer (BRAND.md).

### The tests

| Web test file | Swift test file | Web tests | Ported (same meaning) | Adapted (other means) | Dropped, and why | New |
|---|---|---|---|---|---|---|
| `web/src/app/dashboard.test.tsx` | `DashboardTests.swift` | 48 (two `it.each`, 5 cases each) | 38 | 10: the heading and the title → the catalog (an app has no document title); the next opening of the app → a new `AppModel` and `DashboardModel` on the same phone (four tests: the product, the log that waited, the refused log, after "Log out anyway"); `online` → `handle(.connectionRestored)` (three tests, one of them also `alertdialog` → `logoutQuestion`); `visibilitychange` → `handle(.becameActive)`; German numbers and dates → `NumberWords`, `LocalDate` and the catalog | – | – |
| `web/src/app/dashboard.audit.test.tsx` | `DashboardAuditTests.swift` | 12 (an `it.each` of 2) | 6 | 3: Escape → `closeProducts()` (the focus: hand check); the question's keyboard trap and Escape → dismissing the alert is staying; "a browser that keeps no data" → a logbook store that cannot be opened (`dashboard.notKept`) | 3: "the count is read out when it changes, as a whole" and "taking a log back leaves the focus on the big button" (the view's: hand checks); "when somebody else signed in in another tab, their token never carries this account's logs" (no tabs: on the phone only a login in the app changes whose the session is; the guard itself is tested in `AccountGuardTests`) | – |
| `web/src/app/streak-hint.test.tsx` | `StreakHintTests.swift` | 4 | 3 | 1: German → the catalog's words | – | – |
| `web/src/app/nudges.test.tsx`, "who nudged the user" | `DashboardNudgesTests.swift` | 6 (of 13: the 7 of "nudging a friend" come with the friends screen) | 5 | 1: German → the catalog's words | – | – |
| `web/src/app/social.audit.test.tsx`, "who nudged the user: what the audit found" | `DashboardNudgesTests.swift` | 2 (of 6: the 4 of the feed come with the feed) | – | 2: `visibilitychange` → `handle(.becameActive)` | – | – |
| – | `DashboardNativeTests.swift` | – | – | – | – | 5: the device's day changes (midnight); the earlier days are the server's (New Year); the offline start's logs counted when the dashboard opens; the product forgotten at logout; dates and numbers in both languages |
| **Total** | | **72** | **52** | **17** | **3** | **5** |

74 tests; all pass (before `DashboardModel`, `LocalDate` and `NumberWords` were built, all failed, most at "the
dashboard shows no count of today": `openDashboard` stops a test there). None passes by accident: a test whose point is that something is
absent (no nudge, no earlier day) first checks that the dashboard is shown and that the request was made. The fixtures
are in `Tests/SmokeDetectorScreensTests/Support/Dashboard.swift` (the web's `day()`, `progress()`, a counting
`POST /logs/sync`, `FakeLastProducts`).

### What only a person with a Mac can check for the dashboard

The SwiftUI view of the dashboard is written (`DashboardView`), never compiled and never run. What to check:

- It makes a `DashboardModel` at `.home` for `app.account` (a new one when the account changes), calls `open()` once
  and `close()` when it goes away; it feeds `scenePhase` (`.becameActive`), `NWPathMonitor` (`.connectionRestored`) and
  `significantTimeChangeNotification` (`dayMayHaveChanged()`).
- VoiceOver (NFR-09): "3 of 5" is one element, announced as a whole when it changes; after a product of "Something else"
  is chosen and after "Undo" disappears the focus is on the big "+1"; "N logs waiting to be sent", a refused log and the
  celebration are announced (not as alerts); the question "Log out anyway?" is an alert whose cancel button is "Stay
  logged in", and the focus goes back to "Log out" after it.
- The celebration: one sound and haptic per event of `celebration.events`, in order, simplified with Reduce Motion; a
  log plays only the subtle "+1 saved"; over the limit nothing negative is played (FR-LOG-06, BRAND.md).
- `%lld` grouped in the language (`12.500`), the plurals of the new keys ("1 day" / "3 days", "1 Tag" / "3 Tage",
  "1 log waiting" / "2 logs waiting"), and German dates ("30. November").
- In flight mode: a log counts at once and "1 log waiting to be sent" appears; back online it goes out by itself.
- Dynamic Type at the largest sizes (the count, the list of products, the progress), the colours of BRAND.md in light
  and dark mode.

## The second audit (fixed)

A second audit of the built code (9 December 2026) found what these tests pin down. All of them pass now; the
existing tests were not changed.

| Finding | Test file | Tests |
|---|---|---|
| A1: a login or a confirmation called off by a newer login that then fails leaves its refresh token in the Keychain (the next start signs in as it) | `SessionSecondAuditTests.swift` | `test_NFR_06_a_login_called_off_by_a_newer_login_that_then_fails_leaves_the_keychain_as_it_was`, `test_NFR_06_a_confirmation_called_off_by_…` |
| A2: a login over an owed logout counts as signed in before the note is cleared (a crash in between makes the next start log the new session out) | `SessionSecondAuditTests.swift` | `test_FR_ACC_05_a_login_over_an_owed_logout_clears_the_note_before_the_session_counts_as_signed_in` (the fake `DeviceFlags` notes the session's status at each change; the flags are called outside the session's state lock, as everywhere) |
| A4: a listener that unsubscribed is still called for a change queued before | `SessionSecondAuditTests.swift` | `test_NFR_06_a_listener_that_unsubscribed_is_not_called_for_a_change_queued_before` |
| B1: an answer of `GET /me` or `PUT /me/plan` after the session ended sets the account, remembers it and opens the home screen | `ScreensSecondAuditTests.swift` | `test_NFR_03_an_account_that_arrives_after_the_session_ended_is_dropped` (`end()` during `GET /me`), `test_NFR_03_a_plan_saved_after_logging_out_of_the_onboarding_opens_nothing` |
| B3: a password stays in memory after it is no longer needed | `ScreensSecondAuditTests.swift` | the login: emptied at success and after `invalid_credentials`, kept without a connection; the registration: emptied at "sent" and after a refusal at the field `password`, kept after a failure of the server (decided here: emptied when the user must type it again anyway) |
| C2: the logbook's file store is untested (it lived uncompiled in `ios/App`) | `LogbookStoreContractTests.swift`, `FileLogbookStoreTests.swift` | the store contract (11 checks of the protocol, run by `InMemoryLogbookStore`, where they pass, and by `FileLogbookStore`); and for the file: a restart, the sequence after `clear()` and a restart, a failed write, a file that cannot be decoded or read is moved aside (`.corrupt`, kept, reported once) and the store starts empty, two such files are both kept, a file of an older build (no `kept`, no `version`) still opens, the file says its `version`, a `Logbook` over the file sends after a restart |

`FileLogbookStore` is built in the core (`Sources/SmokeDetectorCore/FileLogbookStore.swift`, its rules in the comment
at the top); the copy in `ios/App/Sources/Storage/` is deleted and the app uses the package's (`LogbookFiles` in the
app gives it its directory and reports a corrupt file). `LogbookTests` itself was not factored: it tests
`Logbook` over the in-memory store as before, and the contract checks the file store at the protocol, where `Logbook`
meets it.

Not covered by tests (Apple-only code in `ios/App`, written, never compiled or run): the install marker does nothing
before the first unlock; VoiceOver focus and announcements in the views; "Done" above the number pad; "Log out"
disabled while the plan is saved; `.task` loads that do not reset a form; the privacy manifest. ("Done" is the
catalog's `common.done` since slice 4.)

## Slice 3: friends, duels, leagues

`FriendsModel`, `DuelsModel` and `LeaguesModel` and what they need are built; their 132 tests (125 ported or adapted
from the web's 127, 7 new) pass, and so do the 353 before them. The SwiftUI views (`MainTabs`, `FriendsView`,
`DuelsView`, `LeaguesView`) are written and never compiled.

**Privacy is built into the models, not the views**: a model turns each answer into what its screen shows at once and
keeps nothing else of another user. The friends screen keeps no time of anything, no longest streak and not when a
friendship began; a running duel keeps of the friend only the counted days; a running league keeps of a friend neither
a rank nor a percentage, also when the server sent one. The tests check it by reflection (`held(by:)`).

### What is declared, and where

- New files in `Sources/SmokeDetectorScreens/`: `SocialContract.swift` (the shapes of the contract: `Friend`,
  `FriendOverview`, `Invite`, `Duel`, `DuelDetail`, `League`, `XpLeague`, the request bodies, `BadgeKey`,
  `HealthMilestoneKey`, `DuelPeriod`, `Standing`, `DuelDayLevel`, `LeagueType`), `FriendsModel.swift` (with `FriendCard`,
  `PersonRow`, `FriendsQuestion`, `QuestionWords`, `HeldInvite`, `InviteCode`), `DuelsModel.swift` (with `DuelRow`,
  `DuelDaysTable`), `LeaguesModel.swift` (with `LeagueKind`, `StandingRow`, `LeaguePeriod`, `OrdinalWords`),
  `PeriodDates.swift` (`LocalDate.dayMonthAndYear`, `periodEnds`, `dayAndMonth(at:timeZone:language:)`). What each must
  do is written in the doc comment of its model.
- In existing files, each in one block marked "slice 3" at the end of the type: `Route` (the cases `.friends`, `.duels`,
  `.leagues`, `.more`, `Route.mainMenu`, `menuEntry`, `menuLabel`), `AppModel` (the invite link: `heldInvite`,
  `openLink(_:)`, `takeInvite()`, `loginNotice`), `TextKey` (the new keys, `slice3ArgumentKinds`, `slice3Plurals`,
  `slice3AppOnly`, `percentKeysOfTheWeb`). Outside the blocks, three lines of `TextKey` read them: `argumentKinds`
  (`default:`), `isPlural`, `appOnly`.
- `AppModel.show(_:)` opens the four new routes for somebody with a plan; the app's `RootView` shows `MainTabs` for
  every route of the main menu.
- Invite links: `InviteCode.code(ofLink:)` takes `https://<any host>/invite#<code>` and the app's own scheme
  `smokedetector://invite#<code>` (declared in `project.yml`, `CFBundleURLTypes`). The app hands both to
  `AppModel.openLink(_:)` (`onOpenURL`, `onContinueUserActivity`).
- The fixtures are in `Tests/SmokeDetectorScreensTests/Support/Social.swift` (the web's `friend()`, `duel()`,
  `running()`, `entry()`, `RUNNING`, `FINAL`, `givenFriends()`, `givenDuels()`, `givenLeagues()`, and `held(by:)`).

### The catalog

`make_catalog.py` writes 214 new keys (376 in all; the 162 of slices 1 and 2 came out unchanged): `friends.*`,
`duels.*`, `leagues.*`, `nav.today`/`friends`/`duels`/`leagues`/`more`, `social.limit`, `login.invite`,
`badges.name.*`, `milestones.time.*`. Left out on purpose: `friends.copy`, `friends.copied`, `friends.inviteLink`,
`friends.inviteLinkHint` (the browser's clipboard), `nav.label` (a tab bar has no name), `leagues.ordinal*` (see
`OrdinalWords`). The app's own keys:

- `friends.share` ("Share the link" / "Link teilen"): the button of the share sheet, in place of "Copy the link".
- **The six sentences with a percentage** (`duels.youLess`, `youMore`, `theyLess`, `theyMore`, `leagues.less`,
  `leagues.more` on the web) are `duels.percentYouLess`, … , `leagues.percentLess`, `leagues.percentMore`: the web's
  words with the percent sign escaped (`40 %% less`). A catalog entry is a format string, in which a bare `%` starts a
  placeholder (`% l` would be read as one, and `String(format:)` would garble the sentence); the existing catalog test
  compares the words with the web's unescaped, so these needed keys of their own. The generator derives them from the
  web's words (`percent_keys`), and `SocialWordsTests` checks that they are exactly the web's with `%%`, and that no
  other word of the catalog has a bare `%`.
- A rank of an award ("2nd", "2.") is text from `OrdinalWords` (like `NumberWords`), because a `Phrase` cannot hold a
  phrase as an argument; the web's `leagues.ordinal*` keys are not in the catalog.

### Where these screens of the app differ from the web

- **The main menu** is a tab bar of `Route.mainMenu` (Today = `.home`, Friends, Duels, Leagues, More); the selected tab
  is `route.menuEntry`. "More" leads to the feed, the progress and the settings, which come with later slices.
- **The invite link** (`https://<app>/invite#<code>`) opens the app; the app target hands it to
  `AppModel.openLink(_:)` (`onOpenURL`, the `NSUserActivity` of a universal link): that part is the app's and a hand
  check. From there as on the web: the code is held in memory, never stored; signed in, the app goes to `.friends` and
  the friends screen sends it once (`takeInvite()`); signed out, the login says why (`loginNotice`) and after the login
  the app goes to `.friends`; a code that could not be sent is put into the field. A code can also be typed or pasted
  (`FriendsModel.code`). The web replaces the address so that a reload or the back button sends nothing again; in the
  app the invite is taken once and another visit of the screen sends nothing.
- **Sharing the own code**: the model gives `invite.url` (the link the server built); the share sheet is the view's.
  There is no "copy by hand" (a browser that refuses the clipboard).
- **Questions** (remove, block, a new code) are `question`/`questionWords` (the view: an alert whose cancel button is
  the safe answer, `keep()`; dismissing it is the same). One action at a time for the whole screen is `isBusy`: while
  one is on its way every other action does nothing.
- **What a model holds**: a value the screen must not show is not kept at all, so no view can show it by mistake. The
  tests look at everything a model holds by reflection (`held(by:)`): of a friend no time of anything, not the longest
  streaks, not when the friendship began (`FriendsSeenTests`); of a friend in a running duel no percentage, no
  smoke-free days, no check-ins (`DuelsTests`); of a friend in a running league no rank and no percentage, even when
  the server sent them (`LeaguesAuditTests`).
- **Dates**: a duel's "answer until" is the day of `expiresAt` in the account's time zone (`Me.timeZone`), not the
  device's; the dates of a period are plain dates, never through the device's clock or zone.

### The tests

| Web test file | Swift test file | Web tests | Ported (same meaning) | Adapted (other means) | Dropped, and why | New |
|---|---|---|---|---|---|---|
| `web/src/app/friends.test.tsx` | `FriendsTests.swift` | 34 (two `it.each`, 5 and 4 cases) | 27 | 6: the main menu → `Route.mainMenu`, `menuEntry`, `show(_:)` (the document's title → the catalog); "copies the link" → `invite.url` for the share sheet; the three tests of the invite link → `AppModel.openLink(_:)`; "the address no longer holds the code, the back button asks nobody again" → the invite is taken once, another visit sends nothing | 1: "a browser that does not let the app copy shows the link to copy by hand" (no clipboard that refuses: the share sheet) | – |
| `web/src/app/friends.audit.test.tsx` | `FriendsAuditTests.swift` | 6 | 3 | 2: the code of an invite link that was not sent → `openLink`; "after a new code the focus is on its button" → nothing is busy any more (the focus: hand check) | 1: "a question holds the keyboard … the page behind cannot be used" (`inert`, Tab, Escape: on iOS the question is a system alert, modal by itself; dismissing it is `keep()`) | – |
| `web/src/app/friends.seen.test.tsx` | `FriendsSeenTests.swift` | 12 | 11 | 1: "never when a badge was earned" (no `<time>`) → the model holds no time of anything | – | 1: the model holds nothing of a friend the card does not show (longest streaks, start of the friendship); every badge and milestone has its words |
| `web/src/app/nudges.test.tsx`, "nudging a friend" | `FriendsNudgeTests.swift` | 7 | 7 | – | – | – |
| `web/src/app/duels.test.tsx` | `DuelsTests.swift` | 31 (four `it.each`: 3, 2, 3, 6 cases) | 27 | 4: the main menu → `Route`; "the way to the friends" → `app.show(.friends)`; the table of the days → `days[duelId]` (headers, `aria-expanded`, the focus: hand checks); German "what is written on a button is part of its name" → the catalog's words of the button and its name | – | 1: the model holds no percentage, smoke-free days or check-ins of the friend in a running duel |
| `web/src/app/leagues.test.tsx` | `LeaguesTests.swift` | 24 (three `it.each`: 6, 3, 4 cases) | 23 | 1: the main menu and `aria-pressed` → `Route`, `kinds`, `kind` | – | – |
| `web/src/app/leagues.audit.test.tsx` | `LeaguesAuditTests.swift` | 13 (an `it.each` of 2) | 10 | 3: the two tests of the live region → one property `announcement` (nothing while on its way, then the dates or "no league"); "Add friends" → `app.show(.friends)` | – | 1: the model holds no rank or percentage of a friend in a running league |
| – | `SocialWordsTests.swift` | – | – | – | – | 4: the percent sentences are the web's words with `%%` (passes: it checks the catalog); ordinals; the dates of a period and of a moment; the key of the period before |
| **Total** | | **127** | **108** | **17** | **2** | **7** |

132 tests. The web tests' "button is enabled/disabled" is `isBusy` and the card's `nudgeNote`; an alert is `message`,
a status is `status`; each test that checks that something is absent first checks that the screen is shown (the
helpers `openFriends`, `openDuels`, `openLeagues` stop a test whose screen shows nothing).

### What only a person with a Mac can check for these screens

- The tab bar of `Route.mainMenu` with its words (`nav.*`), the selected tab (`menuEntry`), and that a tab keeps its
  screen's model while it is shown (a new model per visit, as on the web).
- The invite link: an associated domain and the `apple-app-site-association` file of the server for `/invite`, a
  universal link opened from Messages or Mail (signed in, signed out, without a plan), and `onOpenURL` /
  `NSUserActivity.webpageURL` handed to `AppModel.openLink(_:)` with its fragment. A link opened while the app runs.
- The share sheet with `invite.url` ("Share the link"), and that the code is selectable.
- The field "Invite code of a friend": no autocorrection, capitals (`.textInputAutocapitalization(.characters)`), no
  AutoFill; after a refused code the focus on the field.
- The questions as alerts whose cancel button is the safe answer; the focus back on the button that asked.
- VoiceOver (NFR-09): the buttons named with the person ("Accept Carol", "Nudge Bob", "Accept the duel with Bob"), the
  verb alone on the button; after a change whose button is gone the focus on the heading ("Your friends", "New duel");
  after a nudge on its sentence; `status` announced; the leagues' `announcement` read out when it changes; the own row
  marked; the toggles with their selected state; the table of a duel's days with its headers.
- `%lld` grouped in the language (`1,250 XP`, `1.250 XP`); the percent sentences shown with one `%` ("40 % less", the
  `%%` of the catalog through `String(format:)`), a percentage and its sign on one line (the duels' words have a
  no-break space, the leagues' do not: the web keeps them together with a span); the plurals whose number is not the
  first argument (`duels.counted`: "Bob: 1 day counted", "Bob: 3 days counted"): if Xcode does not choose the form by
  the `%lld`, the entry needs a substitution.
- Dynamic Type at the largest sizes (the cards, the chips of badges and milestones, the standings), the colours of
  BRAND.md in light and dark mode.

## Slice 4: the feed, the progress, the settings, "More", notifications; and the audits

Built, and its tests pass (when they were merged, 366 passed and 317 failed; the merged state did not compile
until `FriendsModel` knew the new question `.sendInvite`). The views of slice 4 (`FeedView`, `ProgressScreenView`,
`SettingsView`, `MainTabs` with "More" and its pages) and push (`Push/SystemPush.swift`) are written and never compiled.
`common.done` is in the catalog now ("Done"/"Fertig"), and `NumberPadDone` uses it.

How the app side meets what the audits left to it (no tests can see it):

- **Alerts**: an alert's binding setter does nothing; each button says what happens, and the acting button takes the
  question synchronously (`FriendsModel.confirm(_:)`), so the dismissal cannot clear it before the button's task runs
  (friends, the dashboard's and "More"'s logout question).
- **A link delivered twice** (`onOpenURL` and `onContinueUserActivity`): `AppModel.openLink` makes it one question and
  one request (I4, tested in the model).
- **Statuses are shown as text** (friends, duels: a line at the bottom; the settings' parts: under their button), and
  announced.
- **Numbers in sentences** are grouped in the app's language (`Words`: "1,250 XP", "1.250 XP"; plural keys through
  `LocalizedStringResource` with the locale).
- **`LogbookFiles`** logs `StorageReport.logLine` only, never a file name or an id.
- **The privacy manifest** declares `UserDefaults` (CA92.1) only: no file-timestamp API is used.
- **`ITSAppUsesNonExemptEncryption`** is `false` (only the system's TLS and Keychain).
- **Known regions**: XcodeGen offers no setting for them that I could rely on; the checklist says how to check and add
  German.
- **Push** needs the `aps-environment` entitlement, which only the paid Apple Developer Program can sign (the owner's
  issue): it is noted, commented out, in `project.yml`. Without it the app runs, and the settings say that this device
  could not get notifications.
- **The export** goes to the share sheet from memory (`ShareLink` with a `Transferable` of the data). `ShareLink` says
  nothing when the sheet closes, so the document stays in memory until the settings page goes away (`onDisappear`
  calls `handedOver()`), not only until the sheet closes.

### What is declared, and where

- New files in `Sources/SmokeDetectorScreens/`: `FeedModel.swift` (`FeedModel`, `FeedCard`, `ReactionLine`,
  `FeedWork`), `ProgressModel.swift` (`ProgressModel`, `BadgeCard`, `MilestoneCard`, `BadgeKey.aboutKey`,
  `HealthMilestoneKey.nameKey|afterKey|summaryKey`, `LocalDate.dateAndTime(at:…)`, `dayMonthAndYear(at:…)`),
  `SettingsModel.swift` (`SettingsModel` with seven parts: `ProfileSettingsModel`, `PlanSettingsModel`,
  `PrivacySettingsModel`, `NotificationSettingsModel`, `DeviceNotificationsModel`, `DataExportModel` with `ExportFile`,
  `DeleteAccountModel`), `MoreModel.swift` (`MoreModel.entries`, `MoreEntry`), `DeviceParts.swift` (`ShownBadgesStore`,
  `StorageReporter`, the push protocols `PushPermission`, `PushRegistration`, `DeviceIdentity`, `PushOwnerStore`,
  `PushSetup`, `PushTarget`, `LoginWord`), `Slice4Contract.swift` (the shapes of `/feed`, `/feed/reactions`,
  `/me/badges`, `/me/health-milestones`, `/me/settings`, `/me/notification-settings`, `PATCH /me`, `PUT /me/plan`
  after the onboarding, `/me/export`, `DELETE /me`, `/devices`, `/devices/remove`), `FriendsInvite.swift`
  (`FriendsModel.inviteArrived()`, the rules I1 to I4). In the core: `StorageReport.swift`.
- Additions in existing files, each in a block marked "slice 4": `TextKey` (the keys, `slice4ArgumentKinds`,
  `slice4Plurals`, `slice4AppOnly`), `Route` (`.feed`, `.progress`, `.settings`, `parent`), `AppModel` (`push`,
  `storageReporter`, `loginWord`, `takeLoginWord()`, `openNotification(type:)`, and what changes in `start()`,
  `show(_:)` and `logOut()`), `DashboardModel` (`storageNotice`, `dismissStorageNotice()`, what B1 to B10 change),
  `CurrentPlan` (`lastSessionBefore`, `pendingFrom`, optional), `FriendsQuestion` (`.sendInvite(code:)`), the core's
  `LogbookStore` (`erase()`, `takeLossNotice()`), `InMemoryLogbookStore`, `FileLogbookStore`
  (`erase()`, `erase(userId:directory:)`, `takeLossNotice()`) and `Logbook` (`erase()`, `takeLossNotice()`), and
  `ios/tools/make_catalog.py`.
- **Existing lines changed** (everything else is added): in `Phrase.swift` three lines read the slice-4 tables
  (`argumentKinds`'s `default:`, `isPlural`, `appOnly`). Tests: `FileLogbookStoreTests.test_NFR_03_a_file_that_cannot_be_read_is_moved_aside_too`
  became `…_is_left_alone_and_opening_the_store_fails` (A3 changes the rule); `FriendsTests`
  `…the_invite_link_asks_its_owner_as_soon_as_it_is_opened…` (renamed `…once_the_user_confirmed_it…`),
  `…the_invite_link_of_somebody_who_is_signed_out…and_then_asks` (renamed `…and_then_asks_once_confirmed`),
  `…the_invite_is_taken_once…` and `FriendsAuditTests…the_code_of_an_invite_link_that_could_not_be_sent…` now expect
  the question `.sendInvite` and send on `confirm()` (I3).
- Done for the app: `AppModel.show(_:)` opens `.more`, `.feed`, `.progress`, `.settings`; `menuEntry` of the three pages
  is `.more`; `RootView`/`MainTabs` show them; the app implements the protocols of `DeviceParts.swift`, sets
  `app.push` and `app.storageReporter` once at its start; `AccountDeviceData` forgets the badges shown; `LogbookFiles`
  logs `StorageReport.logLine`.

### The catalog

`make_catalog.py` writes 187 new keys (563 in all; the 376 of slices 1 to 3 came out unchanged): `feed.*`,
`badges.about.*`, `milestones.name|after|summary.*`, `progressScreen.*`, `settings.*`, `more.*`,
`nav.feed|progress|settings`. The app's own (`slice4AppOnly`): `common.done` ("Done"/"Fertig", the audit's missing
key), `dashboard.logsLost` (A5), `friends.linkQuestion`, `friends.linkQuestionText`, `friends.linkKeep` (I3),
`settings.device.*` (push on the device; the web's `settings.push.*` speak of a browser, of which only `about`, `notOn`
and `notOff` are kept), `settings.data.ready` (the share sheet, not a download), `settings.delete.noAnswerApp` (the
web's says "Load the page again"), and **`settings.plan.*`**: the web's words of the branch `dev/web-leftovers`, which
this branch's web does not have yet. When that branch is merged, `CatalogTests.test_FR_I18N_01_the_apps_own_keys_are_not_on_the_web`
fails for them: take them off `slice4AppOnly` and out of the generator's table. Left out: `feed.yourReaction` (a
sentence inside a sentence: the view names the group of an entry's buttons with its sentence), the browser's push
words, `settings.data.downloaded`, `settings.delete.noAnswer`.

### The tests, ported from the web

| Web test file | Swift test file | Web tests | Ported | Adapted (other means) | Dropped, and why | New |
|---|---|---|---|---|---|---|
| `feed.test.tsx` | `FeedTests.swift` | 21 | 17 | 4: the menu and "More" → `Route`, `MoreModel`; "no `<time>`" → the model holds no time (reflection, with sentinels); German → the catalog; the focus after a reaction → nothing busy (focus: hand check) | – | – |
| `social.audit.test.tsx`, the feed | `FeedTests.swift` (`FeedAuditTests`) | 4 | 3 | 1: "the group says which entry" → each card carries its sentence with its buttons (the group's name: view) | – | – |
| `progress.test.tsx` | `ProgressTests.swift` | 26 | 21 | 5: a visit → a new model over the same `ShownBadgesStore`, "left the screen" → `close()`; NFR-09 "Try again keeps the focus" → the problem is said again and "Try again" stays; the disclaimer's place → the words say nothing of "your" body (order: view); logout → `AccountDeviceData` forgets the badges shown | – | – |
| `settings.test.tsx` | `SettingsTests.swift` | 27 | 21 | 6: `document.lang` and the menu → `AppModel.language` and the catalog; the browser's zones → `zones`, the device's zone → `AppModel.timeZone`; the export's link and object URL → `data.export` for the share sheet (`settings.data.ready`) | – | – |
| `settings.audit.test.tsx` | `SettingsTests.swift` (`SettingsAuditTests`, `LogoutAuditTests`) | 7 | 4 | 3: the switch's description → its hint's words (VoiceOver: view); "nothing in localStorage or the console" → nothing in the fakes of `UserDefaults`, no file of it under the temporary directory, nothing held after `handedOver()`; the logout's keys → one store like `UserDefaults` (`LogoutAuditTests` passes today: a guard) | – | – |
| `plan-change.test.tsx` (`dev/web-leftovers`) | `PlanSettingsTests.swift` | 15 | 14 | 1: "away and back" → a new `SettingsModel` from the account the app holds | – | – |
| `delete-account.test.tsx` | `DeleteAccountTests.swift` | 18 (two `it.each`: 2, 3) | 13 | 3: localStorage and IndexedDB → `AccountDeviceData` and the logbook's `erase()`; "Load the page again" → `noAnswerApp`; "a logbook another tab holds open" → the dashboard's logbook with a log waiting is erased | 2: "somebody else signed in in another tab meanwhile" (no tabs), "the word comes into a region that was there before" (the view announces `loginWord`: hand check) | – |
| `more.test.tsx` | `MoreTests.swift` | 11 (an `it.each` of 5) | 9 | (links, `aria-current`, the back button → `Route.mainMenu`, `MoreModel`, `menuEntry`, `parent`) | 2: "an address with a slash at its end" (`/feed/`, `/more/`: no addresses) | – |
| `web-push.test.tsx` | `NotificationsTests.swift` | 17 | 15 | 1: "a browser that cannot do it" → "when the system gives no device token, nothing is registered and it says so"; all: the browser's parts → `PushPermission`, `PushRegistration`, `DeviceIdentity`, `PushOwnerStore`, `platform: "ios"` with the APNs token | 1: "a server without a key" (APNs needs no key of the server; "opening asks nothing" covers the native counterpart) | 2: a tapped notification's route by its type alone (`PushTarget`), and through the guards (`openNotification(type:)`) |
| – | `Slice4WordsTests.swift` | – | – | – | – | 3: `common.done` in both languages (passes: the key is in the catalog), every key of a badge, milestone, reaction, choice, a moment in the account's zone |
| **Total** | | **146** | **117** | **24** | **5** | **5** |

The 141 Swift tests of the ports and 5 new fail until built, but these guards: `MoreTests.test_nobody_who_is_signed_out_sees_more`,
`NotificationsTests…logging_out_on_a_device_without_notifications…`, `Slice4WordsTests…done…`, `LogoutAuditTests`.

### The audits: finding → test

| Finding | Test file | Tests (state when merged; all pass now) |
|---|---|---|
| B1: earlier days asked again at the next reload; dropped at once when the server's date changes; only today−1 and today−2 | `DashboardThirdAuditTests.swift` | 4 (fail) |
| B2: an older dashboard answer never replaces newer progress | `DashboardThirdAuditTests.swift` | 1 (fail) |
| B3: a closed dashboard sends nothing, also not the reload after a failed check-in | `DashboardThirdAuditTests.swift` | 1 (fail) |
| B5: the celebration is gone once the date changed | `DashboardThirdAuditTests.swift` | 1 (fail) |
| B7: a failed undo can be tried again | `DashboardThirdAuditTests.swift` | 1 (fail) |
| B8 (Android audit): the first sync never takes another day for today | `DashboardThirdAuditTests.swift` | 1 (fail: the iOS model takes `outcome.days.last` before the dashboard answered) |
| B9 (Android audit): a sync cut off after its first batch, then a reload, counts no log twice | `DashboardThirdAuditTests.swift` | 1 (fail: 404 shown for 204) |
| B10 (Android audit): over a new day "Undo" is gone and the old day's optimistic logs are not counted | `DashboardThirdAuditTests.swift` | 1 (fail) |
| A1: a login called off over a token and an owed logout restores both | `SessionThirdAuditTests.swift` | 2 (pass: the code already does it; they pin it) |
| A3: an unreadable file is left alone and opening fails; only an undecodable one is moved aside | `FileLogbookStoreTests.swift` (changed test), `LogbookStorageAuditTests.swift` | 2 (fail) |
| A4: `erase()` deletes the file, files moved aside, leftover `<file>.tmp-*`; logout and deletion call it; a failure is reported and stops nothing | `LogbookStorageAuditTests.swift`, `LogoutErasureTests.swift`, `DeleteAccountTests.swift` | 3 + 2 contract + 2 `Logbook` + 4 + 2 (fail) |
| A5: lost logs said once (`dashboard.logsLost`); no file name or id in a log line | `LogbookStorageAuditTests.swift`, `DashboardThirdAuditTests.swift` | 3 + 1 (fail) |
| A6: settled ids pruned from `known`; `remove`/`correct` of such an id still right | `LogbookStorageAuditTests.swift` | the file's `known` empty after settling (fail); 7 guards that pass (remove after settling, a correction of a settled id, an id settled while a newer entry waits; for both stores) |
| `common.done` missing | `Slice4WordsTests.swift` | 1 (pass: added through the generator) |
| I1: an invite dropped when the session ends or changes owner | `InviteLinkAuditTests.swift` | 4 (fail) |
| I2: a link on the shown friends screen is answered then (`inviteArrived()`, the view calls it on a change of `heldInvite`) | `InviteLinkAuditTests.swift` | 1 (fail) |
| I3: a request from a link only after the user confirms; a typed code is not asked | `InviteLinkAuditTests.swift` + the four changed slice-3 tests | 3 (fail) |
| I4: a link delivered twice: one question, one request | `InviteLinkAuditTests.swift` | 1 (fail) |
| I5: statuses stay shown until the next action (friends, duels) | `InviteLinkAuditTests.swift` | 2 (fail) |
| I6: reflection with sentinels (request/block times after accept and block, a duel's times after its days, rank 41 of a running league, the app holds the invite's code only) | `InviteLinkAuditTests.swift` | 4 (fail) |

### Where the app differs from the web (decided here)

- **"More" and its pages** are routes; their back button leads to `.more` (`Route.parent`), the tab bar marks "More".
- **The export** is handed to the share sheet from memory (`ShareLink` with a `Transferable` of the data and the name
  `smoke-detector-data.json`), never written to Documents, Caches or tmp where a backup or another app could read it;
  `handedOver()` drops it when the settings page goes away (the share sheet does not say when it closes). Where it
  goes is the user's choice.
- **Deleting the account**: as on the web (`Session.end()` only while the session is still this account's, no logout
  sent, none owed), and the device ERASES the account's logbook (A4), forgets its keys and its push registration; the
  word for the login is `AppModel.loginWord` in the account's language, taken once. Without an answer:
  `settings.delete.noAnswerApp`.
- **Push**: the system's permission is asked on the button only; the APNs token is registered with
  `POST /devices {deviceId, platform: "ios", token}`; the owner is remembered right before; nobody inherits a
  registration (another account's or nobody's is ended at the start, also for an account without a plan, and at the
  settings, without a request); a logout removes the device first and unregisters; a registration or a "Turn on" still
  on its way sends nothing and writes no owner after a logout, a deletion or a session that ended (the push epoch),
  but a `POST /devices` already sent cannot be called back (HLD §6.5 "Known limits"). A session that ends by itself
  ends the registration and keeps the logbook. The settings say "on" only when this run's registration succeeded;
  otherwise "off" with `settings.device.notRegistered` (the web keeps "on" there and says so: the app does not claim
  what it cannot show). A tapped notification leads by its type alone (`PushTarget`): the function never sees an id;
  one tapped while the account is not known yet is opened once it is.
- **A friend request from a link is asked first** (I3; decided for the native apps: any app or page can open the
  app's link). A typed code is not.
- **Settings across a language change**: the view keeps the `SettingsModel` when `app.language` changes (a choice not
  saved yet in one part stays).
- **The plan in the settings** follows the web's branch `dev/web-leftovers`, not yet on this branch's web.

### What only a person with a Mac can check for these screens

- The pages behind "More" with their back button; the tab bar marks "More" on them.
- The feed: the group of an entry's three toggle buttons named with its sentence for VoiceOver, the emoji hidden from
  it, the selected state, `earned` announced, the focus back on the tapped button after a reaction.
- The progress: the celebration announced ("New badge", no sound), the disclaimer and the lead BEFORE the milestones,
  the sources at the end, "Try again" keeping the focus.
- The settings: the deletion's secure password field with NO content type (it confirms a password, so the system must
  not offer to save one: `.password` beside the account's e-mail could make iOS ask "Save password?"), the
  toggle's hint read with it, the focus on a refused field, the 96 times in a picker, `useDeviceZone` with the device's
  `TimeZone.current`, the language switching the app at once without losing an unsaved choice of another part.
- The share sheet with the export from memory (no file left in the app's container afterwards: check with Xcode's
  container download), and that cancelling it keeps nothing.
- Push: `UNUserNotificationCenter.requestAuthorization` only on the button; `registerForRemoteNotifications` and the
  delegate's token; "Notifications" in the Settings app; a real push from the server opening the screen of its type
  (`openNotification(type:)` from `userNotificationCenter(_:didReceive:)`); the logout unregistering; a second account on
  the same phone getting nothing of the first.
- The word after an account deletion announced on the login, in the account's language.
- `NumberPadDone` showing "Done"/"Fertig" from the catalog (`common.done`).
- `LogbookFiles` logging `StorageReport.logLine` and the dashboard's `dashboard.logsLost` after a corrupt file.

## The final audit (fixed)

The tests are in `FinalAuditTests.swift`; two older tests were changed with it (`LogoutErasureTests`, G1; the first-sync
test of `DashboardThirdAuditTests`, G7c). When they were merged 18 failed; now all pass.

| Finding | What the app does now |
| --- | --- |
| G1 | A logbook that cannot be opened (a file that cannot be read) is deleted all the same at a logout and after a deletion, without opening it (`AppModel.eraseLogbookFiles`, in the app `LogbookFiles.erase`); `.eraseFailed` is reported only when the files really stay. |
| G2 | A session that ends by itself (a refused renewal) ends the device's registration and forgets the owner, without a request (the token is gone); the logbook is kept for the next sign-in. |
| G3 | A "Turn on" on its way checks the push epoch after every wait: after a logout it sends nothing, writes no owner, and does not end the next account's registration. Turning on gives up after `PushSetup.timeLimit` (30 s) with `settings.push.notOn`; the settings page waits no longer for a registration either. |
| G4 | At the start a registration of another account or of nobody is ended also for an account without a plan; the account's own one whose permission was taken back is ended and the device removed (`POST /devices/remove`). |
| G5 | The settings say "on" only when this run's registration (the start's, shared, or one made by the page) succeeded; otherwise "off" with `settings.device.notRegistered`. |
| G6 | A tap while the account is not known yet is held and opened once it is loaded; dropped when the start leads to the login; nothing at the offline start. |
| G7 | After a sync that did not end cleanly, the next dashboard answer gives the count and only what is still in the outbox is counted on top (`LogbookStore.pendingIds()`): it does not depend on the order of the outbox. |
| G8 | A held invite is asked as soon as an open question is answered or an action ends. `keep()` no longer frees the link: until the friends screen is opened again the same link asks nothing, so the alert's sequence (the binding clears, the link comes again, the button confirms) is one question and one request. |
| G9 | After a deletion the password field is empty and the registration ended without a request (already so; now tested). |

## A Mac's first build: the checklist

For the owner, in this order. Nothing under `ios/App` was ever compiled or run; expect a handful of compile errors in
the views, none in the package. The accessibility code is written but was never run: check it with VoiceOver, not by
reading it.

**1. The package on a Mac.** `cd ios/SmokeDetectorCore && swift test`: expect all of them to pass. Then open `Package.swift`
in Xcode, pick an iOS simulator, ⌘U (the file store's permission tests may be skipped there).

**2. Generate the project.** `brew install xcodegen && cd ios/App && xcodegen generate && open SmokeDetector.xcodeproj`.
Check in the project's Info tab that German is a localization next to English (add it if not: it is in the catalog);
that `PrivacyInfo.xcprivacy` is in Copy Bundle Resources; that the generated `Info.plist` has `APIBaseURL`,
`CFBundleURLTypes` (`smokedetector`) and `ITSAppUsesNonExemptEncryption` = NO.

**3. Build (Debug, a simulator). The compiler errors to expect**, fixed in the app, not in the package:
- `Words`: the `LocalizedStringResource(_:defaultValue:locale:)` lines (a `StaticString` key, the interpolated default
  value giving the arguments), `String(localized:)`, the `[any CVarArg]` of the fallback.
- `Binding(get:set:)` closures touching `@MainActor` models (settings toggles and pickers, `RegisterView`, alerts).
- `@AccessibilityFocusState` with optional enums, `.accessibilityFocused(_:equals:)`, `AccessibilityNotification`.
- `.alert(_:isPresented:presenting:actions:message:)` (`FriendsView`), `ToolbarContent` of `NumberPadDone` with an
  `@Environment` inside, `ToolbarItem(placement: .topBarLeading)` in `MainTabs`.
- `ShareLink(item:preview:)` with the `Transferable` `ExportItem` and `.suggestedFileName`.
- `Push/SystemPush.swift`: `@UIApplicationDelegateAdaptor`; the `nonisolated` async `UNUserNotificationCenterDelegate`
  methods of a main-actor `AppDelegate` under Swift 6 (`@preconcurrency import UserNotifications`; `MainActor.run`
  capturing `self`); `PushTokenBroker`'s continuation stored inside `NSLock.withLock`, the `Task { @MainActor in }`
  and the `Task.sleep(for:)` of the time limit; `SystemPushRegistration.timeLimit`.
- `SettingsView`: the `FocusState<Bool>.Binding` handed to `PlanSection` (`.focused(targetFocused)`), the `.toolbar` on
  the `Form`; `AsyncButton`'s `Button(role:action:label:)`.
- `SmokeDetectorApp`: `.task { @MainActor in … }`; `model.eraseLogbookFiles` (a `@Sendable` throwing closure).
- `FeedView`: `.onChange(of:)` of an optional `Phrase` and of `[Phrase]` (both `Equatable`).
- The logout alerts of `MainTabs` (More) and `DashboardView`: the `guard` in the destructive button's action.
- `ConnectionWatch` (`NWPathMonitor`, `OSAllocatedUnfairLock`), `.onReceive` of `NotificationCenter` publishers,
  `UIApplication.significantTimeChangeNotification`.
- `InstallMarker` (`UIApplication.shared.isProtectedDataAvailable` on the main actor), `KeychainTokenStore`
  (`[String: Any]` to `CFDictionary`), `Logger` interpolation with `privacy:`.
- Xcode may add or mark keys of the generated catalog when it builds (`SWIFT_EMIT_LOC_STRINGS`): do not keep such
  changes; the catalog comes from `ios/tools/make_catalog.py`.

**4. A server.** Run the backend on the Mac at `http://localhost:8080/api/v1` for a Debug build (see "The server
address"). For a device or a Release build set `SMOKE_DETECTOR_API_BASE_URL` to the https address.

**5. Per screen, on a simulator and a device** (the details of each are in "What only a person with a Mac can check"
of slices 1 to 4 above):
- **Start and install marker**: log in, delete the app, reinstall: signed out, no refresh sent. Log in, go offline,
  log out, delete and reinstall: the same. **Early launch**: log in, restart the phone, do not unlock, wait (or trigger
  a background launch), unlock and open: still signed in, no logout sent.
- **Login, registration, forgot password**: the three toggles off; content types and AutoFill; German when the device
  prefers German; after deleting an account the login says so once, in the account's language.
- **Onboarding**: the number pad with **"Done"/"Fertig"** above it; "Log out" greyed while saving.
- **Dashboard**: log, "Something else", undo, the count announced as a whole, check in (sounds and haptics are TODO),
  log out with a log waiting in flight mode ("Log out anyway?", cancel = "Stay logged in"); a new day (change the
  time zone): yesterday's celebration and Undo are gone.
- **Plural forms**: "1 minute"/"9 minutes", "1 Minute"/"9 Minuten"; "1 log waiting"/"2 logs waiting"; "1 day"/"3 days";
  "Bob: 1 day counted"/"3 days counted"; the delete's and export's waits ("in 1 minute"/"in 30 minutes"); numbers
  "1,250 XP"/"1.250 XP"; "40 % less" with one percent sign.
- **Friends, duels, leagues**: the tab bar; share the invite link; paste a code; the questions as alerts (each button
  does what it says, also after a fast double tap); statuses visible until the next action. **Invite links**:
  `xcrun simctl openurl booted "smokedetector://invite#K7M2QX9RTB"` signed in (one question, one request on "Send"),
  signed out (the login says why), with the friends screen open (the question comes at once).
- **More, the feed, the progress, the settings**: More's entries and the back button; reactions (selected state, the
  emoji silent, "+2 XP" shown and announced); new badges celebrated once; the milestones after the disclaimer; every
  settings part saves by itself and shows its status; the language switches the app only after saving; the export in
  the share sheet (afterwards no file of it in the app's container: Xcode's container download); deleting the account.
- **Push** (needs the paid program's entitlement and a device): nothing asked when the settings open; "Turn on" asks
  the system once; a push from the server opens the screen of its type (signed out: the login); a logout ends the
  registration; a second account on the same phone gets nothing of the first. **"Turn on", then log out while the
  system's question is still up**: answer "Allow" afterwards; no `POST /devices` in the server's log, nobody shown as
  the owner, and a second account that signs in and turns on keeps its registration. In flight mode "Turn on" gives up
  after 30 seconds with "Notifications could not be turned on" and the settings page opens without waiting.
- **A tap on a notification in each state**: with the app killed (a cold start, signed in: the screen of its type
  once the account is loaded; signed out: the login and nothing else), in the background, in front, at the offline
  start (nothing changes), and on the login.
- **The two logout questions** (More and the dashboard, with a log waiting in flight mode): "Log out anyway" logs out
  once, also after a fast double tap; "Stay logged in" and dismissing keep everything.
- **The container after an account deletion and after a logout**: Xcode's container download: no
  `Application Support/Logbooks/logbook-<id>.json*` of the account, also when that file was made unreadable
  (`chmod 000`) before; no `UserDefaults` key of the account.
- **The share sheet and the tmp directory**: export, share to Files and cancel once each; afterwards nothing of the
  export in `tmp/`, `Caches/` or `Documents/` of the container.
- **A corrupt logbook**: with the app stopped, write garbage into `Application Support/Logbooks/logbook-<id>.json`;
  start: the dashboard says once that logs were lost, the file is kept as `….json.corrupt`, the console shows one fixed
  line without a name. **An unreadable one** (`chmod 000` on the simulator's file): the app keeps the file and does not
  start the logbook empty.
- **The privacy manifest**: Product > Archive, the Organizer's privacy report against `PrivacyInfo.xcprivacy`: no
  tracking, the five data types (e-mail, name, user id, health, device id), `UserDefaults` (CA92.1). **Whether the
  report lists a required-reason API the manifest does not declare**: the session reads `ContinuousClock.now` (the
  refresh timing) and `Task.sleep(for:)` waits on it; if the report flags system boot time
  (`NSPrivacyAccessedAPICategorySystemBootTime`), declare it with the reason that fits (35F9.1: time between events
  in the app) and note it here.
