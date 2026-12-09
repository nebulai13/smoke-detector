# iOS client

Step 9 of the build plan, first part: the core of the app without screens, as a Swift package, and its tests,
ported from the web core (HLD §6.1, §6.5). **State: the tests are written and fail; the core is declared but not
built** (every body throws `NotBuiltYet`). The next part builds the core until every test passes, without
changing the tests.

## Layout

```
ios/
  SmokeDetectorCore/            Swift package: Swift + Foundation only, builds on Linux and Apple platforms
    Package.swift               swift-tools-version 6.0, iOS 17 / macOS 14, Swift 6 language mode, no dependencies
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
      NotBuiltYet.swift         the error of every body that is not built yet (removed once nothing uses it)
    Tests/SmokeDetectorCoreTests/
      Support/                  FakeTransport (the fake server), FakeTokenStore, FakeFlags, JSONValue, helpers
      *Tests.swift              see the table below
  App/                          the app (SwiftUI); NOT COMPILED so far
    project.yml                 XcodeGen spec: no hand-written .xcodeproj is committed
    Sources/SmokeDetectorApp.swift   a placeholder screen that links the package
```

The app target will hold everything that needs Apple frameworks: the screens (SwiftUI, `@Observable`), the
Keychain `TokenStore`, `DeviceFlags` on `UserDefaults`, the SwiftData `LogbookStore`, the auto-sync events
(`NWPathMonitor`, `scenePhase`), `BGAppRefreshTask`, APNs and the String Catalogs.

## Build and test

### On Linux (how step 9 is built so far)

Docker with the image `swift:6.1-noble`:

```sh
cd ios/SmokeDetectorCore
docker run --rm --user "$(id -u):$(id -g)" -e HOME=/tmp -v "$PWD":/pkg -w /pkg swift:6.1-noble swift build
docker run --rm --user "$(id -u):$(id -g)" -e HOME=/tmp -v "$PWD":/pkg -w /pkg swift:6.1-noble swift test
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
- `URLSessionTransport` against a real server (the tests use a fake transport and open no socket).
- Everything in `App/`: SwiftUI, XcodeGen, the Keychain, SwiftData, `BGAppRefreshTask`, `NWPathMonitor`, APNs.
- That the logbook survives a real restart of the app (the tests use `InMemoryLogbookStore`; the SwiftData store
  needs its own tests on a Mac).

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
  not stop (the tests use a fake request that ignores cancellation).

### Placeholders while the core is not built

Accessors that cannot throw answer with a placeholder chosen so that no test passes by accident
(`Session.status` is `.signedIn`, `Session.accessToken` and `AccessToken.userId(of:)` are `"not built yet"`,
`Session.generation` is `-1`, descriptions are `"not built yet"`). Each is marked `// NOT BUILT YET`.
`Services.init` already does its wiring (it makes the session and the APIs), so that the tests can make one.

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
