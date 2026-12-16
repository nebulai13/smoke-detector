# Smoke Detector — Android client

Step 10 of the build plan (`docs/HLD.md` §10): the Android client. **Built:** `:core`, with the rules of both audits, a
larger limit and a raw call for the data export: all 164 of its test runs pass. **Built:** the screens of slice 1 (the
start and the account screens), slice 2 (the dashboard), slice 3 (friends, duels, leagues, the main menu, the invite
link) and slice 4 (the feed, the progress, the settings, "More", deleting the account, notifications on this device, the
background sync) in `:screens`, with the rules of every audit: all 623 of its test runs pass. **Built:** the Android app
in `:app` (Compose UI for all four slices, Keystore token store, Room logbook, WorkManager background sync, the export
saved through the system's "save as" picker; see "The app" below), which compiles, passes Lint and shrinks with R8 for
release. It ran on emulators with Android 16 and Android 12 against the local server (16 December 2026): the 46 tests on
a device pass on Android 16, and on Android 12 all but the four that need Android 14; the checklist was gone through as
far as an emulator allows ("What ran on an emulator"). It has **not** run on a real phone, and the shrunk release app
has not run at all. **Not built:** FCM (there is no Firebase project; see "First run on a real phone").

## Modules

| Module | What it is |
|---|---|
| `:core` | Plain Kotlin/JVM, no Android classes: API access (`api/`), session and token storage interfaces (`session/`), logbook, its store and the auto sync (`logging/`), `Services.kt`. Tests in `core/src/test` (JUnit 5, MockWebServer, kotlinx-coroutines-test). |
| `:screens` | Plain Kotlin/JVM on `:core`: what each screen does (screen models, their state, the texts as resource keys, navigation as a `Route`, the device storage of the screens as interfaces). Slice 1 (start and account screens) and slice 2 (the dashboard) built; slice 3 (friends, duels, leagues, the main menu) see its section. Tests in `screens/src/test`. |
| `:app` | The Android app (Jetpack Compose, minSdk 26, application id `org.smokedetector.app`): the screens over `:screens` (the account screens, the dashboard, and those of slice 3), the device storage (Keystore, SharedPreferences, Room), the connectivity watch. Its tests run on a device or an emulator (`app/src/androidTest`, see "The tests on a device"). `res/values{,-de}/strings.xml` are generated (`tools/gen_strings.py`). See "The app". |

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
├── screens/src/main/kotlin/org/smokedetector/screens/
│   ├── Text.kt, Route.kt, Account.kt, DeviceMemory.kt, Problems.kt (the words for a failure)
│   ├── AppModel.kt, LoginModel.kt, RegisterModel.kt, ForgotPasswordModel.kt, OnboardingModel.kt, OfflineStartModel.kt
│   ├── DashboardModel.kt, DashboardContract.kt                                  (slice 2)
│   └── Social.kt, SocialContract.kt, FriendsModel.kt, DuelsModel.kt, LeaguesModel.kt (slice 3)
├── screens/src/test/kotlin/org/smokedetector/screens/
│   ├── testing/    FakeServer.kt, Support.kt (copied from the core's), Screens.kt (the device and its fakes), Strings.kt,
│   │               Dashboard.kt, Held.kt (fakes that hold or fail a call), Social.kt
│   └── slice 1: StartTest, LoginTest, RegisterTest, ConsentsTest, ForgotPasswordTest, OnboardingTest, OfflineStartTest,
│       ScreensStringsTest, AccountAuditTest, AppSecondAuditTest; slice 2: Dashboard*Test, StreakHintTest; slice 3:
│       Friends*Test, DuelsTest, Leagues*Test, SocialNativeTest, SocialStringsTest
├── tools/          gen_strings.py, native-strings.json (strings.xml from the web words)
├── app/src/androidTest/java/org/smokedetector/app/
│   ├── AppTest.kt (what every test uses), LocalServer.kt (the two test accounts, through the API)
│   └── Account-, Dashboard-, Social-, Settings-, Navigation-, Intent-, Focus-, Accessibility-, LargeFont-, Theme-, Words-,
│       Erase-, FieldTyping-, ScreenshotTest; PicturesTest (a camera, runs only when asked for)
└── app/src/main/java/org/smokedetector/app/
    ├── SmokeDetectorApp.kt (the process: services, AppModel, auto sync), MainActivity.kt, ConnectivityWatch.kt
    ├── storage/    KeystoreTokenStore.kt, PrefsDeviceStorage.kt, RoomLogbookStore.kt
    └── ui/         Theme.kt, Components.kt, Focus.kt, Words.kt, ViewModels.kt, Screens.kt, Dashboard.kt, Social.kt, More.kt,
                    Settings.kt
```

## Toolchain (what builds on the development machine)

| | Version |
|---|---|
| JDK | 17 (a full JDK with a compiler, 17.0.21 on the development machine) |
| Gradle | 9.9.3 (wrapper, checksum pinned in `gradle/wrapper/gradle-wrapper.properties`) |
| Android Gradle Plugin | 9.5.3 (Kotlin support built in) |
| Kotlin | 2.5.0 (JVM plugin for `:core`, Compose compiler plugin for `:app`) |
| Android SDK | platform `android-36.1` (`compileSdk = release(36) { minorApiLevel = 1 }`), build-tools 36.1.0, targetSdk 36, minSdk 26 |
| Compose | BOM 2026.06.01 (Compose UI 1.11.4, Material 3 1.4.0), activity-compose 1.12.4 |
| Libraries of `:core` | kotlinx-coroutines 1.11.0, kotlinx-serialization-json 1.13.0, OkHttp 4.12.0 |
| Tests | JUnit 6.1.3 (Jupiter), MockWebServer 4.12.0, kotlinx-coroutines-test 1.11.0 |
| Tests on a device | AndroidX Test with the Test Orchestrator, Compose UI test (JUnit 4) with its accessibility checks, UiAutomator 2.3.0 |

Compose stays below the newest: Compose 1.12 and later (BOM 2026.08.00 and later) and androidx.core 1.19 need
`compileSdk` 37, and the app is built with `android-36.1`.
Moving to platform 37 later means: install it, set `compileSdk` 37, then raise the BOM.

OkHttp stays on 4.12: its MockWebServer has the API the tests use, and a 4.x MockWebServer must not be mixed with
OkHttp 5. All versions are in `gradle/libs.versions.toml`.

## Build and test

Once per checkout, tell Gradle where the SDK is (`local.properties` is git-ignored):

```sh
cd android
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
```

Then, with JDK 17:

```sh
export JAVA_HOME=<the folder of a JDK 17>
./gradlew :core:test          # the tests of the core, on the JVM
./gradlew :screens:test       # the tests of the screens, on the JVM
./gradlew :app:assembleDebug  # app/build/outputs/apk/debug/app-debug.apk
```

For the shared development machine every Gradle command goes through a lock, so that builds of different agents take
turns, and the Gradle processes are stopped afterwards:

```sh
flock "$LOCK" ./gradlew :core:test && ./gradlew --stop
```

### Only what Android has

`:core` and `:screens` are plain Kotlin, so Lint does not see when they use something Android lacks, and their tests run
on a JVM that has it. Both are therefore compiled against Java 8's classes (`-Xjdk-release=1.8`), which Android 8 has: a
newer method is a compile error. What behaves differently at run time (a regular expression, for example) only a run on
a device shows.

### Memory

`gradle.properties` keeps the build small on purpose, because the development machine is shared and short of memory:
Gradle gets at most 1.5 GB of heap (`-Xmx1536m`, metaspace 512 MB), no daemon is left running, at most 2 workers,
and the Kotlin compiler runs inside the Gradle process (no separate Kotlin daemon). Both `:core:test` and
`:app:assembleDebug` build with these limits. On a machine with memory to spare, raise them in your own
`~/.gradle/gradle.properties`.

`:core:test` prints every test with its result.

### The tests on a device

`app/src/androidTest` holds 46 tests of the whole app: the real screens, the real device storage and a real server.
They need

- an emulator (they ran on Android 12 and 16; the four tests with Compose's accessibility checks need Android 14 and are
  left out below it),
- the local server of the repository on this computer (`make serve`, port 8080; an emulator reaches it as `10.0.2.2`)
  and its mail catcher (port 8025),
- something that sends the waiting mails, or the test that registers an account waits for its mail in vain:
  `make mail` in a loop, for example `while :; do make mail; sleep 4; done`.

```sh
./gradlew :app:connectedDebugAndroidTest
# one class, or one test:
./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=org.smokedetector.app.FocusTest
```

Each test starts with a freshly cleared app (the orchestrator with `clearPackageData`). The tests register two accounts
the first time (`android-ann@example.org`, `android-ben@example.org`) and use them again afterwards; the test of the
registration makes an account of its own and deletes it. The server's limits hold for the tests too (five registration
mails an hour for one computer, five refused logins a quarter of an hour for one address): the whole set can run about
four times an hour; a `429` in a failed test means "wait", not "broken". CI runs the JVM tests, the debug build and Lint
(job `android`), not these: they need the server and an emulator.

If a run ends early with "Expected N tests, received M" and the log says `device offline` or `device 'emulator-…' not
found`, adb lost the emulator. That happened several times on the development Mac, never because of the app; the test
alone then passes.

### Pictures of the screens

The app refuses screenshots (`FLAG_SECURE`), so pictures need a debug build that was asked for with a switch:

```sh
./gradlew :app:connectedDebugAndroidTest -Psmokedetector.allowScreenshots=true \
  -Pandroid.testInstrumentationRunnerArguments.pictures=true \
  -Pandroid.testInstrumentationRunnerArguments.class=org.smokedetector.app.PicturesTest
adb pull /sdcard/Download/android-shots <a folder that git ignores>
```

`PicturesTest` then writes every screen, page by page, in eight variants (light and dark, English and German, normal and
200 % font). **A release build cannot use the switch:** in `app/build.gradle.kts` the debug build type reads the property
into `BuildConfig.ALLOW_SCREENSHOTS`, and the release build type sets that field to the constant `false`;
`MainActivity.onCreate` sets `FLAG_SECURE` unless the field is true. Without the switch a debug build is secure too
(`ScreenshotTest`).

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

`./gradlew :core:test` runs 164 test runs (a parameterized test counts once per case; the table above counts tests,
without those of the later audits and of `AndroidRegexTest`: Android's regular expressions refuse a `}` that closes
nothing, which the JVM accepts, and the app died of it at its first start).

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

## The screens (step 10, slice 1: the start and the account screens)

**State:** built. Slice 1 alone had 90 test runs (the 13 runs of the string checks and the 77 of the screen models;
a parameterized test counts once per case), and all pass; the counts of the whole `:screens:test` are at the top. How the models are built and the decisions the tests do not pin down: "State of the
screens" below.

### Design

- **Everything a screen does lives in `:screens`**, plain Kotlin/JVM with coroutines and no Android class, so it is
  tested on the JVM in seconds. One *screen model* per screen: its state is an immutable data class in a `StateFlow`,
  its actions are functions (each returns the `Job` that does the work; the UI may ignore it, the tests `join()` it).
  Validation, the mapping of errors to words and the navigation are in the models.
- **Texts are keys, never sentences.** A model returns `Text.Str(StringKey, args)` or `Text.Plural(PluralKey, count)`;
  the UI looks the key up in `strings.xml` in the language it speaks. Static words (labels, headings) are the UI's.
  `StringKey`/`PluralKey` (`Text.kt`) list every key a model can return, each with its placeholders and the web key of
  the same sentence.
- **Navigation is a value:** `AppModel.route` (`Route.Loading`, `CannotStart`, `OfflineStart`, `Login`, `Register`,
  `ForgotPassword`, `Onboarding`, `Home`). The guards of the web's routes hold for every `open`; the system back button
  calls `back()` (`false`: leave the app). No route carries anything of an account.
- **The app's shell and the account gate are one model, `AppModel`** (one per process): it restores the session,
  loads `GET /me`, leads to the login, the onboarding or the home screen, follows `Session.onChange`, holds the account
  and its language, offers the offline start, and logs out (`SignedInArea.logOut`, the web's `logOutHere`).
- **Device storage behind interfaces** (`DeviceMemory.kt`): `LastAccountStore` (the id of the account last signed in,
  nothing else), `Logbooks` (one logbook per account; Room later) and `AccountDeviceData` (forgets what the device keeps
  per account at a logout). The tests use ones in memory.
- **The Compose UI in `:app` stays thin:** Android `ViewModel` wrappers own a model each (on `viewModelScope`), the
  composables collect the state and call the actions. Applying the account's language (per-app locale), focus,
  TalkBack announcements and the keyboard types are the UI's (list below). Written, see "The app".
- **The words are the web's.** `tools/gen_strings.py` writes `app/src/main/res/values{,-de}/strings.xml` from
  `web/src/i18n/en.ts` and `de.ts` for every key of `Text.kt` (`{{x}}` becomes `%1$s` or `%1$d`, `_one`/`_other`
  become `<plurals>`), and takes the few words only the app has from `tools/native-strings.json`. Run it after a change
  of the web words or of the keys: `python3 -I android/tools/gen_strings.py`. `ScreensStringsTest` reads both XML files
  and the web files and fails when they drift apart.

Where the app does what the web does not (decided for this slice):

- **Consent texts out of date** (LEG-03): the web offers "Load the page again"; an app cannot reload its texts, so it
  says "This version of the app is out of date. Update the app to register." (`register_outdatedApp`) and offers no
  form and no button.
- **Mail links:** the app handles none in this step (no app links for `/verify-email` and `/reset-password`). The link
  of a mail opens the web page in the browser, where the address is confirmed or the new password is set; the app says
  so after a registration and after asking for a reset (`mail_opensInBrowser`) and then the user logs in in the app.
  "Forgot password" is the request only.
- **Language:** signed out, and on the offline start, the app speaks the device's language (`AppModel.language` is
  `null`); signed in, the account's (`locale`), which the UI applies. The registration sends the device's language and
  time zone.
- **The health disclaimer** (LEG-04) on the onboarding has words of its own (`onboarding_disclaimer`): the web has no
  such key on this branch.
- **Logout** does not remove a push registration yet (FCM comes later); otherwise as the web's `logOutHere`.
- **The offline start:** the connection coming back is a flow `:app` feeds (the web's `online` event). The waiting logs
  are sent by the home screen (the dashboard, slice 2), not by the start.
- **"Nobody signed in"** means no refresh token on the device: the start then asks the server nothing (the core's
  rule). A session the server ended is `401 invalid_refresh_token` (the web tests answer `unauthorized`, for which the
  native core keeps the token).

### The tests, ported from the web screens

Each web test that makes sense for an app has one Kotlin test on the screen model, in the same order, with the same
requirement id and meaning in its name. The fake server is the core's (copied into `screens/src/test/.../testing`, the
core is not changed). The models run on `Dispatchers.Default` and the tests wait in real time (`runBlocking`, `join()`,
`eventually`), not on `runTest`'s clock, whose `advanceUntilIdle()` does not run background work.

| Web test file | Kotlin test file | Web tests | Ported | Adapted | Dropped | New |
|---|---|---|---|---|---|---|
| `web/src/app/start.test.tsx` | `StartTest.kt` | 9 | 5 | 3 (two merged into one) | 1 | 2 |
| `web/src/app/login.test.tsx` | `LoginTest.kt` | 15 | 11 | 2 | 2 | 0 |
| `web/src/app/register.test.tsx` | `RegisterTest.kt` | 12 | 8 | 4 | 0 | 1 |
| `web/src/app/consents.test.ts` | `ConsentsTest.kt` | 2 (one with 3 cases) | 2 | 0 | 0 | 0 |
| `web/src/app/password.test.tsx` | `ForgotPasswordTest.kt` | 14 (one with 2 cases) | 2 | 0 | 12 | 1 |
| `web/src/app/onboarding.test.tsx` | `OnboardingTest.kt` | 20 (two with 5 cases) | 15 | 5 | 0 | 1 |
| `web/src/app/offline-start.test.tsx` | `OfflineStartTest.kt` | 14 | 9 | 4 | 1 | 0 |
| — | `ScreensStringsTest.kt` | — | — | — | — | 3 (7 runs) |

Dropped, with the reason:

- *start:* "an address that does not exist says so and leads back": an app has no addresses and opens no links yet.
- *login:* "NFR-05: the fields say what they are" and "NFR-09: each screen has a title of its own and takes the focus
  to its heading": the UI's (keyboard type, autofill, hidden password, pane title, focus); in the hand checks below.
- *password:* the whole second part, "the page behind the reset link" (11 tests): the app handles no mail links in this
  step, the link opens the web page. "NFR-09: after asking for the link, the focus is on the heading": the UI's.
- *offline-start:* "after the connection is back the app opens at its start": the web's offline screen can stand at any
  address; an app always opens at its start (checked by "the same account" test).

Adapted (same meaning, the native counterpart checked):

- *start:* "shows the home screen … also at the login and the registration": `open(Route.Login/Register/ForgotPassword)`
  while signed in stays at `Home`. The two FR-I18N-01 tests (German when asked, `lang` of the page) become one: signed
  out, the model names no language (the device's). "a session that ends": the refresh answers `invalid_refresh_token`.
  New: the back button through the guest screens, and the guard for the signed-out side.
- *login:* the login asks for `refreshIn: body`. "NFR-09: a problem that belongs to no field…": the model's part is the
  alert and `busy` false again; the focus is the UI's.
- *register:* "FR-ACC-02: shows the three consents…": the consents, their texts and none ticked; autofill and hints are
  the UI's. The two LEG-03 tests: "update the app" instead of a reload (see above). "FR-I18N-01: registers in the
  language the app speaks": the language is given to the model. New: the password length counts code points.
- *password:* new: the confirmation link asked for from "Nothing arrived?" (the web screen has it, its tests do not).
- *onboarding:* "whatever page they asked for": `open(Route.Home)` stays at the onboarding. "says that the number cannot
  be changed later": checked in the resource the UI shows. "an account that turns out to have no plan when the dashboard
  is asked for": the dashboard (slice 2) reports it with `AppModel.accountHasNoPlan()`. "speaks the language of the
  account": `AppModel.language` is the account's. "starts with smoking less…": the number keyboard is the UI's. New:
  LEG-04, the words of the disclaimer.
- *offline-start:* "remembers whose it was": the `LastAccountStore` holds the id only. "the browser says the connection
  is back": the flow `connectionBack`. "the same account's … the logs go out": the app opens at `Home` for it and the
  logs wait in its logbook; that the home screen sends them belongs to the dashboard's tests (slice 2). "FR-ACC-09: in
  German": the model names no language (the device's).

### What only a person with a device can check for these screens

Note on the focus: it is built (`ui/Focus.kt`, see "The app") and checked on an emulator (`FocusTest`); what TalkBack
makes of it has been heard by nobody yet. The points about fonts, words, colours and the back button, here and in the
lists of the other slices, were looked at on an emulator ("What ran on an emulator"); the rest is open.

- TalkBack: every field has its label, its hint and its error read with it; the consent checkboxes read their whole
  text, and the whole row ticks the box; radio groups (goal, pace) are announced as such; each screen announces its
  title.
- The focus: at the heading when a screen opens; at the alert after a problem that belongs to no field; at the first
  field with a problem; at the big "+1" after "Undo" on the offline start; never lost while a button is busy.
- Live announcements: "Loading…", "Logged in this visit: …", "Still no connection.", the "link is on its way" notices.
- Keyboards and autofill: e-mail keyboard and autofill "username"/"email", password hidden with autofill "password" /
  "new password", the number keyboard for the onboarding's numbers; a password manager fills the login.
- Font scaling up to 200 % and a narrow phone: nothing cut off, the forms scroll, buttons at least 48 dp.
- Language: a phone set to German shows the guest screens in German; an account with `locale: de` sees the onboarding in
  German on a phone set to English, and the device's language is back after the logout.
- The mail links open the web page in the browser (the app does not offer to open them), and logging in in the app
  afterwards works.
- The offline start in flight mode with an account signed in before: nothing of the account is shown, a log and its
  undo work, and turning flight mode off opens the app by itself.
- The system back button: from the registration and from "forgot password" back to the login, from the login out of
  the app; never back into a screen of a signed-out account.

## The app (`:app`)

**State:** built; compiles (`:app:assembleDebug`), passes Lint (`:app:lintDebug`, 0 errors) and its 46 tests on an
emulator ("The tests on a device"). Not run on a real phone.

The Compose side is thin: one Android `ViewModel` per screen model (on `viewModelScope`), a root that shows the screen
of `AppModel.route` and nothing else, and the system back button asks `AppModel.back()` (the app closes when it answers
`false`; this turns the predictive-back animation off). The ViewModels of the screen shown live in a store of their own
that is emptied when another screen is shown, so a login opened again after a logout starts empty (no old password in
memory); a rotation keeps them. The `Application` holds the one `Services`, the one `AppModel` (started once) and the
device storage, on a scope that lives as long as the process (`SupervisorJob` + `Dispatchers.Default`).

- **Words:** every text comes from `strings.xml` through the keys of `Text.kt` (`ui/Words.kt` maps each key to its
  resource with a `when` the compiler checks; plurals too). Signed in, the app speaks the account's language
  (`AppModel.language`) through a configuration of its own for the composition: no appcompat, no restart, every Android
  version; the app bundle is not split by language (otherwise a German account on an English phone could miss its
  words). System dialogs and the keyboard keep the phone's language.
- **Colours:** `docs/BRAND.md`, light and dark, used as the web uses them: filled buttons and links `--air-deep` in
  light mode (white on `--air` is only 3.3:1), a problem marked neutral grey, never red. Every role of Material's scheme
  is set (a role left out is Material's purple: dialogs, chips and the progress bar's track had it), and `ThemeTest`
  checks that none is purple, that words have 4.5:1 and that edges have 3:1 on the page and in dialogs (the edge of a
  button on a card has 2.8:1; its words say what it is). A chosen chip is filled like a button, as the web's.
- **Large fonts:** from 130 % on a tab of the main menu gets its share of the width by the length of its word (at least
  48 dp) and the word shrinks to fit, so "Freunde" and "Leagues" stay whole at 200 %. Long words break with a hyphen of
  the account's language, not somewhere in the middle; an invite code never gets one.
- **Accessibility:** each screen's title is a heading and its pane title; fields carry their label, hint and error;
  alerts and status lines are live regions; choices are radio groups and the consents are checkbox rows (the whole row
  ticks); buttons are at least 48 dp; password fields are hidden, with the password keyboard and autofill hints
  (`ContentType`: e-mail and username, password, new password).
- **The focus** (`ui/Focus.kt`): a screen that opens puts it on its title; a refused form on the first field with a
  problem, or on the alert when no field has one; a button that was busy, or that asked a question, has it back; after a
  log and its "Undo" it is on the big "+1". It never leaves a field the person went to or types in meanwhile, a rotation
  does not move it, and a person who only touches sees no focus mark on a button (in touch mode buttons do not take it).
- **Storage, and why:**
  - The refresh token: AES-256-GCM under a key in the Android Keystore (the Keystore chooses the IV), the IV and the
    ciphertext in one small file in `noBackupFilesDir`, written all or nothing (`AtomicFile`). EncryptedSharedPreferences
    is deprecated, and DataStore is not needed for one value that is always replaced whole. A failure of the Keystore or
    of the file is an `IOException` without the device's message, so the core says "cannot tell". A token whose key is
    gone (Keystore reset, phone restored from an image) can never be read again: the file is removed and the app starts
    signed out.
  - The note of an owed logout, the account last signed in, the product each account logged last
    (`LastProductStore`) and the per-account data: SharedPreferences on
    `Dispatchers.IO`, with `commit()` so that a failed write is an error (Lint's `UseKtx` warning is left for that
    reason).
  - The logbook: Room, one database per account (`logbookStoreName(userId)`; the id is checked to look like an id before
    it names a file). A transaction is all or nothing (`withTransaction`) and one at a time per store (a `Mutex`, so the
    reads are in it too); the last seq and the epoch are in a table of their own that `clear` never empties, and `clear`
    raises the epoch in the same transaction; one store and one sync lock per account and process (`RoomLogbooks`).
    Schema version 1, exported to `app/schemas` (committed) so that a later version can be migrated and the migration
    tested; no destructive fallback (a version without its migration fails to open instead of losing logs).
  - No backup and no device transfer of any of it: `allowBackup="false"`, `fullBackupContent="false"`, and data
    extraction rules that exclude everything. A new phone means logging in again; logs not sent yet stay on the old one.
- **Network:** https only, `usesCleartextTraffic` off. A debug build may talk plain http to 10.0.2.2, localhost and
  127.0.0.1 (a debug-only network security config; `-Psmokedetector.apiBaseUrl=http://10.0.2.2:8080/api/v1`). "The
  connection is back" is the default network becoming validated after it was not (a captive portal does not count).
- **The dashboard** (`ui/Dashboard.kt`) is the home screen: the count (one live region), the big "+1" with "Something
  else", "Undo", what waits (a polite live region), the refused logs with "OK", "Done for today" and the celebration
  (a status), the earlier open days, the nudges, the progress (numbers formatted for the language, the XP bar), the load
  error with "Try again", and "Log out anyway?" as a dialog (dismissed and the back button: "Stay logged in"). The back
  button closes the product list first. The day is `DayAndMonth` written in UTC ("30 November" / "30. November").
  Sound, haptics and the celebration's animation are marked `TODO(sound)` / `TODO(animation)` hooks: there are no
  licensed assets yet (OQ-1). `dayMayHaveChanged()` is called on `ACTION_DATE_CHANGED`, `ACTION_TIME_CHANGED` and
  `ACTION_TIMEZONE_CHANGED` (a receiver registered while the dashboard is shown) and on every resume after the first.
- **Sync:** the dashboard starts the core's `startAutoSync` itself (on `SyncTriggers`: the default network becoming
  validated, and the app coming to the front through `ProcessLifecycleOwner`); the app's own wiring of the last round is
  gone, so there is one auto sync.
- **Forms:** the last field of each form sends it from the keyboard (`ImeAction.Done`): the login's password, the
  registration's password, the e-mail address of "forgot password", the onboarding's last number.
- **No screenshots:** `FLAG_SECURE` on the activity: no picture in the recents screen, no screenshot, no screen capture
  (the app shows health data).
- **Release:** R8 shrinks, optimises and obfuscates (`isMinifyEnabled`, resource shrinking), with the keep rules in
  `app/proguard-rules.pro` (kotlinx.serialization's generated serializers and companions of `:core` and `:screens`,
  Room's generated `_Impl`, OkHttp's optional platform classes). Proved by
  `./gradlew :app:minifyReleaseWithR8 --rerun -Psmokedetector.releaseApiBaseUrl=https://api.example.org/api/v1`
  (a dummy address: no real host is named in the build). Nothing ran the shrunk app.
- **Libraries added** (versions in `gradle/libs.versions.toml`): Room 2.8.5 with KSP 2.3.15 (the logbook), lifecycle
  2.10.0 (`viewmodel-compose`, `runtime-compose`, `process`). No DataStore, no appcompat, no security-crypto.
- **The main menu (slice 3):** the signed-in screens (`Route.Home`, `Friends`, `Duels`, `Leagues`, `More`) stand above a
  bottom bar of the five entries of `MainTab`: a bar of its own (no icons yet), five tabs of one group named "Main", at
  least 56 dp high and 48 dp wide, their words smaller when they do not fit; the current one is marked by more than
  colour (bold, a bar under it) and read as selected. An entry calls `AppModel.openMain`; the back button stays the app
  model's. Each screen's view model is keyed by the account's id; without an account with a plan in that instant (a
  logout racing the screen) no factory throws: the screen says "Loading…" and the change of route takes over.
- **Friends:** the friends' cards (level, XP, streaks, the badges and milestones as two named lists, "Nudge", "Remove",
  "Block" read with the name), the requests, the own invite (the code selectable, "Copy the link" to the clipboard,
  "Copied." only before Android 13, "Share the link" through the share sheet `ACTION_SEND` text/plain, "Get a new
  code"), the field for a friend's code (Done sends it), and the blocks. Every question of a model is an
  `AlertDialog` whose safe answer is the dismissal (also the back button). Avatars are not drawn (no artwork yet).
- **Duels:** the challenges, the running and finished duels, "Show the days" with the days as a table of levels, and
  "New duel" (radio groups for whom and how long); without friends, "To your friends".
- **Leagues:** the five toggles, one polite live region with the dates, the note, the award, the standings (the own
  row marked), "Nobody to compare with yet" with "Add friends", "The one before" and "The current one".
- **More:** the feed, the progress and the settings as text only (those screens are not built), and "Log out", which
  like the dashboard's first tries to send what waits and asks "Log out anyway?" when logs still wait (a small
  `MoreViewModel` in `:app` until `:screens` has a model for this page; it is app-side logic without a test).
- **Words of slice 3:** an `Amount` is grouped for the language ("1,250" / "1.250"); a `DayMonthAndYear` is
  "22 November 2026" / "22. November 2026" in UTC; an `Ordinal` picks `leagues_ordinalOne/Two/Few/Other` by
  `android.icu.text.PluralRules` of type ORDINAL ("2nd" / "2.").
- **The invite link:** `smokedetector://invite#<code>` (an intent filter for `ACTION_VIEW`, `BROWSABLE`), handed whole to
  `AppModel.inviteLinkOpened`, once per intent: at a cold start only for a new activity not opened from the recents
  screen, and in `onNewIntent`; the intent is then marked as taken. The activity is `singleTask`, so a link tapped in
  another app reaches the running app instead of a second copy. An https App Link needs `/.well-known/assetlinks.json`
  on the web host with the app's signing certificate: a deployment item for the owner; until then only the custom scheme
  is declared, and no host is named. The link is never logged.
- **The dashboard's day receiver** is registered while the dashboard is in front only (`ON_RESUME` to `ON_PAUSE`,
  `LifecycleResumeEffect`); a day change in the background is caught by the call on resume.
- **Lint warnings left (29, 0 errors):** `UseKtx` twice (see above), `OldTargetApi` and `GradleDependency` (compileSdk 37
  is not installed here), `ObsoleteSdkInt` on `mipmap-anydpi-v26` (unneeded with minSdk 26; renaming the folder broke
  the resource merge here, so it stays), `UnusedResources` on the generated `placeholder` (removing it is a change of
  `tools/native-strings.json`), and on generated words that may not be changed here: `Typos` 18 times on the German
  "in Folge" (correct German) and `PluralsCandidate` five times (`login_lockedForEverybody`, `duels_counted_one` /
  `_other` by design, `leagues_award`, and one of slice 4). `MissingApplicationIcon` is gone (the placeholder icon).
- **The screens of slice 4:** "More" is the three links of `MoreModel` (the feed, the progress, the settings), each a
  button with its line; each screen stands right above "More", and the logout is the dashboard's only (the web has none
  on "More"; last round's `MoreViewModel` is gone). The feed shows each entry's sentence; on an own entry who reacted, on
  another's the three reactions as toggles in a group named with the entry (the emoji silent), the earned XP as a polite
  status. The progress shows the badges (earned or not in words, a gold edge only adding to them, "New", the
  celebration as one polite status, after which `celebrationShown()` is called) and the health milestones between the
  disclaimer and the sources. The settings are seven regions with their own buttons; a region that could not be loaded
  shows its problem and "Try again" only. Long choices (the time zone, the 96 quarter hours) open a dialog with a radio
  list that scrolls, the zones with a filter. `OneDecimal` is written for the language ("7.4" / "7,4" / "7").
- **The export** (final audit, J6): saved where the user picks, through the system's "save as" picker
  (`ActivityResultContracts.CreateDocument("application/json")`, suggested name `smoke-detector-data.json`). The
  launcher is registered in the activity (as the notification-permission launcher), so a rotation or leaving the
  screen does not lose the result; the export waiting in the model is taken when the result arrives. The bytes the
  server sent (`Api.downloadExport`) are written to the chosen document's stream off the main thread, then
  `handedOver()`; a cancelled picker or a failed write is `handOverFailed()`, and the export stays ready (no second
  download). The bytes are never logged. No cache file and no `FileProvider` any more: `ExportFiles.removeLeftovers`
  deletes a `cache/export` folder left by an older build, at every start, at a logout and at the deletion of the
  account.
- **The background sync's enqueue rule** (final audit): only when the app goes to the background with logs of the
  remembered account waiting, or when a sync of the dashboard ended with logs still waiting; not on every change of the
  waiting count while the app is in front.
- **Picker dialogs** (the time zone, the quarter hours) have a visible "Close" that changes nothing, besides the back
  button and a tap outside; the filter of the zones is labelled "Search".
- **Deleting the account:** `RoomLogbooks.erase` marks the account as erased (the process never opens that logbook
  again), closes and drops its database under its lock, and deletes the database file with its `-journal`, `-shm` and
  `-wal` files and the lock file Room keeps in the cache folder, whose name holds the account's id (checked afterwards; an
  `IOException` if one is left). The badges shown live with the other per-account
  notes (`<userId>.shown-badges`) and are forgotten with them. The login says the word about the deletion in the deleted
  account's language, in a polite region that was there first.
- **Notifications:** `POST_NOTIFICATIONS` is declared and asked only from the button (Android 13 and later, through the
  activity's launcher; before 13 the system switch decides; "refused for good" is noted when the system stops offering
  the question). There is no Firebase project: `NoPushTokens` says "not available", and the region says the device
  cannot get notifications yet. A tapped notification's `type` extra goes to `AppModel.openFromPush`, once per intent
  (the activity is exported, so any app could start it with that extra; the worst is opening one of the app's own
  screens, behind the app model's guards). The push memory (device id, the account that turned them on) is a file of
  its own: a logout and a deletion clear the owner through `PushDevice`; only clearing the app's data forgets the
  device id.
- **Background sync:** WorkManager 2.12.0 (`work-runtime-ktx`, the newest stable; it needs compileSdk 35 and AGP 8.6 at
  least) runs `syncInBackground` in a `CoroutineWorker`: one unique one-time request (`KEEP`: one run sends everything
  that waits and asks for a retry while anything still does; `REPLACE` would cancel a sync in the middle), only with a
  connection, retried with an exponential backoff from 30 s. It is enqueued when the dashboard says logs wait and when
  the app goes to the background with logs of the remembered account waiting (there is no "a log is left waiting" hook
  in the models), and cancelled when the account goes (logout, deletion, ended session). WorkManager starts with its
  default initializer; its own database holds no user data and is kept out of backups. The worker shows and logs
  nothing; its class keeps its name in the release build through WorkManager's own R8 rules. No periodic work: a
  one-time request with retries covers "logs left waiting" without a job every 15 minutes for ever.
- **Intents from outside (third audit):** the activity is exported, so the invite link and the push `type` extra are read
  inside a try; an extra that cannot be unparcelled (`BadParcelableException` or another `RuntimeException`) counts as
  "no link" or "no type". Each is handed to the app model at most once per intent, and an intent launched from the
  recents screen (`FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY`) hands over nothing, in `onCreate` and in `onNewIntent`.
  Nothing of an intent is logged.
- **Invite privacy:** the copied invite link is marked sensitive (`EXTRA_IS_SENSITIVE`: Android 13 and later hide it in
  the clipboard preview). The field for a friend's code uses the password keyboard with the code visible, so keyboards
  show no suggestions and learn nothing (Compose 1.11 offers no `IME_FLAG_NO_PERSONALIZED_LEARNING`; a password manager
  may offer itself there: to check on a device).
- **Erasing a logbook** (a deleted account): the database is closed first and dropped from the cache only when the close
  succeeded; a close that fails leaves the entry and the files, and the failure goes up (the account deletion goes on).
- **The screen models' logs:** `ScreensLog.logger` is set once at the start to the core's logger (Logcat in a debug
  build, nothing in release); the models report only the class name of what they caught.
- **Icon:** a placeholder adaptive icon (`mipmap-anydpi-v26`: a white detector on the brand's air green `#12A07C`, also
  the monochrome layer) until the artwork exists.
- **Not yet:** FCM, sounds and animations, and a show/hide toggle for passwords (the web has none either: a decision for
  the owner). The "+1" buttons have no spoken label of their own on purpose: what is spoken should begin with what is
  seen (WCAG 2.5.3), and "+1 Cigarette" says it.

### What is not protected, and what pins what

- **Not encrypted at rest:** the Room logbook (the logs: health data) is protected by the app's sandbox only (and kept
  out of backups and transfers). At a logout, after the logbook is cleared, the database is compacted (`VACUUM`, then a
  WAL checkpoint `TRUNCATE`) so that the deleted rows do not linger in free pages. Why not delete the file instead: the
  store stays cached for the process (one store and one sync lock per account), and a sync of that logbook may still be
  finishing; deleting the database under it would break that sync, while `VACUUM` between two transactions is safe. The
  checkpoint's answer is read: while it says "busy" it is tried again, five times with short pauses; if it stays busy the
  numbers are logged (never data) and the rows stay in the log until the next checkpoint. `PRAGMA secure_delete = ON` is
  set when Room opens the database (a callback, inside a transaction so on the writing connection; the value read back
  is checked), so deleted rows are overwritten. When an account is deleted, `RoomLogbooks.erase` deletes the
  files themselves (above). The token store is encrypted; the SharedPreferences (owed-logout note,
  the account id last signed in, the last product per account) are not.
- **The refresh token file:** a token that can never be read again (the file cut short, a tag that does not match, the
  key gone or permanently invalidated) counts as no token: the file is removed and the app starts signed out, so it
  cannot be stuck on "cannot start". A failure that may pass (the Keystore not answering) stays "cannot tell". The file
  is read through `AtomicFile`, so its backup file is honoured. What a person sees (rule of the third audit):
  **signed out, asked to log in again** (the file is removed) only when the key is gone (Keystore reset, phone restored
  from an image), cannot be recovered (`UnrecoverableKeyException`) or was permanently invalidated
  (`KeyPermanentlyInvalidatedException`), when the tag does not match (`AEADBadTagException`: damaged, or sealed under
  another key), or when the file is cut short; at that login an unusable key is replaced silently. **"Cannot start" with
  "Try again"** (the token is kept and works again once the Keystore answers) for everything else: a plain
  `InvalidKeyException`, another security exception, a locked or busy Keystore, a file that cannot be read now. The
  risk: a vendor that reports an invalidated key as a plain `InvalidKeyException` leaves its users on "cannot start"
  until they clear the app's data; one that throws `UnrecoverableKeyException` for a passing problem early after a boot
  signs a person out who did not need to be.
- **A logout whose token cannot be removed** stays noted as owed: the next start delivers it again (the server answers
  204 for a token it no longer knows) and tries to remove the token once more.
- **`okhttp3.internal` imports pin OkHttp:** `SendOnce` (in `:core`) uses `ConnectionShutdownException`,
  `StreamResetException` and `ErrorCode` from `okhttp3.internal.http2`, which are not public API. Moving to another
  OkHttp version (5.x in particular) means checking them again.
- **IPv6 loopback is not accepted** as a development address: `http://[::1]` is refused; only `localhost`,
  `127.0.0.1` and `10.0.2.2` take plain http.

### What ran on an emulator

On 16 December 2026, debug builds on Android 16 (API 36) and Android 12 (API 31), 1080 x 2400, against the local server.
"Test" is `app/src/androidTest`; "by hand" is `adb` with the server's numbers compared before and after.

| What | How | Result |
|---|---|---|
| Register with the three consents, confirm the mail (through the API, as the web page does), onboarding, check-in, delete the account | test | as it should be |
| Log, "Undo", "Something else"; logs made without a connection wait and go out without a tap | test | as it should be |
| Login, a wrong password, logout, logout with logs waiting | test | as it should be |
| Friends, a duel, the leagues, the feed and the progress (their empty states), each part of the settings | test | as it should be |
| German for the whole app at once and back; plurals, grouped numbers, dates, ranks | test | as it should be |
| The export: the file holds the server's JSON, a cancelled picker keeps it ready | test | as it should be |
| The export with the process killed while the picker is open | by hand | no file, nothing said, no `cache/export` |
| The invite link: cold, running, signed out, over a half-typed registration, twice, a second code over an open question | test, by hand | asked first, nothing sent by itself |
| A tapped notification (`--es type`): cold, at the offline start, signed out, an unknown type | test, by hand | its screen, or nothing |
| The background sync: logs waiting, the app swiped away, the connection back | by hand | the log was on the server within 5 s |
| What is left on the device after a logout, a deletion, "clear storage" | test, by hand | no token; after a deletion no file or key with the account's id |
| Signed in after a restart of the device | by hand | still signed in (Android 12) |
| Process death in the background with a half-typed form | by hand | a clean start, the typed words are lost (on purpose) |
| A rotation while a login, a profile save, a log and its undo are busy (network slowed to 3 s) | by hand | done once each, the answer is shown |
| The date and the time zone changed, in front and in the background | by hand | in front one question to the server each time; the zone changed in the background: none until the app comes back; the device's clock changes no count |
| No picture in the recents screen, no screenshot | test, by hand | black and blank; the system's settings app is readable in the same way |
| The notification permission: no question on Android 12, none before the button on Android 16 | by hand | none on either; the settings say the device cannot get notifications yet |
| Every screen in light and dark, English and German, at 100 % and 200 % font | 238 pictures, looked at | nothing cut off after the fixes |
| Compose's accessibility checks (names, sizes, contrast) on every screen; the focus | test (Android 16) | as it should be |
| A 720 x 1280 screen: all five tabs open | by hand | as it should be |
| Logcat during logins, logs and saves | by hand | no token, password or address |

Found there and fixed: the app died at every start (a regular expression that Android's engine refuses); below Android 13
an invite link crashed it (a method of Java 10); dialogs, chips and the progress bar had Material's purple; at 200 %
"Freunde" was cut and words broke without a hyphen; a deleted account left a lock file with its id in the cache folder.

### What I expect to misbehave on a device (unverified)

What an emulator could show is in the table above; this is what is left.

- The Keystore: after a key loss, and on devices whose Keystore fails now and then (some older Samsungs): "cannot tell"
  at the start.
- Autofill with a password manager (it varies by maker and Android version); TalkBack's reading of headings, errors,
  live regions, radio and checkbox rows.
- Networks that are never validated (some company Wi-Fi): "the connection is back" may come late or never, and the
  offline start then needs "Try again".
- The first start: "came to the front" fires too, so one extra sync.
- From the audit: the stale-connection probe of `SendOnce` on a real TLS
  socket (the tests use plain HTTP; a read with a limit of 1 ms on an `SSLSocket` is expected to behave the same, and
  is unverified); TalkBack's voice with the per-account language (the composition's locale changes the words, maybe not
  the voice).
- Android 8 to 11, 13 to 15: not run (Android 12 and 16 were).
- R8's shrunk release app as a whole (only the R8 step ran: a release build talks https only, and there is no https test
  server); a real midnight with the app open (only the clock was set); the `VACUUM` at logout on a large logbook (it
  holds the store's lock while it runs).

## First run on a real phone (checklist for the owner)

One ordered list for the first run of the debug build on a real phone, against a local server (the debug build talks to
`http://10.0.2.2:8080/api/v1`; on a real phone give it the computer's address with
`-Psmokedetector.apiBaseUrl=http://<address>:8080/api/v1` only if that address is allowed: the core takes plain http
for `localhost`, `127.0.0.1` and `10.0.2.2` only, so `adb reverse tcp:8080 tcp:8080` with `http://127.0.0.1:8080` is
the simple way). The detailed hand checks of each slice are in its section; this list is the order to go through them.
Most of it ran on an emulator already ("What ran on an emulator"). Only a real phone can show: steps 1 (the icon), 3
(TalkBack), 5 (Doze), 6 (the maker's Keystore), 8 (two phones), 14 (a password manager), 16 and 18 to 20.

1. Install the debug build (`./gradlew :app:installDebug`). The launcher icon (round and themed) and the name.
2. Register in the app; the confirmation mail's link opens the web page; confirm there; log in in the app.
3. Onboarding: the plan, the disclaimer, the number keyboard. TalkBack on for this and every later step once.
4. The dashboard: log, undo, "Something else", the count read as a whole. Flight mode: log, then back online: sent
   without a tap. The check-in and its words.
5. With logs waiting in flight mode, send the app to the background and swipe it away in the recents screen (not "Force
   stop": that also stops scheduled work), turn flight mode off, wait (Doze may delay it; `adb shell cmd jobscheduler
   run -f org.smokedetector.app <job id>` runs the worker at once, the id from `adb shell dumpsys jobscheduler`): the
   logs reach the server without opening the app (WorkManager). Nothing in logcat
   (`adb logcat | grep -i -E 'token|password'`).
6. Restart the app and the phone: still signed in (the Keystore token). Then "clear storage": signed out, nothing left.
7. Offline start: flight mode, cold start: only "+1" and undo, nothing of the account shown.
8. Friends with a second account on another phone: the invite link `smokedetector://invite#<code>` (from the share
   sheet), the question before the request, nudges; a duel; the leagues.
9. "More": the feed (reactions), the progress (badges, milestones), the settings: German and the whole app switches at
   once; the time zone with its filter and "Use this device's time zone"; the plan; privacy; the notification
   settings.
10. Notifications on this device: without Firebase the region says the device cannot get notifications yet, and no
    system question appears.
11. The export: "Download" opens the system's "save as" picker; save to Downloads and open the file: it is the JSON the
    server sent. Cancel the picker once: the export stays ready, no second download. Kill the process while the picker
    is open (`adb shell am kill org.smokedetector.app` after sending the app to the background): coming back, nothing
    is written and nothing is said falsely. `adb shell run-as org.smokedetector.app ls cache/` shows no `export`
    folder (older builds' leftovers are removed at the start).
12. The recents screen shows no picture of the app (`FLAG_SECURE`); screenshots are refused.
13. Log out with logs waiting: the question; "Log out anyway": nothing is sent afterwards, and a second account on the
    same phone sees nothing of the first. Log in again (the next step needs a signed-in account).
14. Delete the account with the password (watch whether a password manager offers itself on that field): the login says
    so in the account's language; `run-as … ls databases/` lists no logbook of that id (nor its `-wal`, `-shm`,
    `-journal`); `run-as … ls no_backup/` has no `refresh-token`; both preference files hold no key of that id
    (`shared_prefs/smoke-detector-account-data.xml`, and the push memory, whose device id stays by design);
    `cache/export` does not exist.
15. A notification tap without Firebase, by hand: `adb shell am start -n org.smokedetector.app/.MainActivity --es type
    duel_result` at a cold start signed in (the duels open once the account is loaded, never the login in between),
    while offline (nothing changes) and signed out (the login, the target dropped); once more with a foreign extra
    (`--es type nonsense`, and an extra of another type) that opens nothing.
16. The notification permission on one Android 12 phone (no question: the system switch decides) and one Android 13+
    phone (the question only after the button; "refused for good" is only seen after the second refusal).
17. 200 % font and a narrow phone on every screen; the back button through every screen.
18. A release build (`-Psmokedetector.releaseApiBaseUrl=…`, R8 on): open every screen once, and let the background
    worker run once (`adb shell cmd jobscheduler run …` as in step 5): only the R8 step ran here.
19. **Needs Firebase (an owner decision):** create the Firebase project, add `google-services.json`, the Google services
    plugin, `firebase-messaging` and a `FirebaseMessagingService` (`onNewToken` → `PushDevice.tokenChanged()`; a tap →
    `MainActivity` with the extra `type`), replace `NoPushTokens` (see its NOTE), and give the server its FCM
    credentials. Then: the Android 13+ question only after the button; "Don't allow" twice gives "denied"; a
    notification of each type; a tap from a cold start and while running; nothing after a logout or a deletion; a
    second account inherits nothing; a token renewal is registered again.
20. **Needs the web host (an owner decision):** an https App Link for invites needs `/.well-known/assetlinks.json` with
    the app's signing certificate; until then only the custom scheme works.

## State of the core

What is built, and the decisions the tests do not pin down:

- **Transport** (`api/Transport.kt`): one OkHttp client per process (`createServices`), derived with `newBuilder()` so
  the session and every API share one connection pool. No redirect is followed, no cookie jar, no cache. The time limit
  is OkHttp's call timeout per request (plus a margin of 1 s as a guard of its own); the socket limits are off. A
  network error says whether the connection failed or the time limit ran out (`NetworkError.kind`).
- **No silent repeat:** OkHttp's `retryOnConnectionFailure` stays **on**, because switched off it also stops OkHttp
  from trying the next address of a host whose connection cannot be made, and after one lost answer OkHttp marks the
  address that worked as failed (found by the lost-refresh tests: the retry went to `::1` and was refused). Instead a
  network interceptor (`SendOnce`) decides, and its KDoc lists exactly what goes out twice:
  - **Sent again:** an attempt whose connection could not be made (the interceptor is not even reached); an attempt on
    a pooled HTTP/1 connection the server had closed while it sat idle, found before the request is written by a read
    with a limit of 1 ms that sees the end of the stream (OkHttp's own check looks at the socket only after 10 s of
    idleness); on HTTP/2, an attempt OkHttp reports as never started on the server (`ConnectionShutdownException`,
    `REFUSED_STREAM`); and once after a 408 or a 503 with `Retry-After: 0`, where the server's answer says it did not
    act on the first.
  - **Never sent again:** anything else that failed after it went out on a connection, also on a pooled connection the
    server closes only after it read the request (MockWebServer's `DISCONNECT_AFTER_REQUEST`), and an answer that broke
    off. The second attempt fails with a `ProtocolException`, the one failure OkHttp never repeats.
- **Base URL:** `https://`, or plain `http://` to `localhost`, `127.0.0.1` or `10.0.2.2` with or without a port, without
  a user in the URL; checked when the session, the API or the services are made.
- **Answers over 1 MiB** (`MAX_ANSWER_BYTES`) are not read: at most that much plus one byte is read before the call
  fails as `unexpected_response`.
- **Session** (`session/HttpSession.kt`): the state in memory is guarded by a monitor (the getters are not `suspend`,
  a logout forgets the token before anything is awaited); the token store and the flags are written only under one
  `Mutex`, each write after checking that its session still counts (the generation, or the ticket of a login: of two
  logins at once the one started last wins, and a logout or `end` cuts off every login started before it). The refresh
  runs in a scope of the session (`SupervisorJob` + `Dispatchers.IO`), not in its caller: once sent, its rotated token
  must be stored even when the caller is gone. A logout is noted as owed **before** it is sent, so an app killed in the
  middle still delivers it; when the note cannot be written and the logout was not delivered, the refresh token is
  removed instead (also when its token cannot even be read). A login answer that arrives too late signs nobody in, and
  its caller gets a `CancellationException`, as on iOS. Over an owed logout, a login clears the note **before** it
  writes its token (a note that cannot be cleared makes the login fail; a token that cannot be written sets the note
  again). At the start, the owed logout reads its token and checks the generation in one step under the storage lock,
  so a login adopted in between is left alone. A listener that throws is logged by its class name and breaks nothing.
  `writeHeldToken()` writes a rotated token the store could not take; every API request calls it first.
- **Logbook** (`logging/StoreLogbook.kt`): `LogbookStore` got a `syncLock` (a `Mutex`): two logbooks over one store
  object take turns on it, so the app must keep one store object per user and process. A sync runs in a scope of the
  logbook, shared by overlapping callers. `InMemoryLogbookStore` works on a copy per transaction, so a transaction that
  throws changes nothing (as Room's would); its seq never goes back, also not after `clear`. The store keeps an epoch
  that `clear` raises: a sync reads it with its batch and writes the answer back only while the epoch is unchanged, so
  a `clear` through another logbook keeps that answer out. A refusal of an item removed or corrected while its batch was
  in the air is not kept (the user deleted it or sees the new version).
- **Auto sync**: one job, a child of the given scope; the collectors subscribe before `startAutoSync` returns; each sync
  is a child of the collector that started it.
- **The auto sync tests** were rewritten by their author (they run what is due after each trigger) and pass.

## State of the screens

- **Final audit of slice 4 (built):** a tapped notification that arrives while the start is still loading the account
  waits and opens once the account is loaded (never the login in between); if nobody turns out to be signed in it is
  dropped and the login shown; at the offline start and at "cannot start" it changes nothing. A session that ends by
  itself (a refused renewal, `Session.end()`) ends this device's push registration at once: the token is deleted and
  the owner forgotten, with no request, and the logs that wait stay. Profile and plan saves are not cut by closing the
  settings (`ATOMIC` + `NonCancellable`, like the dashboard's +1): their answer still becomes the app's account, and the
  closed screen shows nothing. The plan form follows a plan from elsewhere only when goal, target, pace or product
  changed; the profile form follows the fields it has not edited. The export is the server's bytes unchanged
  (`Api.downloadExport`), saved through the system's "save as" picker; a cancelled picker keeps it ready, without a
  second download and without a word (the model cannot tell a cancel from a failed write). The first load of friends
  and duels never stays "Loading". The saved export's sentence says "Your data was saved as a file."
  (`settings_data_handedOver` in `tools/native-strings.json`).

- **Third audit (built):** closing the dashboard (a switch of tab) is no logout: a +1 or a product write still running
  is finished and kept (the work starts even when the model is closed first, its writes run `NonCancellable`), and only
  a real logout undoes a late write. An answer dropped as older does not count as loaded. The day a sync's answer brings
  for today is shown also when a later batch found no connection. Invite links, leagues, duels' day tables and printed
  views as in slice 3 ("After the third audit"). Every model's `CoroutineExceptionHandler` reports to `ScreensLog`
  (the app sets its `CoreLogger`) by class name only.

- **One `Problems.kt`** ports the web's `problems.ts`: the words for a failure by status, type and field code, never the
  server's text. Anything that is not a failure of a request (the device storage) is "something unexpected".
- **`AppModel`:** its state (route, account, language, offline start, the back stack) changes under a plain monitor,
  because the session calls its listener synchronously; the start, the retries and the load of the account after a
  login take turns on a `Mutex`. The session generation the last of them dealt with is remembered, so the listener's
  load after a login runs, and the one the start's own restore sets off finds nothing to do. A session that ends while
  a screen of an account is shown leads to the login at once (in the listener); on the guest screens it changes nothing
  (so the back stack of login, registration and "forgot password" survives). The back stack holds the guest screens
  only; opening a screen that is in the stack already goes back to it.
- **Retrying:** a session already signed in is not restored again (after `GET /me` failed, "Try again" only loads the
  account). From the offline start, any failure other than no connection is "cannot start".
- **Actions:** each model sets a flag before it launches the work, so a second tap while the answer is on its way sends
  nothing. A login whose answer is dropped (the core's `CancellationException`) is taken as "nothing happened" unless the
  screen's scope itself was cancelled.
- **The audit of slice 1** (`AccountAuditTest`, built): a saved plan or an account answer that arrives after the
  session ended or changed owner is dropped; the account id is written, then the session is looked at again and the id
  removed when it is no longer the same session (a logout while it was being written); a failing `GET /me` after a
  sign-out changes nothing; the offline start only when the session's `userId()` is unknown or the remembered one.
  The remembered id is overwritten with the session's account after a failed load whose account is known (decided
  *after* the offer, so this visit offers nothing for it; it closes the gap a failed forget leaves for a later start),
  and after every successful load; the coordinator asked for "as soon as a login is known", which would have offered
  the offline start to that account in the same visit, against the test. The registration sends nothing without the
  texts in force; the states print no password, address or name; the password is emptied after a login, after a
  refusal and after the server refused the password field, and kept when the request can simply be sent again; an
  absurdly large target is "below the baseline"; a second "Log out" joins the first.
- **Unsure, decided here:** addresses and display names are sent trimmed, passwords as typed; a consent version the
  server does not name at all counts as "outdated"; "offer the confirmation link" stays on for the rest of the visit
  once a login was refused; after the registration's 202 the address shown is the trimmed one.

## What to check on a real device

The JVM tests cannot see these; check them on a phone (an emulator is not enough for the first two) once the core and
the Android parts are built:

- The refresh token survives a restart of the app and of the phone, and is gone after logout, after the account was
  deleted, and after "clear storage" of the app. It is not in a backup or a device transfer (`allowBackup="false"`, data
  extraction rules) and not readable without root (AES-GCM under a key in the Android Keystore,
  `noBackupFilesDir/refresh-token`).
- A Keystore whose key is gone or unusable for good (reset, phone restored from an image) loses the token: the app
  starts signed out and offers the login, and the logs stay. A Keystore that does not answer for the moment makes the
  token store fail: the app must say "cannot tell" (and "Try again" must work once it answers), never lose logs.
- Flight mode while logging, then back online: the outbox goes out once, nothing twice (check the day count on the
  server), also when the app was killed in between (the WorkManager sync sends it; Doze may delay it).
- A refresh while the connection drops (lift, train): the user stays signed in afterwards.
- A captive portal Wi-Fi (hotel, train): logging works offline, a logout there stays owed and is delivered later.
- Logcat shows no token, no refresh token and no password at any log level (`adb logcat | grep -i -E 'token|password'`).
- Two accounts on one phone, one after the other: the second never sees or sends the first one's pending logs.

## Second audit (built)

Two audits of the built core (Sonnet and Copilot) found behaviour that is wrong or untested. The tests are in
`SessionSecondAuditTest.kt`, `BaseUrlTest.kt`, and at the end of `ApiTest.kt` and `LogbookTest.kt` (23 runs); the code
now meets them (see "State of the core" for how). In short:

- At the start, a login adopted between the check of an owed logout and the reading of its token is left alone: its
  token never goes to `/auth/logout`.
- `clear` through one logbook keeps the answer of another logbook's sync over the same store out of the cleared store
  (the store keeps an epoch that `clear` raises, `LogbookTransaction.epoch()`).
- A login over an owed logout whose note cannot be cleared fails (the note is cleared before the new token is written),
  so no later refresh or start logs the new login out.
- A listener that throws breaks nothing; its exception goes to the logger by class name only.
- The base URL must be https, except plain http to `localhost`, `127.0.0.1` and `10.0.2.2`, each with or without a port
  (`IllegalArgumentException` when the session, the API or the services are made). The fake server uses
  `http://127.0.0.1:<port>`.
- A logout whose token cannot be read and whose note cannot be written still removes the token.
- A rotated token the store could not take is written before the next API request (`Session.writeHeldToken()`).
- A rejection for an item removed or corrected while its batch was in the air is not kept.
- An answer larger than 1 MiB (`MAX_ANSWER_BYTES`) is `unexpected_response`.
- A request that failed on a stale pooled connection (closed by the server while idle, and the server saw nothing of it)
  goes out on a fresh connection. A refresh that OkHttp repeats after 408 or 503 with `Retry-After: 0` ends signed in
  with the right token (this one passes: it documents what OkHttp still repeats).
- A login or confirmation whose answer is dropped throws `CancellationException` to its caller (as on iOS). The three
  tests in `SessionNativeTest.kt` about late and concurrent logins now expect it.


## The screens, slice 2: the dashboard (built)

**State:** built: all of its tests pass (with the audit of slice 1, `:screens:test` runs 197 tests). How the model
keeps its state: `DashboardModel.kt` (its fields under one monitor, the whole state built from them in one step, its
work in a child job of the caller's scope that `close()` cancels, the syncs of the dashboard one at a time, and the
core's `startAutoSync` whose first run is part of `start()`). New in `:screens`:
`DashboardContract.kt` (the contract shapes of `GET /me/dashboard`, `GET /days`, `POST /days/{date}/check-in`,
`GET /nudges`; `Day` is the core's), `DashboardModel.kt` (`DashboardModel`, its `DashboardState`, `Celebration`,
`OpenDay`, `RejectionNote`, `ProgressView`, `DayEventType`, `DayAndMonth`, `LastProductStore`), and at the end of
existing files, each in one block marked "slice 2": the keys in `Text.kt` (`StringKey`, `PluralKey`),
`AppModel.dashboard(scope, triggers, lastProduct)`, a note in `Route.kt`, the app-only word in
`tools/native-strings.json`. Tests in `screens/src/test/.../Dashboard*Test.kt`, `StreakHintTest.kt` and
`testing/Dashboard.kt`.

### Design

- **`Route.Home` is the dashboard.** The UI makes it with `AppModel.dashboard(viewModelScope, triggers, lastProduct)`
  when it shows `Route.Home`, calls `start()`, and `close()` when the screen goes (nothing is sent or asked after it).
  Its logout is `AppModel.logOut`, its `plan_required` (of the dashboard or of a check-in) is
  `AppModel.accountHasNoPlan`. Every request goes through `services.apiFor(me.id)`.
- **The auto sync is the core's** (`startAutoSync` on `SyncTriggers`): it sends the outbox when the dashboard opens
  (also the logs the offline start left for the account), when the connection comes back and when the app comes to
  the front. Coming to the front also loads the dashboard and the nudges again (the web's `visibilitychange`).
- **A day change while the app is open:** the UI calls `dayMayHaveChanged()` on `ACTION_DATE_CHANGED`,
  `ACTION_TIME_CHANGED`, `ACTION_TIMEZONE_CHANGED` and on resume. The device's clock decides nothing: the dashboard is
  asked again, and only a new date in the server's answer moves "today", "yesterday", the days asked for under "Still
  open" and the nudges (dropped in the same change of the state). The web leaves this as a known limit ("a tab left
  open over midnight shows the day before").
- **Texts:** everything that changes is a key with its arguments (the count, what is left, waiting logs, the refused
  logs, the nudges, the open days, the celebration's lines, the streaks, the question before logging out). A day is
  the argument `DayAndMonth(date)`, which the UI writes as the web's `dayAndMonth` does: "30 November" (British order)
  and "30. November", in UTC. Numbers that are not inside a sentence (XP, level, freezes, the XP bar) are the UI's to
  format for the language ("12.500"); `progress_toNextLevelValue` takes them as formatted text, like the web.
- **Celebration:** `Celebration.events` are the known events in the order of the answer, for the UI to play the sound
  and the haptics of each (FR-GAME-06; simplified with reduced motion); `lines` are their words, plus the streak hint
  at the end when it applies. An event this version does not know is left out of both.
- **The product logged last** is kept per account behind `LastProductStore` (SharedPreferences in `:app`); the app's
  `AccountDeviceData.forget` must forget it too at a logout. Without one kept, the big button is the plan's product.
- **The question before logging out** is a state (`logoutQuestion`), answered with `stayLoggedIn()` (also the back
  button) or `logOutAnyway()`.

Where the app does what the web does not (decided for this slice):

- *"This browser does not let the app keep your logs. Is it in private mode?"* (`dashboard.noStorage`): a phone has no
  private mode; when the logbook cannot be opened or written (storage broken or full) the app says
  `dashboard_cannotKeepLogs`, "The app cannot keep your logs on this device right now. Is its storage full?" (app-only
  key, German of its own).
- *Another account in another tab:* a phone has no tabs; the guard is the same (`apiFor` refuses another user's token,
  the logs wait for their account). The web's part "the tab becomes Bob's" is the login of this app, which `AppModel`
  already follows.
- *Numbers inside sentences:* the web writes `{{count, number}}` with grouping ("1,000 days"); Android's `%1$d` has
  none. No count of the dashboard's sentences comes near 1,000 in practice (streak days, levels), so the web's words
  are kept and no app-only key was added.

### The tests, ported from the web

| Web test file | Kotlin test file | Web tests | Ported | Adapted | Dropped | New |
|---|---|---|---|---|---|---|
| `web/src/app/dashboard.test.tsx` | `DashboardTest.kt` | 40 (two with 5 cases) | 28 | 12 | 0 | 0 |
| `web/src/app/dashboard.audit.test.tsx` | `DashboardAuditTest.kt` | 11 (one with 2 cases) | 5 | 3 | 3 | 0 |
| `web/src/app/streak-hint.test.tsx` | `StreakHintTest.kt` | 4 | 3 | 1 | 0 | 0 |
| `web/src/app/nudges.test.tsx` (dashboard part, "who nudged the user") | `DashboardNudgesTest.kt` | 6 | 6 | 0 | 0 | 0 |
| `web/src/app/social.audit.test.tsx` (dashboard part) | `DashboardNudgesTest.kt` | 2 | 1 | 1 | 0 | 0 |
| — | `DashboardNativeTest.kt` | — | — | — | — | 5 |
| — | `DashboardStringsTest.kt` | — | — | — | — | 2 |

67 new tests, 76 runs. The rest of `nudges.test.tsx` (nudging a friend) and of `social.audit.test.tsx` (the feed)
belong to later slices.

Dropped, with the reason (all three are the UI's, in the hand checks below):

- *audit:* "NFR-09: the count is read out when it changes, as a whole" (a live region; the model gives the count as one
  text), "NFR-09: taking a log back leaves the focus on the big button", "NFR-09: the question before logging out keeps
  the keyboard inside, and gives the focus back" (a dialog; that staying keeps the session is in `DashboardTest`).

Adapted (same meaning, the native counterpart checked):

- *dashboard:* "shows today's count…": the heading and the window title are the UI's static words. The `online` event
  is `SyncTriggers.connectionBack` ("without a connection the log counts…", "a log whose sending failed is taken
  back…", "…asks first, and staying keeps them"), `visibilitychange` is `cameToFront` ("coming back to the app loads
  the day again"). "The app is opened the next time" is a closed dashboard and a new `AppModel` on the same device
  ("another product…", "a log that could not be sent goes out…", "the explanation stays… over a restart", "Log out
  anyway"). The modal question is `logoutQuestion` ("…asks first…", "Log out anyway"). "Done for today… shows what it
  gives" also checks the order of `Celebration.events` (sound and haptics). "The list of products… can be closed":
  `aria-expanded` is `productsOpen`. "In German": the words of `values-de` for the keys; "12.500" is the UI's.
- *audit:* "Escape closes the list" is `closeProducts()` (the back button, or Escape on a keyboard). "Somebody else
  signed in in another tab" is the session's token becoming another account's (see above). "A browser that keeps no
  data" is a logbook that cannot be opened, with the app's words.
- *streak hint:* "in the region that is read out" is the celebration's last line.
- *social audit:* "coming back to the app asks for the nudges again": `cameToFront`. (The other one is ported as is,
  and also requires that the old nudges go in the same change of the state as the new day.)

New:

- `DashboardNativeTest`: the offline start's logs are sent when the dashboard of the same account opens (moved here
  from `OfflineStartTest`, where the logs only wait); `dayMayHaveChanged` with a new date of the server (its earlier
  days, "yesterday" and nudges) and with the same date (the device's clock decides nothing); a closed dashboard sends
  and asks nothing; the dashboard's own `409 plan_required` leads to the onboarding (the counterpart of the
  `OnboardingTest` that calls `accountHasNoPlan` itself).
- `DashboardStringsTest`: the app-only word in German of its own; the hint about an earlier open day names the day
  twice in English and once in German, as the web does.

### What only a person with a device can check for the dashboard

- TalkBack: the count ("3 of 5") is one polite live region, read as a whole and the same node across changes; "N logs
  waiting to be sent" and the refused logs are polite, never alerts; the celebration "Checked in" is a status that
  reads its lines; "Still open", "Nudges" and "Your progress" are headed sections; the XP bar says "40 of 150 XP"; each
  "Check in …" button names its day.
- The focus: after a product is chosen from the list and after "Undo", on the big "+1" button; back on "Something
  else" when the list is closed with the back button; the question "Log out anyway?" is a modal dialog (focus on "Stay
  logged in", back closes it, the focus goes back to "Log out").
- Celebrations: each event of a check-in plays its sound and haptics in order (FR-GAME-06), simplified with "remove
  animations"; a log plays the subtle one; going over the limit plays nothing negative (FR-LOG-06).
- Numbers and dates: XP "12,500" / "12.500", the day as "30 November" / "30. November" in both languages.
- Font scaling up to 200 % and a narrow phone: the big "+1" and the count fit, the product list scrolls, buttons at
  least 48 dp; the log buttons are disabled while a logout is under way.
- A day change with the app open (set the clock past midnight, or wait for it): the dashboard asks the server, and
  shows the new day only once the server's today is the new date; yesterday's nudges are gone.
- Flight mode: logging counts at once and waits; turning it off sends without a tap; "Log out" with logs waiting asks
  first.

## The screens, slice 3: friends, duels, leagues and the main menu (built)

**State:** built. With slices 1 and 2, `./gradlew :screens:test` has 386 test runs, and all pass but one:
`SocialNativeTest` *HLD 4-7 no id of a person or a duel is ever in a URL - they travel in the body* expects 4 POSTs, but
the start of `signedIn()` restores the session with `POST /auth/refresh`, which the fake server records too: 5. The fix
belongs in the test (expect 5, or count the POSTs outside `/auth/`); until then its check of the URLs never runs. By
construction no id goes into a URL: every id travels in the body. How slice 3 is built:

- **The main menu** is in `AppModel`: `openMain` shows `[Home]` for "Today" and `[Home, that screen]` for any other
  entry; `mainTab` follows the route on every change of the stack; the guards are those of `open`.
- **The invite link** is held in `AppModel`'s memory with the account it belongs to (the one loaded when the link was
  opened, or whoever signs in next when nobody was). A logout, an ended session or another account drops it (the
  session's user listener and the change of the account both check). `loginNote` says why the login comes first while a
  link waits. When an account with a plan is loaded or saves its plan while a link waits, the app opens at
  `[Home, Friends]`. The friends model takes the invite once (through the app, never under its own lock) and, once its
  lists are loaded, asks first (`FriendsQuestionKind.Invite`); it also listens to `heldInvite`, so a link that arrives
  while the screen is shown is asked about then. The same link again while its question is open, or while its request
  is on its way, opens no second question.
- **Each screen model** keeps its fields under one monitor and builds the whole state from them in one step; its work
  runs in a child job of the caller's scope that `close()` cancels; every request goes through `services.apiFor(me.id)`;
  failures become words (`explainFriends`, `explainNudge`, `explainDuels`, `explainLeagues` in `Problems.kt`). Friends and
  duels change one thing at a time (another action meanwhile does nothing; nothing starts while a question is open); a
  load's answer is shown only when it is the newest and no change came while it was on its way (the web's `newest` and
  `changes`). Leagues show only the answer (or the failure) of the question asked last. Lock order: no model calls the
  session, a store or another model under its own monitor (the friends model calls `AppModel.takeInvite` only outside
  it; `AppModel` changes only its fields inside its listeners).
- **Privacy by construction:** an answer is mapped at once to the views the screen shows, and the contract classes are
  never kept. The friends screen holds no time of anything; a running duel holds only who is ahead and the friend's
  counted days (a challenge to the user: the day until which it can be answered, in the account's time zone); a running
  league holds no rank and no percentage of a friend, even when the server sends one. States print keys, counts and
  flags only.
- **Decided here:** after a block the reloaded lists never bring the blocked person back (fitted to a test; on a real
  server a blocked person is in no other list); the invite question opens only after the lists loaded, and a failed
  load keeps the invite held until "Try again" works; a screen closed while the invite question is open drops the
  invite (it was taken once); a typed code that was sent empties the field, a link's code that was not sent is put
  into it, and a 422 on `code` is "format" for a typed code and "the link is not complete" for a link; friends keep the
  server's order on load and are sorted by name (ignoring case and accents) only when an accepted friend is put in;
  duels with a status this version does not know are left out, an unknown outcome is a draw (as on the web), an unknown
  day level is "still open"; "The one before" and "The current one" are offered only with an answer; the period before
  is worked out from `startsOn` alone (the ISO week with its ISO year, month, quarter, half-year).
- **After the third audit:** while an invite question is open, any further link (the same one, or another code from
  another app) is taken and dropped: the question and the code sent on "yes" stay the first ones. Signed out, a link
  leaves the screen shown (login, registration, "forgot password") alone; the invite is held and the login says why once
  it is shown. `heldInvite` and `loginNote` are never published under the app's lock: they are decided under it and
  published after it, one publisher at a time and always the newest decision, never waiting (a draining publisher on an
  `AtomicInteger`); changes made in the session's listeners are published through the app's scope. A league load that
  ends with neither an answer nor an error shows "something unexpected" with "Try again". After the duels load again,
  an open days table is loaded anew (closed if that fails) and the table of a duel that is gone is dropped. The views
  print no code, link, id or name.
- **Risks left:** when the friends screen's scope is `Dispatchers.Main.immediate` (a `viewModelScope`) and the link
  arrives on the main thread, the invite question is asked inline (the collector runs right where `heldInvite` is
  published); on any other dispatcher a moment later. An invite taken just as the screen closes is lost. While another
  thread is publishing, a caller of `inviteLinkOpened` may return a moment before its value shows in `heldInvite`. (The
  friends and duels screens' first load that ends with neither an answer nor an error no longer stays "Loading": fixed
  in the final audit as for the leagues.)

New in `:screens` for slice 3: `SocialContract.kt` (the
contract shapes of `/me/invite`, `/friends…`, `/friends/nudge`, `/friends/block`, `/friends/unblock`,
`/friends/blocked`, `/duels…`, `/leagues`, `/leagues/xp`), `Social.kt` (`Amount`, `DayMonthAndYear`, `Ordinal`,
`MainTab`, `HeldInvite`, `BadgeKey`, `HealthMilestoneKey`), `FriendsModel.kt`, `DuelsModel.kt`, `LeaguesModel.kt` (the
models with their states), and in marked "slice 3" blocks of existing files: the keys in `Text.kt`, `Route.Friends`,
`Duels`, `Leagues`, `More` and a note in `Route.kt`, in `AppModel` `mainTab`, `openMain`, `friends`, `duels`, `leagues`,
`inviteLinkOpened`, `heldInvite`, `loginNote`; three app-only words in `tools/native-strings.json`; the `%` rule in
`tools/gen_strings.py` with its test `tools/test_gen_strings.py`.

**In `:app`** (done, see "The app"): the words of every new key, the screens, the main menu, the `Ordinal`, `Amount` and
`DayMonthAndYear` arguments, and the invite link. Changed from the plan above: the app declares the custom scheme
`smokedetector://invite` only, not an https App Link: verifying an App Link needs `/.well-known/assetlinks.json` on the
web host with the app's signing certificate, a deployment change (a hot zone) for the owner to decide; no host is named
in the app. `AppModel.inviteLinkOpened`'s KDoc still speaks of the https link.

### Design

- **The main menu** is `AppModel.openMain(MainTab)`: "Today" is `Route.Home` alone, every other entry stands right above
  it, so the back button goes from any entry to "Today" and from there out of the app (Android's bottom navigation).
  `mainTab` is the entry of the screen shown, `null` where there is no menu. The guards hold (signed out: the login;
  without a plan: the onboarding).
- **One model per screen**, made by `AppModel` for the account loaded, as the dashboard: state in a `StateFlow`, every
  action returns its `Job`, one change at a time for the friends and the duels screens (`working`, `locked`; another
  action meanwhile does nothing), questions as state (`FriendsState.question`, answered with `keep` (also the back
  button) or `confirm`). Statuses after a change ("request sent", "removed", "new code", "challenged", …) are the
  state's `status` (a live notice), refusals its `message`.
- **What a state holds of another user** is what the screen may show, and no more (HLD §4.7 to §4.9): no time of
  anything on the friends screen; of a running duel only who is ahead and the friend's counted days; of a running
  league no rank and no percentage of a friend, even when the server sends one. The contract classes keep what the
  server sends; the states are view classes built from them.
- **Words:** numbers a user reads that pass a thousand (XP) are an `Amount` the UI groups for its language ("1,250" /
  "1.250"), as the web groups them; counts inside sentences stay `%d`. A rank in the award is an `Ordinal`: the UI picks
  `leagues_ordinalOne/Two/Few/Other` by `android.icu.text.PluralRules` of type ORDINAL for its language (the web's
  `Intl.PluralRules`; German has "other" only: "2."). Dates with a year are `DayMonthAndYear`; `periodEnds` (the start
  with its year only when the years differ) is the model's. `duels.counted` is the one plural with a name in it:
  `Text.Plural` carries the count alone, so it is two strings (`duels_counted_one`, `_other`) chosen by `count == 1`, the
  rule of English and German. "You can answer until …" is the day of `expiresAt` in the account's time zone.
- **A bare `%`** ("40 % less"): the generator writes `%%` into a text with arguments (formatted, the UI's `%` again);
  a text without arguments and with a `%` stops the generator, because it would be shown as it is (or taken by aapt for
  a broken placeholder). `tools/test_gen_strings.py` checks both; `SocialStringsTest` the result.

Where the app does what the web does not (decided for this slice):

- **The invite link.** The web reads `/invite#<code>` from its address; the app receives the link (`inviteLinkOpened`).
  Any app or web page can fire the app's link, so a friend request from a link is never sent without the user's yes:
  the friends screen asks "Send a friend request with this invite code?" (`friends_confirmInvite`, app-only words,
  English and German), sends on "Send the request", drops the invite on "Do not send". A code the user typed or pasted
  needs no question; a whole link pasted into the field counts as its code. A link that arrives while the friends
  screen is shown is asked about then; a link delivered twice is one question and one request. The held invite is in
  memory only and belongs to whoever signs in next: a logout, an ended session or another account drops it.
- **Sharing the own code:** the model holds the server's link; copying it and the share sheet ("Share the link",
  `friends_share`, app-only) are the UI's. The web's fallback "copy it by hand" is not needed.
- **"More"** is a route with its three links (feed, progress, settings); those screens are not in this slice.

### The tests, ported from the web

| Web test file | Kotlin test file | Web tests | Ported | Adapted | Dropped | New |
|---|---|---|---|---|---|---|
| `web/src/app/friends.test.tsx` | `FriendsTest.kt` | 27 (two with 5 and 4 cases) | 19 | 7 | 1 | 0 |
| `web/src/app/friends.audit.test.tsx` | `FriendsAuditTest.kt` | 6 | 3 | 2 | 1 | 0 |
| `web/src/app/friends.seen.test.tsx` | `FriendsSeenTest.kt` | 12 | 12 | 0 | 0 | 0 |
| `web/src/app/nudges.test.tsx` (nudging a friend) | `FriendsNudgesTest.kt` | 7 | 7 | 0 | 0 | 0 |
| `web/src/app/duels.test.tsx` | `DuelsTest.kt` | 21 (five with cases) | 17 | 4 | 0 | 0 |
| `web/src/app/leagues.test.tsx` | `LeaguesTest.kt` | 14 (three with cases) | 12 | 2 | 0 | 0 |
| `web/src/app/leagues.audit.test.tsx` | `LeaguesAuditTest.kt` | 12 (one with 2 cases) | 10 | 2 | 0 | 0 |
| — | `SocialNativeTest.kt` | — | — | — | — | 14 |
| — | `SocialStringsTest.kt` | — | — | — | — | 6 (22 runs) |
| — | `tools/test_gen_strings.py` | — | — | — | — | 6 |

139 new model test runs (all `NotImplementedError` now) and 22 string runs (passing). The second part of
`nudges.test.tsx` (who nudged the user) is the dashboard's (slice 2).

Dropped, with the reason:

- *friends:* "a browser that does not let the app copy shows the link to copy by hand": Android's clipboard does not
  refuse the app in front, and the share sheet is offered too.
- *friends.audit:* "NFR-09: after a new code the focus is on the button that got it": the focus is the UI's (that the
  screen is free again is in "a new code replaces the old one").

Adapted (the model's part of the same meaning; changed in meaning where marked):

- *friends:* "the dashboard and the friends screen lead to each other" and "nobody who is signed out sees the friends
  screen": `openMain`, `mainTab`, and `friends()` refuses without an account. "shows the invite code and copies the
  link": the model holds the code and the server's link. **Changed in meaning:** "the invite link asks its owner as soon
  as it is opened by somebody who is signed in" and "… leads through the login and then asks": the request goes out
  after the user confirms the question. "the address no longer holds the code …, and the back button asks nobody
  again": the invite is taken once; a friends screen opened again and the back button ask nobody. "in German": the words
  of `values-de` for the model's texts and the keys the UI shows.
- *friends.audit:* **changed in meaning:** "the code of an invite link that could not be sent is in the field": after the
  confirmed question. "a question holds the keyboard …": the dialog is the UI's; the model's part is that nothing behind
  it starts and `keep` (the back button) closes it without a change. "spaces and dashes": also a non-breaking hyphen, an
  en dash, a minus sign and a non-breaking space.
- *duels:* "the main menu leads to the duels", "nobody who is signed out sees the duels" (as for friends); "without
  friends …, and the way to the friends": the link is the menu's `openMain(Friends)`; "the days of a duel are shown as
  levels, on request": `aria-expanded` is whether `days[id]` is there, "the focus is back on it" is the UI's.
- *leagues:* the menu and signed-out tests, as for friends.
- *leagues.audit:* the two NFR-09 tests of the live region: the region is the UI's; the model's part is the one value
  `announcement` (the dates or "no league in this period"), empty while loading.

New (`SocialNativeTest`, the lessons of the audit of the iOS port):

- Privacy with sentinels, by reflection over the state and its `toString()`: the friends screen holds no time
  (`since`, `requestedAt`, `blockedAt`) after the first load, an accept, a block and its reload; a running duel holds
  none of the friend's percentage (83), smoke-free days (47), check-ins (59), nor its `createdAt`/`expiresAt`, also with
  the days table open; a running league holds no rank (41) or percentage (77) of a friend that the server sent. No id
  of a person or a duel is in any URL.
- The invite link: sent only after the yes, "Do not send" drops it; a typed or pasted code (also a whole link) needs no
  question; a link that arrives while the screen is shown is asked about then; a link delivered twice is one question
  and one request; a held invite is dropped when an account in the onboarding logs out, and when an account logs out
  before the friends screen took it (no request goes out as the next account); without a plan the onboarding comes
  first, then the question.
- The main menu: every entry stands right above "Today", back goes there and then out of the app; without a plan the
  menu leads to the onboarding.
- The day until which a challenge can be answered is the account's (23:30 UTC on 4 December is 5 December in Vienna).
- `SocialStringsTest`: the app-only words in German of their own, the `%` through strings.xml, the ordinals (1st … 103rd,
  "2."), grouped XP, the years of a period.

### What only a person with a device can check for these screens

- The main menu: a bottom bar with five equal entries, 48 dp high, the current one marked by more than colour; the
  words fit ("Freunde", "Leagues") at 200 % font scale or end in "…"; it stays out of the gesture area; the back button
  from any entry leads to "Today", from "Today" out of the app.
- TalkBack: each screen's title as pane title and heading; the lists as headed sections; buttons read their names with
  the person ("Accept Carol", "Nudge Bob", "Show the days of the duel with Bob") while showing the verb; the status after
  a change is a polite live region, a refusal an alert; a friend's badges and milestones are read as two named lists; the
  standings mark the user's own row; the leagues' toggles are read as toggles with their state; the dates of a league
  are one polite region read when the period changes.
- The focus: on a question's safe answer, back to the button that asked; on the list's heading when the button that
  had it goes with its line; on the nudge's sentence after a nudge; back on "Show the days" after the table opens.
- The invite link: tapping a link in a chat opens the app (cold and while it runs) and asks before anything is sent;
  without `assetlinks.json` Android offers a chooser; signed out the login says why and the question follows the login;
  the link never shows up in logcat.
- Copying and sharing the link: the clipboard has the server's link (Android 13+ confirms the copy itself); the share
  sheet offers the link as text.
- Numbers and dates: "1,250 XP" / "1.250 XP", "You finished 2nd of 3" / "Du bist 2. von 3 geworden", "40 % less" with
  the sign on the same line as the number, "28 December 2026 to 3 January 2027".
- Font scaling up to 200 % and a narrow phone: a friend's card with many badges wraps, the days table of a half-year
  duel scrolls, buttons at least 48 dp.

## The screens, slice 4: the feed, the progress, the settings, "More", notifications and the background sync (built)

**State:** built. With slices 1 to 3, `./gradlew :screens:test` has 594 test runs, and all pass. How slice 4 is built:

- **"More" and its screens:** `AppModel.open` puts the feed, the progress and the settings right above "More"
  (`[Home, More, it]`), wherever they are opened from; the menu marks "More" on all three. A tapped notification goes
  through `routeOfPush` ("Today", Duels and Leagues as entries of the main menu, the feed and the progress above
  "More"); only its type is taken.
- **Each screen model** keeps its fields under one monitor and its work in a child job of the caller's scope that
  `close()` cancels. The settings are seven regions, each with its own state, monitor and lane; a region that could
  not be loaded saves nothing.
- **Privacy:** answers are mapped to the views at once, through private contract classes that are never kept. A feed
  entry holds its sentence, the avatar, the chosen reaction and, on own entries only, who reacted; a badge holds its day
  in the account's zone. The export's bytes live in the state alone until `handedOver()`, `handOverFailed()` or
  `close()`. The password is emptied after every answer.
- **Feed:** one request at a time; a load's answer is shown only when it is the newest and no reaction changed an entry
  while it was on its way; after `feed_entry_not_found` the feed is loaded again.
- **Progress:** the two regions load by themselves; the badges to celebrate are kept outside the state and written to
  `ShownBadgesStore` only at `celebrationShown()`, never after `close()`.
- **A saved profile or plan** goes to `AppModel.accountSaved`, which takes it only while the session is still that
  account's (read before the lock, checked again under it: the lock rule of the second audit); the plan form takes a
  plan that changed elsewhere instead of its own choice.
- **Deleting the account** runs in the app's scope, so an answer after the screen went is still handled. After a 204 it
  cleans the device in a part that cannot be cancelled, each step by itself: the logbook erased (`Logbooks.erase`),
  `AccountDeviceData.forget`, the remembered account if it is this one, and the push device without a request; then it
  ends the session only when `userId()` is still the deleted account's (or unknown). `deletedNote` is set, in the
  account's language, only when nobody signed in since, and goes as soon as somebody signs in.
- **Notifications on this device (`PushDevice`, one per process):** once an account is loaded, another account's token
  is deleted and forgotten, the own registration is sent again (once per account and token in this process), and a
  device whose permission was taken back is removed. A logout asks the push device first, while the token is good
  (remove, delete, forget; a failure never stops the logout). Registrations take turns on a `Mutex`; logout, turn-off
  and deletion raise an epoch and never wait for it; a registration checks the epoch and the session's account after
  every suspension, writes the owner before the request, and removes again one that went out after it was overtaken.
  The settings ask the system nothing on opening; the permission is asked on the button only.
- **The background sync** (`syncInBackground`) sends the logbook of the account last signed in only with that account's
  own session: it uses a session that is signed in as it is, restores one that is not known yet, and answers `Done` or
  `Retry`; it shows and forgets nothing itself.
- **Decided here:** the default `Logbooks.erase` empties the logbook and throws (`:app` overrides it); a re-registration
  that fails keeps the owner (the region says `PushNotRegistered`), only a turn-on that fails forgets it and deletes the
  token; a badge or milestone whose time cannot be read is left out; the export's bytes are the answer's JSON as the
  core read it.
- **Risks left:** a renewal to another account between the check and `Session.end()` of a deletion (a tiny window: the
  session has no compare-and-end); a registration overtaken while its request is out is removed again through an API
  whose session may be gone (the token is deleted all the same); a profile save whose screen closes before the answer
  leaves the app on the old account until the next `GET /me`.

New in `:screens` for slice 4: `FeedModel.kt`,
`ProgressModel.kt` (with `ShownBadgesStore` and the word tables `BadgeKey.about`, `HealthMilestoneKey.nameWords`,
`.after`, `.summary`), `SettingsModel.kt` (`SettingsModel` and its regions `ProfileModel`, `PlanSettingsModel`,
`PrivacyModel`, `NotificationSettingsModel`, `DataExportModel` with `ExportFile`; `DeviceZone`, `OneDecimal`,
`MilestoneSharing`, `NotificationKind`), `DeleteAccountModel.kt` (with `TextIn`), `NotificationsModel.kt` (`PushDevice`,
`NotificationsModel`, the interfaces `PushPermission`, `PushTokens`, `PushMemory`, and `routeOfPush`), `MoreModel.kt`
and `BackgroundSync.kt` (`syncInBackground`). In blocks marked "slice 4" of existing files: the keys in `Text.kt`;
`Route.Feed`, `Progress`, `Settings` and a note in `Route.kt`; in `AppModel` `more`, `feed`, `progress`, `settings`,
`usePush`, `openFromPush`, `deletedNote`; `Logbooks.erase` (with a default, so that the logbooks of the earlier tests
stay as they are); the app-only words in `tools/native-strings.json`. The tests are in `screens/src/test/.../`
`FeedTest`, `FeedAuditTest`, `ProgressTest`, `SettingsTest`, `SettingsAuditTest`, `PlanChangeTest`,
`DeleteAccountTest`, `MoreTest`, `NotificationsTest`, `BackgroundSyncTest`, `Slice4NativeTest`, `Slice4StringsTest`,
with `testing/Slice4.kt`.

**For `:app`** (not done here): `ui/Words.kt` needs a case for every new key; the screens; the per-account store of the
badges shown (and `AccountDeviceData.forget` forgetting it); `Logbooks.erase` in the Room logbooks (close the store,
delete the database and its `-wal`/`-shm`, refuse `logbookFor` of that account afterwards); `PushPermission` (Android 13+
`POST_NOTIFICATIONS` through an `ActivityResultLauncher`, asked from the button only; before Android 13
`areNotificationsEnabled()`), `PushTokens` (a "not available" one now, Firebase later), `PushMemory` (SharedPreferences,
not per account, never forgotten by a logout), the one `PushDevice` given to `AppModel.usePush` before `start`; a
notification's tap handing its `type` alone to `AppModel.openFromPush`; the export saved through the system's "save as" picker (see
`ExportFile`; first planned as the share sheet); the WorkManager worker over `syncInBackground` (built as one unique one-time request with a network
constraint and backoff, enqueued when logs wait and when the app goes to the background with logs waiting, instead of a
periodic work; `Done` is `Result.success()`, `Retry` `Result.retry()`); the login screen's region for
`AppModel.deletedNote`.

### Design

- **"More" and its three screens:** `AppModel.more()` gives the links; each of the feed, the progress and the settings
  stands right above "More" (`[Home, More, it]`), opened from "More", from any other screen or from a notification, so the
  back button leads to "More", then to "Today", then out of the app. The menu marks "More" on all three.
- **One model per screen**, as before: state in a `StateFlow`, every action returns its `Job`, one request at a time per
  screen (the feed) or per region (the settings), `close()` when the screen goes. The settings are seven regions, each a
  model of its own with its own lane, each saying what the server answered; a region that could not be loaded shows no
  form.
- **What a state holds** is what the screen shows, and no more: a feed entry is one sentence (no time, no user id, no
  member a later server adds; who reacted only on the user's own entries); a badge its DAY in the account's time zone,
  never the time it was stored; the export's bytes only until they are handed over; a password only in the field, never
  printed.
- **Dates and numbers:** every date the screens say is the account's (`me.timeZone`), as `DayMonthAndYear`; the time of
  "Counted from …" is a 24-hour `HH:mm` in both languages; the baseline is a `OneDecimal` the UI writes for its language
  ("7.4" / "7,4"); XP inside a sentence is `%d` (the counts stay far below a thousand).
- **The badges shown** are per account behind `ShownBadgesStore` (the web's `localStorage` key), remembered only when the
  UI says the celebration was on the screen (`ProgressModel.celebrationShown()`), forgotten at a logout through
  `AccountDeviceData.forget` and at the deletion of the account. A badge is new when it was awarded in the last 14 days
  by the device's clock (the one place the app reads it; the clock is given to the model).
- **A saved profile or plan** is the account the app holds from then on (`AppModel.account`, `language`): a changed
  language applies to the whole app once the server took it, never before. Unlike the onboarding's `planSaved`, it leads
  nowhere. The plan form follows the account the app holds, so a plan changed elsewhere is not undone by saving.
- **Notifications on this device** follow the web's rules for a browser: the permission is asked on the button only;
  the device id is made once per installation and never forgotten; the account that turned them on is remembered (an
  id) before the registration leaves, and nobody else inherits it (another account's token is deleted at the start, and
  nothing is registered for whoever signs in next until they turn notifications on); logout removes the device first,
  while the token is good; turning off, a refused registration and a deletion delete the token; a token FCM renews is
  registered again; a permission taken back in the system's settings removes the device at the next start. A tapped
  notification leads by its type alone (`routeOfPush`); no id of a push is shown, kept or passed on.
- **The background sync** (`syncInBackground`) sends the waiting logs of the account last signed in only when the
  stored session is that account's: it uses a session that is signed in already, restores one that is not known yet (an
  owed logout is delivered then, and nothing is sent), checks `userId`, syncs, and answers `Done` or `Retry`. It shows,
  logs and forgets nothing itself.

Where the app does what the web does not (decided for this slice):

- **The export is handed over, not downloaded.** `DataExportModel` fetches `GET /me/export` on the button, holds the
  bytes once (`DataState.export`, an `ExportFile` that prints its size only) and drops them at `handedOver()`,
  `handOverFailed()` or `close()`; `handOverFailed()` keeps them (final audit, J6: a cancelled picker can be tried again
  without a second download). The UI saves them through the system's "save as" picker (`ACTION_CREATE_DOCUMENT`) to the
  document the user chose (decided in the final audit; the share sheet from a cache file was dropped). The bytes are the
  server's, unchanged (`Api.downloadExport`). After it: "Your data was saved as a file." (`settings_data_handedOver`,
  app-only). The core reads `GET /me/export` up to 16 MiB (`MAX_EXPORT_BYTES`, with its own test
  `ExportSizeTest`); every other answer keeps 1 MiB (`MAX_ANSWER_BYTES`). A larger export fails as "unexpected"; a
  streamed download would be a further change of `:core`.
- **Deleting the account** follows the web's `session.end()` rules, and erases the account's logbook for good
  (`Logbooks.erase`: the database files deleted, not only emptied); the word for the login screen is
  `AppModel.deletedNote`, a `TextIn` in the deleted account's language while the login speaks the device's again. "No
  answer … Load the page again to find out" becomes "… Close the app and open it again to find out."
  (`settings_delete_noAnswer`, app-only).
- **Notifications in this browser** become **notifications on this device** (app-only words `push_*`). There is no
  server key to ask for (FCM needs none); in its place, a device without Firebase (`PushTokens.available()` false, which
  is what the app module ships until there is a Firebase project) says "This device cannot get notifications of the app
  yet." and asks nothing. A token nobody is remembered for is left alone (a phone's token is registered nowhere until
  somebody turns notifications on; clearing the app's data makes a new one): the web ends such a subscription.
- **The plan in the settings** (the web branch `dev/web-leftovers`): its words are app-only for now
  (`settings_plan_title`, `_baseline`, `_limit`, `_pending`, `_save`, `_saved`, `_unchanged` in
  `tools/native-strings.json`). **To move once that branch is merged:** set the `web` key of these seven entries of
  `Text.kt` to `settings.plan.title`, `.baseline`, `.limit`, `.pending`, `.save`, `.saved`, `.unchanged`, delete them
  from `native-strings.json`, run the generator, and drop the first two tests of `Slice4StringsTest` for them.

### The tests, ported from the web

| Web test file | Kotlin test file | Web tests | Ported | Adapted | Dropped | New |
|---|---|---|---|---|---|---|
| `web/src/app/feed.test.tsx` | `FeedTest.kt` | 21 | 15 | 6 | 0 | 0 |
| `web/src/app/social.audit.test.tsx` (the feed part) | `FeedAuditTest.kt` | 4 | 2 | 2 | 0 | 0 |
| `web/src/app/progress.test.tsx` | `ProgressTest.kt` | 26 | 16 | 10 | 0 | 0 |
| `web/src/app/settings.test.tsx` | `SettingsTest.kt` | 27 | 18 | 9 | 0 | 0 |
| `web/src/app/settings.audit.test.tsx` | `SettingsAuditTest.kt` | 7 | 4 | 3 | 0 | 0 |
| `plan-change.test.tsx` (branch `dev/web-leftovers`) | `PlanChangeTest.kt` | 15 | 13 | 2 | 0 | 0 |
| `web/src/app/delete-account.test.tsx` | `DeleteAccountTest.kt` | 15 (two with 2 and 3 cases) | 9 | 4 | 2 | 0 |
| `web/src/app/more.test.tsx` | `MoreTest.kt` | 7 (one with 5 cases) | 4 | 3 (two cases dropped) | 0 | 0 |
| `web/src/app/web-push.test.tsx` | `NotificationsTest.kt` | 17 | 6 | 11 | 0 | 0 |
| — | `BackgroundSyncTest.kt` | — | — | — | — | 11 |
| — | `Slice4NativeTest.kt` | — | — | — | — | 18 (30 runs) |
| — | `Slice4StringsTest.kt` | — | — | — | — | 7 (24 runs) |

208 new test runs (143 ported, 65 new). `./gradlew :screens:test` on 2026-12-10: 594 runs, 348 failed: the 167 of slice 3
and its two audits (failing on purpose, as before), and 181 of the 208 new runs, each with `NotImplementedError`. 27 new
runs pass already: the words (`Slice4StringsTest`, the two word checks of `MoreTest`) and the logout of slice 1, which
forgets the badges shown through `AccountDeviceData` (`SettingsAuditTest`).

Dropped, with the reason:

- *delete-account:* "NFR-03: a logbook that another tab holds open is let go and removed all the same": a phone has no
  tabs; that the dashboard's open logbook is closed before its files go is `:app`'s `Logbooks.erase` (its KDoc), a hand
  check. "NFR-09: the word about the deletion comes into a region that was there before it": the UI's (a hand check).
- *more:* the cases "/feed/" and "/more/" (an address with a slash at its end): an app has no addresses.
- *web-push:* the parts about the server's VAPID key, `userVisibleOnly` and the 65 bytes of the key: Web Push only.

Adapted (the model's part of the same meaning; changed in meaning where marked):

- *every file:* the main menu is `AppModel.openMain` and `MoreModel.open`, `aria-current` is `AppModel.mainTab`,
  `aria-pressed` a state's choice, a disabled button a busy or locked state; "signed out" also checks that the model
  cannot be made; "in German" checks the words of `values-de` for the model's texts and the keys the UI shows.
- *feed:* "no entry has a time": the state holds none, also when a later server adds one; "a reaction is sent …": the
  focus going back to the button is the UI's.
- *feed audit:* "the reactions say which entry they are for": the group's name the model gives
  (`FeedEntryView.reactionLabel`).
- *progress:* "remembered after the render" is `celebrationShown()`; a visit is a model; "Try again that fails again does
  not drop the keyboard": the region says the failure again and its button is free; "the disclaimer stands before the
  milestones": the order is the UI's, the model's part is that no milestone speaks of the user's own body; the sentences
  that are static (when a badge is awarded, the disclaimer, the sources) are checked in strings.xml.
- *settings:* a time zone list is the device's (`ZoneId`), the device's zone is `DeviceZone`; "is invalid and has the
  focus" is the field's words in the state; the export is handed over (above).
- *settings audit:* "nothing of the export is written to storage or the console": not in any state once handed over, not
  in any printed state, not in anything the device keeps; "the switch is read out with what off does": its words (the
  description is the UI's).
- *plan-change:* "away and back" is a settings screen made again from the account the app holds.
- *delete-account:* "another tab" is the session's token becoming another account's during the deletion; "its keys and
  its waiting logs" are `AccountDeviceData.forget` and `Logbooks.erase`; the password field's type and autofill are the
  UI's.
- *web-push:* the browser is the device (see above); "a server without a key" is replaced by "a device that gets no
  token"; **changed in meaning:** "a subscription nobody is remembered for is ended" becomes "a token nobody is
  remembered for registers nothing for whoever is signed in, and is left alone".

New: `BackgroundSyncTest` (the worker's rule, see above, with the fake server); `Slice4NativeTest` (the sentinels: no user
id, time or unknown member in the feed, who reacted only on own entries, a badge's day without its time, the export
dropped when the screen goes and never printed, the password gone after the answer; a logbook that cannot be erased
stops nothing; a deleted account's notifications end without a request; the word about the deletion is gone once
somebody signs in and after a new start; a question closed without an answer; a renewed token; a permission taken back;
where a tapped notification leads, by type, with the guards and the back stack; a screen behind "More" opened from
another entry; a saved zone); `Slice4StringsTest` (the app-only words in German of their own, the plan's words of the
web branch, the baseline for the language, the reactions' signs, "Eintrag" in the German milestone words, the waits in
minutes, no "browser" in the app's notification words).

### What only a person with a device (and Firebase) can check for these screens

- Notifications, once there is a Firebase project (`google-services.json`, the FCM sender, the server's `push.fcm`
  credentials): the permission question on Android 13 and later only after the button, never at the start; "Don't
  allow" twice and the system's settings; a notification of each type arriving with the server's text in the account's
  language, in the quiet hours held back (the reminder not), and a tap leading to its screen from a cold start and while
  the app runs (the back button then to "More" or "Today"); after a logout and after a deletion nothing more arrives; a
  second account on the phone gets nothing of the first and nothing at all until it turns notifications on; a token
  rotation (reinstall, clear data) registered again; no token and no device id in logcat.
- Until then: the region says "This device cannot get notifications of the app yet." and offers no button.
- The background sync: logs made in flight mode, the app swiped away, the connection back: the logs reach the server
  without opening the app (WorkManager's network constraint, Doze and App Standby may delay it by hours); after a
  logout or with another account signed in nothing goes out; nothing in logcat.
- The export: the "save as" picker offers Downloads, Drive and the like; the saved file is the JSON the server sent; a
  cancelled picker keeps the export ready; no `cache/export` folder (`adb shell run-as … ls cache/`); a large export (a
  year of logs) well above 1 MiB.
- Deleting the account: the password field hidden with the password keyboard and autofill "password" (never "new
  password"); after the deletion the login says the word in the account's language and TalkBack reads it once (a region
  that was there first); the logbook's database files are gone (`run-as … ls databases/`); the app's other data of the
  account is gone.
- TalkBack: each feed entry's reaction buttons read as toggles named with the entry ("Your reaction: Bob reached level
  5."), the emoji silent; "+2 XP for your reaction." a polite status; the badges and milestones as named lists, the new
  badges' status read once; the settings' regions as headed sections, each switch with its description, the radio
  groups as such, a refused field's words with the field; the focus back on a button that was busy, on the alert or the
  field after a problem.
- Language and zone: a profile saved in German switches the whole app at once (no restart), the device's zone offered
  when it differs; dates in the account's zone, the baseline "7,4" in German.
- Font scaling up to 200 % and a narrow phone: a feed card with three reaction buttons wraps, the 96 times of the pickers
  scroll, buttons at least 48 dp.
