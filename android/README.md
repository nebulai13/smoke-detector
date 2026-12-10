# Smoke Detector — Android client

Step 10 of the build plan (`docs/HLD.md` §10), first part: the core without screens (`docs/HLD.md` §6.4). **Built:**
`:core` is implemented and 128 of its 130 test runs pass; the two that fail are tests of the auto sync that cannot pass
as written (see "State of the core" below). The Android parts (token storage, Room, WorkManager, screens) come next.

## Modules

| Module | What it is |
|---|---|
| `:core` | Plain Kotlin/JVM, no Android classes: API access (`api/`), session and token storage interfaces (`session/`), logbook, its store and the auto sync (`logging/`), `Services.kt`. Tests in `core/src/test` (JUnit 5, MockWebServer, kotlinx-coroutines-test). |
| `:app` | The Android app (Jetpack Compose, minSdk 26, application id `org.smokedetector.app`). For now one placeholder screen. |

```
android/
├── core/src/main/kotlin/org/smokedetector/core/
│   ├── api/        Api.kt (Api, createApi), Errors.kt (ApiError: ApiProblem, NetworkError, WrongAccountError)
│   ├── session/    Session.kt (Session, createSession, userIdOfToken), DeviceStorage.kt (TokenStore, DeviceFlags, CoreLogger)
│   ├── logging/    Logbook.kt, LogbookStore.kt (+ InMemoryLogbookStore), Model.kt, AutoSync.kt
│   └── Services.kt (createServices: session, api, apiFor(userId))
├── core/src/test/kotlin/org/smokedetector/core/
│   ├── testing/    FakeServer.kt (MockWebServer with handlers per route), Support.kt (fakes, helpers)
│   ├── api/ApiTest.kt, session/SessionTest.kt, logging/LogbookTest.kt, logging/AutoSyncTest.kt, AccountGuardTest.kt
└── app/            MainActivity.kt, strings.xml (en, de)
```

## Toolchain (what builds on the development machine)

| | Version |
|---|---|
| JDK | 17 (`/home/qw13/.jdks/jdk-17.0.21.1+2`; `/usr/bin/java` has no compiler) |
| Gradle | 9.9.3 (wrapper, checksum pinned in `gradle/wrapper/gradle-wrapper.properties`) |
| Android Gradle Plugin | 9.5.3 (Kotlin support built in) |
| Kotlin | 2.5.0 (JVM plugin for `:core`, Compose compiler plugin for `:app`) |
| Android SDK | platform `android-36.1` (`compileSdk = release(36) { minorApiLevel = 1 }`), build-tools 36.1.0, targetSdk 36, minSdk 26 |
| Compose | BOM 2026.06.01 (Compose UI 1.11.4, Material 3 1.4.0), activity-compose 1.12.4 |
| Libraries of `:core` | kotlinx-coroutines 1.11.0, kotlinx-serialization-json 1.13.0, OkHttp 4.12.0 |
| Tests | JUnit 6.1.3 (Jupiter), MockWebServer 4.12.0, kotlinx-coroutines-test 1.11.0 |

Compose stays below the newest: Compose 1.12 and later (BOM 2026.08.00 and later) and androidx.core 1.19 need
`compileSdk` 37, and only `android-36.1` is installed here (there is no `sdkmanager` on the machine to add a platform).
Moving to platform 37 later means: install it, set `compileSdk` 37, then raise the BOM.

OkHttp stays on 4.12: its MockWebServer has the API the tests use, and a 4.x MockWebServer must not be mixed with
OkHttp 5. All versions are in `gradle/libs.versions.toml`.

## Build and test

Once per checkout, tell Gradle where the SDK is (`local.properties` is git-ignored):

```sh
cd android
echo "sdk.dir=/home/qw13/Android/Sdk" > local.properties
```

Then, with JDK 17:

```sh
export JAVA_HOME=/home/qw13/.jdks/jdk-17.0.21.1+2
./gradlew :core:test          # the tests of the core, on the JVM
./gradlew :app:assembleDebug  # app/build/outputs/apk/debug/app-debug.apk
```

For the shared development machine every Gradle command goes through a lock, so that builds of different agents take
turns, and the Gradle processes are stopped afterwards:

```sh
flock "$LOCK" ./gradlew :core:test && ./gradlew --stop
```

### Memory

`gradle.properties` keeps the build small on purpose, because the development machine is shared and short of memory:
Gradle gets at most 1.5 GB of heap (`-Xmx1536m`, metaspace 512 MB), no daemon is left running, at most 2 workers,
and the Kotlin compiler runs inside the Gradle process (no separate Kotlin daemon). Both `:core:test` and
`:app:assembleDebug` build with these limits. On a machine with memory to spare, raise them in your own
`~/.gradle/gradle.properties`.

`:core:test` prints every test with its result.

## The tests, ported from the web core

Each web test has one Kotlin test, in the same order, with the same requirement id and meaning in its name (Kotlin
test names cannot contain `:`, so `NFR-05: …` became `NFR-05 …`). The fake server answers as `api/openapi.yaml`
says; a request no test expects fails the test (as with MSW's `onUnhandledRequest: 'error'`). Tests that talk to the
fake server run in real time (`runBlocking`), not on `runTest`'s virtual clock, so a time limit in the code under test
cannot fire early.

| Web test file | Kotlin test file | Web tests | Ported as is | Adapted | Dropped | New |
|---|---|---|---|---|---|---|
| `web/src/core/api/api.test.ts` | `core/.../api/ApiTest.kt` | 18 | 17 | 1 | 0 | 0 |
| `web/src/core/session/session.test.ts` | `core/.../session/SessionTest.kt` | 27 | 12 | 14 | 1 | 6 |
| `web/src/core/logging/logbook.test.ts` | `core/.../logging/LogbookTest.kt` | 24 | 20 | 4 | 0 | 1 |
| `web/src/core/logging/autosync.test.ts` | `core/.../logging/AutoSyncTest.kt` | 3 | 2 | 1 | 0 | 0 |
| `web/src/app/account-guard.test.ts` | `core/.../AccountGuardTest.kt` | 8 (one with 9 cases) | 7 | 1 | 0 | 0 |
| — (audit of the iOS port) | `core/.../session/SessionNativeTest.kt` | — | — | — | — | 23 (32 runs) |
| — (audit of the iOS port) | in `ApiTest.kt` and `LogbookTest.kt` | — | — | — | — | 1 + 3 |

`./gradlew :core:test` runs 130 tests (parameterized cases counted one by one).

"Ported as is" may still add a check of the refresh token store. "Adapted" means the meaning is the same but what is checked is the native counterpart. In detail:

**`ApiTest.kt`**

- *NFR-05: sends cookies and the token to the app's own origin only* → `NFR-05 sends the token to the API only and
  keeps no cookies`: a native app has no origin and no cookies. Checks that a cookie the server sets is never sent
  back, and that the token does not reach another host when an answer redirects there.
- *NFR-05: an expired access token is renewed once…* and *…cannot be renewed…*: additionally check that the renewal
  presents the stored refresh token in the body and that the refresh token store is updated (or emptied).

**`SessionTest.kt`** (cookies become the `TokenStore` and request bodies; `localStorage` becomes `DeviceFlags`)

- *restores the session from the refresh cookie* → `…from the stored refresh token`: the request body is
  `{"refreshToken": …}`, the refresh token of the answer replaces the stored one.
- *without a valid refresh cookie* → `…stored refresh token`: also removes it.
- *FR-ACC-04: logs in with the refresh token as a cookie…* → `…in the body, keeps it in the token store…`:
  `refreshIn: "body"`; only the refresh token is written to the device.
- *a device label that was not given is not sent*, *confirming the e-mail address…*, *a confirmation takes the place of
  a logout…*: `refreshIn: "body"` instead of `"cookie"`; the token store is checked instead of `localStorage`.
- *FR-ACC-05: logging out tells the server…*: the web test checks that the browser handled cookies; here the logout
  body carries the refresh token and the store is empty afterwards.
- *a logout that could not reach the server is delivered at the next start*: every delivery carries the stored refresh
  token. Changed: after it was delivered, the last start asks **nothing** (no token is left on the device); the web
  start asks the server, because only the server knows whether its cookie is still good. "Nothing remembered was a
  token" becomes "only the refresh token was kept (to deliver the logout), never the access token".
- *a logout that reached the server leaves nothing to deliver*: changed the same way: the next start sends nothing.
- *a new login takes the place of an owed logout*: the next start refreshes with the new login's refresh token.
- *a logout the server answered with a failure is still owed*: each try presents the refresh token.
- *end()* tests: `end` also removes the refresh token; a late refresh answer's refresh token is not stored. *after end()
  the next start asks the server as usual* → `after end the next start owes no logout and asks nothing` (no token left).
- Dropped: *FR-ACC-05: a logout in one tab that is still owed signs the other tabs out too*. No tabs on Android.
- New (NFR-06): `without a stored refresh token the app starts signed out and asks nothing`; `a rotated refresh token
  replaces the old one, and the next refresh presents the new one`; `a refused renewal removes the refresh token`;
  `a renewal the server could not answer keeps the refresh token and the session`; `a login answer without a refresh
  token is no session`; `no token and no password is ever logged` (a recording `CoreLogger`, `toString()` and the
  exception messages).

**`LogbookTest.kt`** (IndexedDB becomes `InMemoryLogbookStore`)

- *what is pending survives a restart of the app*: a new logbook over the same store object (Room makes it durable
  later).
- *a log the server could never take is refused when it is made*: `IllegalArgumentException` instead of `RangeError`.
  The cases "invalid date (NaN)" and "count 1.5" cannot be expressed with `Instant` and `Int` and are left out; the
  year 0 and a count of -1 and a correction with a count of 51 are added.
- *two tabs take turns* → `two logbooks over one store take turns`: the app in front and a background worker.
- *every user has a logbook of their own*: `logbookStoreName(userId)` instead of `logbookDatabaseName`.
- New: `FR-LOG-02 ids are UUIDv7 made on the device`.

**`AutoSyncTest.kt`**

- *syncs when it starts, when the connection comes back and when the app comes to the front*: the part "the page
  going to the background syncs nothing" is left out: the app reports only "came to the front" (`SyncTriggers`).

**`AccountGuardTest.kt`**

- *a token that becomes somebody else's while a request is renewed*: same check; on a phone the cause is another
  account signing in on the device, not another tab. The 9 cases of `it.each` are one `@ParameterizedTest`.

**Tests from the audit of the iOS port** (not in the web tests; every rule from `api/openapi.yaml`, see the KDoc of
`Session` and `Logbook`):

- `SessionNativeTest.kt`: a refresh try whose connection failed is asked again at once with the same token, inside
  the same single-flight refresh (at most three tries in all, only within 8 s of the first try), and the answer of a
  later try is adopted; a try that ran into the time limit is not asked again (every try keeps the normal limit: on a
  slow network a shorter one would abandon tries that have already rotated the token), nor is any answer (200, 401,
  5xx); callers at the same moment share the tries; a logout in between ends them; a rotated token the
  store cannot write is kept in memory and written later; a store or flags that cannot be read mean "cannot tell"; a
  store that refuses the token makes the login fail; `logOut` and `end` never throw; late login and confirmation answers
  (after `logOut`, `end` or a newer login) are dropped, and of two logins the one started last wins; an owed logout is
  delivered with its own token and leaves a login in between alone; 400 and 422 give it up, only 204 delivers it; only
  401 `invalid_refresh_token` removes the stored token; a session answer that breaks the contract (token type, expiry,
  empty tokens) signs nobody in; no auth request follows a redirect; the requests do not print the password.
- `ApiTest.kt`: no HTTP cache; the redirect test now requires that a 3xx is `unexpected_response` and nothing is sent
  to the other host.
- `LogbookTest.kt`: a sync after `clear` starts its own run; a log made after `clear` never goes out with the run of
  before; values this version does not know in a sync answer do not block the outbox (an unknown item status leaves
  that item pending, an unknown reason is `Unknown`, a day it cannot read is left out, unknown members are ignored; the
  sync answer holds no product type).

## State of the core

What is built, and the decisions the tests do not pin down:

- **Transport** (`api/Transport.kt`): one OkHttp client per process (`createServices`), derived with `newBuilder()` so
  the session and every API share one connection pool. No redirect is followed, no cookie jar, no cache. The time limit
  is OkHttp's call timeout per request (plus a margin of 1 s as a guard of its own); the socket limits are off. A
  network error says whether the connection failed or the time limit ran out (`NetworkError.kind`).
- **No silent repeat:** OkHttp's `retryOnConnectionFailure` stays **on**, because switched off it also stops OkHttp
  from trying the next address of a host whose connection cannot be made, and after one lost answer OkHttp marks the
  address that worked as failed (found by the lost-refresh tests: the retry went to `::1` and was refused). Instead a
  network interceptor (`SendOnce`) fails any second attempt of a request that already went out on a connection, with a
  `ProtocolException`, the one failure OkHttp never repeats. What OkHttp still repeats once: a 408 and a 503 with
  `Retry-After: 0`, where the server's own answer says it did not act on the first.
- **Session** (`session/HttpSession.kt`): the state in memory is guarded by a monitor (the getters are not `suspend`,
  a logout forgets the token before anything is awaited); the token store and the flags are written only under one
  `Mutex`, each write after checking that its session still counts (the generation, or the ticket of a login: of two
  logins at once the one started last wins, and a logout or `end` cuts off every login started before it). The refresh
  runs in a scope of the session (`SupervisorJob` + `Dispatchers.IO`), not in its caller: once sent, its rotated token
  must be stored even when the caller is gone. A logout is noted as owed **before** it is sent, so an app killed in the
  middle still delivers it; when the note cannot be written and the logout was not delivered, the refresh token is
  removed instead. A login answer that arrives too late returns without signing in (no exception; the status tells).
- **Logbook** (`logging/StoreLogbook.kt`): `LogbookStore` got a `syncLock` (a `Mutex`): two logbooks over one store
  object take turns on it, so the app must keep one store object per user and process. A sync runs in a scope of the
  logbook, shared by overlapping callers. `InMemoryLogbookStore` works on a copy per transaction, so a transaction that
  throws changes nothing (as Room's would); its seq never goes back, also not after `clear`.
- **Auto sync**: one job, a child of the given scope; the collectors subscribe before `startAutoSync` returns; each sync
  is a child of the collector that started it.
- **Two tests that cannot pass as written:** `AutoSyncTest` *NFR-03 syncs when it starts, when the connection comes
  back and when the app comes to the front* and *NFR-03 a sync that fails is reported and does not stop the next one*.
  They start the auto sync in `runTest`'s `backgroundScope` and then wait with `advanceUntilIdle()`, which in
  kotlinx-coroutines-test 1.11 stops as soon as no *foreground* task is queued: a sync that a trigger starts is
  background work and never runs (the first sync is counted only because the helper calls `runCurrent()`). Passing them
  would need the auto sync to run on `Dispatchers.Unconfined` instead of the dispatcher of its scope, which would call
  `onError` on whatever thread finished the sync. Proposed fix in the tests: `runCurrent()` after each emit (or start
  in a foreground child scope of the test).

## What to check on a real device

The JVM tests cannot see these; check them on a phone (an emulator is not enough for the first two) once the core and
the Android parts are built:

- The refresh token survives a restart of the app and of the phone, and is gone after logout, after the account was
  deleted, and after "clear storage" of the app. It is not in a backup (`allowBackup="false"`) and not readable without
  root (EncryptedSharedPreferences or DataStore with Tink, keys in the Android Keystore).
- A locked or reset Keystore (screen lock removed, phone restored) makes the token store fail: the app must say "cannot
  tell" and offer a new login, never lose logs.
- Flight mode while logging, then back online: the outbox goes out once, nothing twice (check the day count on the
  server), also when the app was killed in between and the sync ran in WorkManager.
- A refresh while the connection drops (lift, train): the user stays signed in afterwards.
- A captive portal Wi-Fi (hotel, train): logging works offline, a logout there stays owed and is delivered later.
- Logcat shows no token, no refresh token and no password at any log level (`adb logcat | grep -i -E 'token|password'`).
- Two accounts on one phone, one after the other: the second never sees or sends the first one's pending logs.

