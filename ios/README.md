# iOS client

Step 9 of the build plan. **The core** (session, API, logbook, auto-sync; a Swift package, ported from the web core,
HLD §6.1, §6.5) **is built and all 100 of its tests pass on Linux** (Docker, `swift:6.1-noble`; five runs in a row, and
on one CPU, without a failure). The tests were not changed to get there.

**The screens, slice 1** (the start and the account gate, login, registration, asking for a password reset, the
onboarding, the offline start, logout; as the web's slices 1 and 2): **declared and tested, not built.** The screen
models are declared with placeholder bodies, their 87 tests are written (ported from the web's tests) and compile; 76
fail because nothing is built, 11 pass (they check the string catalog and the consent texts, which are written). See
"The screens" below. Not checked yet: anything on an Apple platform (see "What cannot be verified on Linux").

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
      AutoSync.swift            AutoSync, AppEvent
      Services.swift            Services: session, api, api(for:), logbook(for:)
      Protected.swift           a value behind a lock (Session, Logbook, Services and AutoSync share state through it)
    Sources/SmokeDetectorScreens/   what the screens do, without SwiftUI (see "The screens")
      AppModel.swift            the shell and the account gate: Route, start, offline start, guards, logout, language
      LoginModel.swift, RegisterModel.swift, ForgotPasswordModel.swift, OnboardingModel.swift, OfflineStartModel.swift
      Route.swift               where the app is (the web's addresses)
      Phrase.swift              Phrase (a key of the catalog and its arguments), TextKey, Language
      Problems.swift            FieldName, the rules that turn an error into words, NotBuiltYet
      Contract.swift            the shapes the core lacks: Me, PlanRequest, RegisterRequest, ConsentVersions, ConsentTexts, …
      DeviceStorage.swift       protocols LastAccountStore, AccountDeviceData
    Tests/SmokeDetectorCoreTests/
      Support/                  FakeTransport (the fake server), FakeTokenStore, FakeFlags, JSONValue, helpers
      *Tests.swift              see "The tests, ported from the web"
    Tests/SmokeDetectorScreensTests/
      Support/                  copies of the core's fakes; Phone (a phone with its server, Keychain, flags and logbooks);
                                Catalog (reads the catalog and the web's words; SHA-256)
      *Tests.swift              see "The screens: the tests"
  App/                          the app (SwiftUI); NOT COMPILED so far
    project.yml                 XcodeGen spec: no hand-written .xcodeproj is committed
    Sources/SmokeDetectorApp.swift   a placeholder screen that links the package
    Resources/Localizable.xcstrings  the string catalog: English and German for every TextKey
```

The app target will hold everything that needs Apple frameworks: the SwiftUI views (thin: they bind to the screen
models), the Keychain `TokenStore`, `DeviceFlags`, `LastAccountStore` and `AccountDeviceData` on `UserDefaults`, the
SwiftData `LogbookStore`, the auto-sync events (`NWPathMonitor`, `scenePhase`), `BGAppRefreshTask` and APNs.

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
- `URLSessionTransport` against a real server (the tests use a fake transport and open no socket). It is compiled
  here and kept small on purpose: an ephemeral `URLSession` without cookies and without a cache. That it really
  sends no cookie, that a cancelled task stops the request, and how it handles a redirect are for a Mac to check.
- Everything in `App/`: SwiftUI, XcodeGen, the Keychain, SwiftData, `BGAppRefreshTask`, `NWPathMonitor`, APNs, and
  that Xcode compiles the string catalog (`Localizable.xcstrings`, written by hand as JSON) with its plurals.
- That the logbook survives a real restart of the app (the tests use `InMemoryLogbookStore`; the SwiftData store
  needs its own tests on a Mac).
- **The Keychain outlives the app, `UserDefaults` does not.** A refresh token stored in the Keychain survives
  deleting and reinstalling the app, while `UserDefaults` (where `DeviceFlags` keeps the note "a logout is owed") is
  deleted with it. Without care, a reinstalled app finds a token without its note and renews a session the user
  logged out of (or one whose logout was never delivered). Decided: the app target clears the Keychain items of the
  app on the first launch after an install, detected by a marker in `UserDefaults` that is missing (it is written
  right after the clearing). To check on a device: log in, delete the app, reinstall it: the app starts signed out
  and sends no refresh; log in, put the device offline, log out, delete and reinstall: the same.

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
- **The token is removed from the store** on a delivered logout, on `end()` and when the server refuses a renewal.
  It stays on a missing connection and on a failure of the server (5xx).
- **Never logged** (NFR-06): `HTTPRequest` and `SessionBody` print no token, no password and no body.
- **Storage and network behind protocols:** `LogbookStore` (SwiftData later; `InMemoryLogbookStore` now; each
  store call is one atomic step, what was one IndexedDB transaction) and `HTTPTransport`.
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
  listener or callback is called inside one (session listeners run right after the lock is released).
- The `Session` writes to the `TokenStore` and the `DeviceFlags` under its lock, in the same step as the check of
  `generation`: a late refresh answer cannot write over the token of a newer login, and `end()` cannot slip in
  between. The cost: a slow Keychain call holds the session's lock for its duration.
- One refresh and one sync at a time: the one in the air is a `Task` kept in the locked state, and whoever asks
  meanwhile awaits the same task.
- `Logbook`: settling a batch and `clear()` take turns (a small first-come-first-served lock across `await`s), so
  an answer that arrives at the moment of a logout cannot bring back rejections that `clear()` removed. The network
  request itself is never made inside a turn.
- `InMemoryLogbookStore` is an actor, so each call is one atomic step. The SwiftData store must give the same
  guarantee (one `ModelContext` on one actor).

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

**Tests of two audits (declared, not built yet).** 50 more tests check what two audits found wrong or untested
(file by file: `SessionRefreshRetryTests` (a refresh whose connection failed is asked again), `SessionStoreFailureTests`
(a Keychain that refuses or is slow), `SessionAuditTests` (late answers, owed logouts, refusals as the contract defines
them, the session answer checked against the contract, the order of notifications), `RedactionTests` (nothing prints
a secret, not even by reflection), `TransportSafetyTests` (no redirects, https only; the redirect test runs against a
loopback server, on Linux too), and new tests at the end of `LogbookTests` and `AutoSyncTests`). The declarations
they need are marked `NOT BUILT YET` in the sources. The core's fake server now answers on `https://api.test`.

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
- **The SwiftUI views** in `ios/App/Sources` are thin: they bind fields, call actions and show state. They are written
  later, uncompiled, like the placeholder screen.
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

Before anything is built: 76 tests fail (each at its first check: the app never leaves "Loading"), 11 pass (the
catalog and consent tests, and "says that the number cannot be changed later": they check the words, which are
written). The 100 tests of the core pass as before.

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
