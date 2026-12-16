# High-Level Design (HLD)

**Project:** Smoke Detector
**Status:** Draft v0.1 — 2026-11-17 — for review
**Implements:** [SRS.md](SRS.md)

---

## 1. Architecture decisions (summary)

| # | Decision | Options considered | **Chosen** | Why |
|---|---|---|---|---|
| AD-1 | Backend runtime | PHP/Slim · PHP/Laravel · Node on VPS · BaaS (Firebase/Supabase) | **PHP 8.4 + Slim 4** | Runs natively on IONOS Webhosting Plus, which most likely can't keep a Node process alive. Small, explicit and easy to unit test. |
| AD-2 | Database | MariaDB/MySQL (IONOS) · SQLite | **MariaDB 11.8 from the IONOS package** (verified) | Included, managed and backed up. Concurrent writes from many users. Reachable only from the webspace. |
| AD-3 | Client strategy | 3 native thin clients · KMP · PWA-first · Flutter/RN | **TS web + SwiftUI + Jetpack Compose, all thin** | **All game rules run on the server**, so business logic is written and tested once, in PHP. Clients only render and queue logs. |
| AD-4 | API contract | Code-first · **Contract-first OpenAPI 3.0.3** | **Contract-first** (3.0.3 rather than 3.1, because the PHP validator and all three client generators support it fully) | One `openapi.yaml` generates typed clients for TS, Swift and Kotlin. The backend validates against it in tests (contract tests). |
| AD-5 | Auth | Email+pw · +Apple/Google · Magic link | **Email + password, JWT access (15 min) + rotating opaque refresh token. Email must be confirmed before first use** | Self-hosted, no third parties. Refresh tokens are stored hashed, so they can be revoked. Confirm-first means sign-up never reveals who has an account. Details in §4.5. |
| AD-6 | Offline | Offline-first · online-only | **Offline-first logging via client outbox + idempotent batch sync** | NFR-03 zero log loss. Users log outdoors. |
| AD-7 | Realtime | WebSockets · SSE · **polling + push** | **Push notifications + refresh on app foreground / pull-to-refresh** | Shared hosting allows no long-lived connections (C-1). |
| AD-8 | Background work | Queue worker · **cron** | **IONOS UnixCron → executable wrapper `bin/cron` every minute** (URL+secret fallback) | The only background mechanism available, and the web PHP cannot work after its response (§8). Every minute because confirmation and reset mails are sent by this job. Jobs are idempotent. |
| AD-9 | Hosting topology | API subdomain · **same origin** | **Same origin: `/` = web SPA, `/api/v1` = PHP** | No CORS, and the web refresh token can live in an httpOnly SameSite=Strict cookie. |
| AD-10 | Web framework | React · Vue · Svelte | **React 18 + Vite + TypeScript** (overridable) | Largest ecosystem for testing (Vitest, Testing Library, Playwright, MSW). |
| AD-11 | Repo & CI | **GitHub monorepo + Actions** · GitLab · manual | **GitHub monorepo** | One PR can change contract + backend + clients. macOS runners for iOS. |
| AD-12 | Delivery order | **Web → iOS → Android** | as chosen | The web client exercises the API quickly. Native clients follow against a stable contract. |

---

## 2. System context

```mermaid
flowchart LR
  subgraph Clients
    W[Web SPA<br/>React + TS]
    I[iOS app<br/>SwiftUI]
    A[Android app<br/>Compose]
  end
  subgraph IONOS["IONOS Webhosting Plus (DE)"]
    AP[Apache + .htaccess]
    API[PHP 8.4 Slim API<br/>/api/v1]
    CR[UnixCron every minute<br/>bin/cron]
    DB[(MariaDB)]
    ST[Static files<br/>web build]
    MAIL[IONOS SMTP]
  end
  APNS[Apple APNs]
  FCM[Google FCM]
  WP[Web Push services]

  W -- HTTPS --> AP
  I -- HTTPS --> AP
  A -- HTTPS --> AP
  AP --> ST
  AP --> API
  API --> DB
  CR --> DB
  CR -- push outbox --> APNS & FCM & WP
  CR -- mail outbox --> MAIL
  APNS --> I
  FCM --> A
  WP --> W
```

---

## 3. Repository layout (monorepo)

```
smoke-detector/
├── api/openapi.yaml            # single source of truth for the HTTP contract
├── backend/                    # PHP 8.4, Slim 4
│   ├── public/index.php        # front controller (document root on IONOS)
│   ├── public/.htaccess        # comes with the first deployment
│   ├── src/Domain/             # pure PHP: scoring, streaks, XP, plan, duels — NO I/O
│   ├── src/Application/        # use cases (LogSmoke, CheckIn, CreateDuel, FinalizeDays…)
│   ├── src/Infrastructure/     # PDO repositories, mailer, push senders, clock
│   ├── src/Http/               # Slim actions, middleware, request/response mapping
│   ├── src/Console/            # CLI commands: migrate, mail:send, housekeeping:purge, cron:run
│   ├── templates/mail/{de,en}/ # mail texts
│   ├── templates/notifications/ # push notification texts, one file per language
│   ├── config/rules/v1.php     # rule table: every tunable number (SRS App. A). One file per version, never edited once released
│   ├── migrations/             # Phinx migrations
│   ├── bin/console             # CLI entry point for the commands above
│   ├── bin/cron                # executable wrapper the hosting's cron calls (runs cron:run)
│   └── tests/{Unit,Integration,Support}/   # the contract is checked inside the Integration HTTP tests
├── web/                        # React + Vite + TS
├── ios/                        # Xcode project, SwiftUI
├── android/                    # Gradle, Compose
├── shared/assets/              # sounds, animations (Lottie/Rive), badge art, i18n strings source
├── docs/                       # SRS, HLD, ADRs
└── .github/workflows/
```

---

## 4. Backend design

### 4.1 Layers
- **Domain** (pure, deterministic and fully unit-tested, no I/O and no clock). Built in step 2:
  - `Rules\RuleSet`: one immutable object with a version and every tunable number, built from
    `config/rules/<version>.php` by `RuleSet::fromArray()`. Every key is required and unknown keys are
    rejected, so nothing falls back to a hidden default.
  - `Plan`: `Baseline` (tenths of a session, integer), `BaselineCalculator` (weekly update),
    `ReductionPlan::dailyLimit`, `Goal`, `TaperSpeed`.
  - `Day`: `DayOutcome` (count, limit, checked in), `DayFinalizer` (one user-day → new streak state, XP
    awards, level change and celebration events).
  - `Streak`: `StreakCalculator` (both streaks + freezes as a state machine that emits events; a freeze
    covers the check-in streak only).
  - `Xp` / `Level`: `XpCalculator` (the whole Appendix A table), `LevelCalculator`.
  - `Competition`: `FrozenBaseline`, `Reduction` (an exact fraction), `CompetitionScoreCalculator`,
    `CompetitionScoreComparator` (the FR-COMP-03 order).
  - Still to come: `DuelJudge`, `LeagueRanker` (step 5), `BadgeEvaluator`, `HealthMilestones` (step 6).
  - Every rule number and every input has a documented upper bound (constants next to the code, far
    above any realistic value), so extreme input ends in a clear `InvalidArgumentException`, never in an
    integer overflow or an out-of-memory crash.
  - Rounding-sensitive maths uses integers only. Time comes in as a `LocalDate` or through an injected
    `Clock`, never `new DateTime()` inside the domain.
- **Application**: one class per use case. It orchestrates repositories and domain objects and owns the
  transaction boundaries.
- **Infrastructure**: PDO repositories (among them `PdoMailOutbox`), `SymfonyMailer` (SMTP),
  `SodiumMailValuesCipher` (libsodium), `FileCronHeartbeat`, `ApnsSender`, `FcmSender`, `WebPushSender` and
  `SystemClock`, each behind an interface with fakes for tests.
- **HTTP**: Slim actions translate JSON ↔ commands. Errors use RFC 9457 `application/problem+json`.

### 4.2 Key libraries (all pure PHP, installed via Composer in CI, `vendor/` uploaded)
`slim/slim` 4, `php-di/php-di`, `robmorgan/phinx`, `firebase/php-jwt`, `symfony/mailer`,
`league/openapi-psr7-validator` (tests), `phpunit/phpunit` 12,
`phpstan/phpstan` (max level), `infection/infection` (mutation testing). A code style checker is not set up yet.
Web Push needs no library: it is encrypted on PHP's OpenSSL (§4.15 "The senders"; replaces `minishlink/web-push`,
to be confirmed by the owner).

### 4.3 Data model (core tables)

```mermaid
erDiagram
  users ||--o{ smoke_logs : has
  users ||--o{ day_summaries : has
  users ||--|| plans : has
  users ||--o{ consents : gives
  users ||--o{ refresh_tokens : has
  users ||--o{ devices : registers
  users ||--o{ friendships : "a/b"
  users ||--o{ user_badges : earns
  users ||--o{ xp_events : earns
  duels }o--|| users : challenger
  duels }o--|| users : opponent
  users ||--o{ feed_events : produces
  feed_events ||--o{ reactions : receives
  users ||--o{ notifications_outbox : receives
  users ||--o{ reminders_sent : "is reminded"
  users ||--o{ league_overtakes : "user/friend"
  users ||--o{ mail_outbox : "is mailed"
```

| Table | Key columns / notes |
|---|---|
| `users` | id (UUIDv7, native `UUID` column), email (unique, lower-cased), password_hash, display_name, avatar_key, locale, timezone, email_verified_at (NULL = registration not confirmed yet), token_version (raised by a password reset; an access token is accepted only with the account's current number), created_at (for an unconfirmed registration: when its newest confirmation link was mailed) |
| `consents` | user_id, type (age18, art9, privacy), version, granted_at. Primary key (user_id, type, version) |
| `plans` | user_id (one row per user), goal_mode, target, taper_speed, default_product, start_date, rules_version (the version at onboarding), last_session_before (the local day of the last session before joining, if the user names one; §4.10) |
| `baseline_history` | user_id, valid_from (local date), value DECIMAL(4,1), source (onboarding/weekly/unchanged_low_data/capped), w_mean, m_mean, w_days, m_days (all four NULL for the onboarding entry), rules_version. Primary key (user_id, valid_from). Append-only, never recalculated. The current baseline is the entry with the latest valid_from |
| `smoke_logs` | **id = client UUID** (idempotency), user_id, smoked_at (UTC), local_date (worked out by the server, §4.6), product_type (enum: cigarette, rolled, cigar, pipe, shisha, vape, heated_tobacco, other), count (1–50), created_at (when the server first stored the log; never changes), updated_at, deleted_at (tombstone: a deleted log stays stored and stays deleted). Index (user_id, local_date); index (user_id, deleted_at, smoked_at, product_type) for the last session and the products of a user (§4.10). A log never changes its owner |
| `day_summaries` | user_id, local_date (primary key together), count (the sum of the day's logs that are not deleted, kept in step by every sync), checked_in_at, and what finalization writes, NULL before it: daily_limit, xp, events (the celebration events as JSON text), freeze_used, finalized_at, rules_version. A day is final when finalized_at is set (there is no status column that could contradict it). A row exists from the first log or check-in of the day; finalization creates the rows of days nobody touched |
| `user_progress` | user_id (one row per user, created with the plan): check_in_current, check_in_longest, under_limit_current, under_limit_longest, freezes_held, xp_total, level, next_day (the next local date to finalize: every earlier day is final), finalize_due_at and baseline_due_at (UTC instants the cron job looks for, each with an index). Replaces the `streaks` table of the first draft: the domain's `UserProgress` is one value |
| `plan_history` | user_id, valid_from (local date), goal_mode, target, taper_speed, rules_version. Primary key (user_id, valid_from). Starts with the onboarding. An entry that is in force is never changed; a second change on the same day replaces the entry for tomorrow. `plans` keeps what the user chose last |
| `timezone_history` | user_id, valid_from (local date), timezone. Primary key (user_id, valid_from). Starts with the onboarding, and is replaced in the same way. `users.timezone` keeps what the user chose last |
| `xp_events` | id (UUIDv7), user_id, local_date, source (the domain's `XpSource`), amount, detail (the streak length of a milestone; NULL otherwise), created_at. Append-only ledger, written at finalization; `user_progress.xp_total` is its sum, kept for speed and checked by a test. Index (user_id, local_date) |
| `invite_codes` | user_id (one row per user, made at the first look), code (10 characters, unique), created_at |
| `friendships` | user_a, user_b (the two users, the one with the smaller id as text first: one row per pair, primary key), requested_by, requested_at, accepted_at (NULL while the request waits). There is no status column that could contradict it. A declined or withdrawn request and an ended friendship are deleted. CHECK constraints: the two users differ, and `requested_by` is one of them |
| `blocks` | blocker_id, blocked_id (primary key together), created_at. A table of its own and not a status of the friendship: a block has a direction, and each of two users can block the other. A CHECK constraint: nobody blocks themselves |
| `duels` | id, challenger_id, opponent_id (each NULL once that account is deleted), period_days, status (proposed / active / declined / expired / cancelled / completed / forfeited), created_at, expires_at, answered_at, challenger_start, opponent_start (the first day of the duel in each user's own calendar), and what the decision writes, NULL before it: decided_at, winner (challenger / opponent / draw), and per side b0_tenths, actual_tenths, expected_tenths (exact totals), smoke_free_days, check_ins, xp; rules_version. Columns and not JSON, so that the side of a deleted user can be emptied by name |
| `league_results` | user_id, period_type (week / month / quarter / half_year), period_key (e.g. 2026-W47), primary key together. b0_tenths, actual_tenths, expected_tenths (exact totals, not a rounded percentage), smoke_free_days, check_ins, counted_days, rules_version, scored_at. For the ranking: check_at (when the cron step looks next), and NULL until ranked: rank, participants, xp, ranked_at |
| `user_milestones` | user_id, milestone_key (the domain's `HealthMilestone`), primary key together. reached_at (UTC): the moment the milestone was first reached. Written when a day becomes final, never changed (§4.11) |
| `user_settings` | user_id (one row per user, made by the first choice), milestone_sharing (from_two_weeks / private / all), show_in_friends_feed (TINYINT(1), default 1: whether the user's entries appear in the friends' feeds, §4.12; a stored value other than 1 counts as off). No row means the defaults |
| `user_badges` | user_id, badge_key (the domain's `Badge`), primary key together: a user holds a badge once. awarded_at (UTC): when it was stored, which is when the day, the duel or the rank became final. The first award stays; a row is never changed |
| `feed_events` | position (the order of writing, never sent), id (a random UUID: what a client gets says nothing about the time), user_id, type (level_up / badge_earned / duel_won / duel_draw / health_milestone), detail (the level, the badge or the milestone; NULL for a duel), other_user_id (the opponent of a duel; set to NULL when that account goes), created_at. Written from final data only (§4.12). Index (user_id, position) |
| `nudges` | from_user_id, to_user_id, day (the local day of the sender), primary key together: one nudge per friend and day. created_at, delivered (whether the receiver had not checked in that day; never told to the sender). Goes with either account (§4.14). Index (to_user_id, created_at) |
| `feed_reactions` | event_id (the feed entry), user_id (who reacted), primary key together: a user has one reaction to an entry. reaction (cheer / strong / keep_going), created_at (the first time; a changed reaction keeps it). Goes with its entry and with its user (§4.13) |
| `devices` | device_id (made by the app, primary key), user_id, platform (ios/android/web), token (the APNs or FCM token, or the Web Push subscription as JSON; never sent back, never logged, not exported), token_hash (unique: a token moves to the account that registers it last), registered_at, updated_at (§4.15) |
| `notification_settings` | user_id (one row per user, made by the first `PUT`), one column per type of notification, reminder_time, quiet_from, quiet_until. No row means the defaults (§4.15) |
| `reminders_sent` | user_id (`ON DELETE CASCADE`), type (`check_in_reminder` / `streak_at_risk`), local_date (the user's own day, the plan calendar's today), primary key all three, index `reminders_sent_date` (local_date) for the cleanup and the read of three days of every run. A row says the reminder of that day is dealt with (queued, or not needed because the user had checked in or had no streak), so it goes out once a day; written by `notifications:remind`, which deletes rows more than two days before the UTC date (§4.15 "Part 3b") |
| `league_overtakes` | user_id, friend_id (each `ON DELETE CASCADE`), period (the key of the ISO week, e.g. `2026-W47`), primary key all three; index (friend_id) for the foreign key. friend_ahead (whether the friend's score was better when the two were last compared over the days final for both; level is not ahead), told (whether the user was told that week that this friend moved ahead). One row per view: the user's of the friend, and the friend's of the user. Written when a day of either becomes final; goes with either account (§4.15 "Part 3c") |
| `notifications_outbox` | id (UUIDv7), user_id (`ON DELETE CASCADE`), type (the `NotificationType`), params (JSON text, `{}` when empty, VARCHAR(255): ids only, `friendId` and `duelId` from the allow-list `QueuedNotification::PARAMS`, as many as the type names; never a name, the key of a badge, a count, a limit, a time of a log or a health milestone), created_at, expires_at (when it stops being worth sending), not_before (the next try, the end of the quiet hours, or the end of a run's 10-minute hold), attempts (failed tries, SMALLINT). A row is deleted once sent or dropped, and by every run once it is too old. Goes with its account, and with the account its `friendId` names (§4.15). Deliberately no index on not_before, as for `mail_outbox` (§4.15) |
| `mail_outbox` | id (UUIDv7), user_id (`ON DELETE CASCADE`), template (confirm_email / already_registered / reset_password), locale, recipient, sealed_values (the links of the mail, encrypted with `sodium_crypto_secretbox`: random nonce per row, key derived from `jwt.secret` by HKDF-SHA256 with its own label), created_at, not_before (the next try, or the end of a run's 10-minute hold), attempts (failed tries). A row is deleted as soon as the mail server has the mail. Deliberately no index on not_before (two runs could deadlock on it) |
| `refresh_tokens` | id (the session: one row per login/device), user_id, key_hash and token_hash (SHA-256 of the session key and of the current token), device_label, created_at, generation (0 at login, +1 per refresh; a token's secret is derived from the session key and this number), rotated_at, expires_at, revoked_at. At most 20 live (not revoked) sessions per user; revoked rows are deleted by the cleanup |
| `one_time_tokens` | id, user_id, purpose (verify_email / reset_password), token_hash (SHA-256), expires_at, used_at, failed_attempts (wrong passwords entered with a confirmation link; the fifth deletes the token). Unique (user_id, purpose): a new token replaces the old one in one statement |
| `rate_limits` | key (rule name + keyed hash of the email, user id or client address; for a rule about a pair: rule name + hash of the client + hash of the email, the email last), window_start, hits. The hash is HMAC-SHA256 with a key derived from `jwt.secret` by HKDF-SHA256 with its own label, so the table alone does not tell whether a given address is in it. A key is still treated as personal data: rows are deleted with the account and after 2 days |

### 4.4 API overview (`/api/v1`, full detail in `api/openapi.yaml`)
| Area | Endpoints |
|---|---|
| Auth | `POST /auth/register`, `/auth/verify-email`, `/auth/resend-verification`, `/auth/login`, `/auth/refresh`, `/auth/logout`, `/auth/password-reset/{request,confirm}` |
| Legal | `GET /legal/consents` (public: the versions of the consent texts in force) |
| Me | `GET/PATCH /me`, `PUT /me/plan`, `GET/PUT /me/settings` (§4.11), `GET /me/export`, `DELETE /me`. `GET /me/baseline-history` comes with the weekly update in step 4 |
| Logging | `POST /logs/sync` (batch upsert + tombstones → returns affected day summaries), `POST /days/{date}/check-in`, `GET /days?from&to` |
| Progress | `GET /me/dashboard` (today, limit, streaks, XP, level, next milestone), `GET /me/badges`, `GET /me/health-milestones` (§4.10) |
| Friends | `GET/POST /me/invite`, `GET /friends`, `POST /friends/requests` (by invite code), `POST /friends/requests/{accept,decline,withdraw}`, `POST /friends/{remove,block,unblock}`, `GET /friends/blocked`. The other user's id is in the body (§4.7) |
| Competition | `GET/POST /duels`, `POST /duels/{show,accept,decline,cancel}` with the duel id in the body (§4.8). `GET /leagues?type&period` and `GET /leagues/xp` (§4.9) |
| Social | `GET /feed` (§4.12), `POST /feed/reactions` (§4.13), `POST /friends/nudge` and `GET /nudges` (§4.14). The ids are in the body (§4.7) |
| Devices | `POST /devices` (register or update, the device id in the body), `POST /devices/remove`, `GET /devices/web-push-key`, `GET/PUT /me/notification-settings` (§4.15) |

### 4.5 Auth & account design (step 3)

**Stack:** Slim 4, PHP-DI, `nyholm/psr7`, PDO (no ORM), Phinx migrations, `firebase/php-jwt`, `symfony/mailer`,
`symfony/uid` (UUIDv7), `psr/clock`. Tests: `league/openapi-psr7-validator` for contract tests.

**Layers:** `Http` actions only translate JSON ↔ commands and results. `Application` has one class per use
case and owns the transaction. `Infrastructure` has the PDO repositories, mailer, clock, token and password
services, each behind an interface with an in-memory or fake version for tests.

**Registration (confirm first, FR-ACC-01/02/03):**
1. `POST /auth/register` validates the input and the three consents, each sent as `{accepted: true, version}`
   with the version of the text the app showed. A version other than the one in force is
   `422 outdated_version` and nothing is stored. Then it always answers `202 {"status":"verification_sent"}`.
2. New email: create the user with `email_verified_at = NULL`, store the consents, mail a confirmation link.
3. Email of a confirmed account: nothing is changed. Mail "you already have an account" with links to login
   and password reset.
4. Email of an unconfirmed registration: replace its data (password hash, profile, consents) with the new
   submission, replace the older link with a new one and mail it. The 24 hours start again. The newest link
   therefore belongs to the newest submission, which is why confirming needs that submission's password.
5. `POST /auth/verify-email {token, password, refreshIn, deviceLabel?}` confirms the account when the token
   is valid **and the password matches the pending registration**, and answers like login (it starts a
   session). So if somebody else registered the address last, the owner's click activates nothing.
   - An invalid, expired or used token is `invalid_token`, refused before any password hashing. So is the
     leftover link of an account that is already confirmed.
   - A wrong password is `401 invalid_credentials`. It confirms nothing, carries no data of the registration
     and counts as a failed login of the client. After 5 wrong passwords the token is deleted.
6. `POST /auth/resend-verification {email}` always answers 202. An unconfirmed registration gets a new link
   valid 24 h and is kept for those 24 h. A confirmed account gets the "you already have an account" mail.
   An unknown address gets nothing.
7. A registration lives 24 h from its newest confirmation link (registration, repeated registration, resend,
   or login with the right password). After that it cannot be confirmed or re-sent, whether or not the
   cleanup has run, and `bin/console housekeeping:purge` deletes it, together with its queued mails. The cron
   job (`cron:run`, every minute) calls that command.
8. A registration does the same work in every case (one password hash, at most one queued mail), and no mail contains
   text the user typed, such as the display name. When the address has had its 10 mails of the hour, the
   password is still hashed and the answer is the same, but nothing is queued, stored or replaced: the link
   of the last mail that was queued keeps working.

**Login and tokens (FR-ACC-04, NFR-05, NFR-06):**
- `POST /auth/login {email, password, deviceLabel?, refreshIn: "body" | "cookie"}`.
  A wrong email, a wrong password and an unconfirmed registration give the same `401 invalid_credentials`,
  with the same counting towards the login limits, and the password check runs against a dummy hash when the
  email is unknown (same timing). A correct password on an unconfirmed registration additionally queues a
  mail with a fresh confirmation link, in the same transaction as the new token (the cron job sends it):
  at most 1 per hour per address and 5 per hour per client,
  counted separately from the other mail limits and never answered with 429. (An answer of its own for
  "not confirmed" would let anybody test who is registered: register the address, then log in.)
- Access token: JWT HS256, 15 min, claims `sub`, `iat`, `exp`, `jti`, `ver` (the account's token version).
  Secret ≥ 32 bytes from config. Every request reads the account row: a deleted or unconfirmed account, or a
  newer token version, makes the token invalid at once.
- Refresh token: `<key>.<secret>`. The key is 32 random bytes (base64url) and stays for the session. The
  secret of generation n is `base64url(HMAC-SHA256(K, key "." n))`, with K derived from `jwt.secret` by
  HKDF-SHA256 with a fixed label (independent of the JWT signing key, no extra setting). Only SHA-256 hashes
  of the key and of the current token, and the generation, are stored. Valid 60 days from the last refresh.
  - **Rotated on every use.** For 10 seconds after a refresh, the replaced token is answered with the *same*
    new refresh token and a fresh access token, without another rotation. Two browser tabs refreshing
    together, or a retry after a lost answer, therefore end up with the identical current token. (That is why
    the secret is derived and not random: the server can hand it out again without storing it.)
  - After those 10 seconds, and for any older token, a token that is not the current one ends the session
    (theft detection), however many refreshes lie in between.
  - A user has at most 20 live sessions; one more login ends the live one unused longest. Sessions that
    have ended (logout, theft detection) do not count and wait for the cleanup.
  - Changing `jwt.secret` ends every session, not only the access tokens.
- Native apps get the refresh token in the body. The web app asks for `refreshIn: "cookie"` and gets it as an
  `HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth` cookie, never in the body.
- `POST /auth/refresh` reads the cookie or the body (both at once is refused) and answers the way the token
  arrived. `POST /auth/logout` ends the session of the presented refresh token (this device only) and always
  answers 204. The device's last access token works until it expires (at most 15 min).
- Passwords: Argon2id through `password_hash` with fixed parameters (64 MiB, 4 passes), 10 to 200 characters
  counted in Unicode code points, never trimmed or normalised. Rehash on login when parameters change. The
  application refuses to start without Argon2id rather than falling back to a weaker hash.
- Email addresses are ASCII only, lower-cased and trimmed, so one mailbox cannot have two spellings.

**Password reset (FR-ACC-05):** `POST /auth/password-reset/request {email}` always answers 202. The link is
valid 1 h and usable once. `POST /auth/password-reset/confirm {token, password}` sets the password, ends every
session of the user, raises the token version (which ends the access tokens that are out) and clears the
failed logins counted for the address over all clients. It does not log in. A request for an unconfirmed registration sends
no mail, so the reset cannot be used to activate an account around the confirmation link.

**Rate limits (NFR-05):** fixed windows in the `rate_limits` table, aligned to the clock (a 15-minute window
starts at :00, :15, :30 and :45).
- Failed password checks (login, `DELETE /me`): 30 per 15 min per client, 5 per 15 min per pair of email
  and client, 50 per hour per email over all clients, checked in this order. A refusal stops at the first
  rule, so a client over its own limit uses up nobody else's budget. Every attempt is counted before the
  password is checked and taken back only when it succeeds, so parallel guesses cannot outrun the counter.
  The limits lock **the client that guesses, not the account**: after five wrong guesses by a stranger, the
  owner still logs in from elsewhere.
- Wrong passwords on `verify-email` count for the client only; the link has 5 tries of its own.
- Register, resend and password-reset request share one mail budget: 5 per hour per client and 3 per hour per
  pair of email and client (`429`). Over all clients an address gets at most 10 such mails per hour; above
  that the answer is unchanged and nothing is queued, stored or replaced.
- The confirmation mail triggered by a login has its own silent limits (1 per hour per address, 5 per client).
- Export: 5 per hour per account.
- Unknown addresses are counted exactly like known ones, so no limit tells who is registered.
- The client is `REMOTE_ADDR` only (forwarding headers are never read); IPv6 counts per /64 network.
- Over a limit: `429` with `Retry-After`.
- **Known weakness (SRS OQ-15):** the per-address rules still let somebody with a few client addresses lock
  the owner out. Each client may fail 5 times per 15 minutes, which adds up to 20 per hour to the address
  count of 50. So 3 client addresses (IPv4 or IPv6) reach the limit within the hour, and 10 lock login and
  account deletion for the whole hour, because the owner's own attempt is counted before the password is
  checked. Likewise 4 client addresses use up the 10 mails per hour, after which the owner's reset or
  confirmation mail is silently left out for the rest of the hour.

**Account (FR-ACC-06 to 09):**
- `GET/PATCH /me`: profile (display name 2–30 chars, avatar from the preset list, locale de/en, IANA time zone).
  An older zone name that browsers still report (`Asia/Calcutta`) is stored under the current name
  (`Asia/Kolkata`): whether PHP knows the older names depends on the time zone data of the machine, and day
  logic must never meet a name the server cannot resolve.
- `PUT /me/plan`: onboarding and later changes. Baseline 1–80 can be set only once (later it changes through
  the weekly update only). Goal, target (below the current baseline) and taper speed can be changed.
- `GET /me/export`: all data of the user as JSON. Every table with user data is registered with an exporter
  and an eraser. A test reads the database schema and fails when a table that references users is in
  neither registry, so later steps cannot forget export or deletion. The export never contains password or
  token hashes. It lists the user's sessions (device label, created, last refreshed, expires) and the mails that wait to
  be sent (kind, queued at, failed tries; never the address or the content).
- `DELETE /me {password}`: deletes every registered table's rows of the user in one transaction, then the
  user. Nothing is kept: the rate-limit counters of the email (alone and per client) and of the user id go too, and the access tokens
  stop working at once.
- A new table is added in one place (`Infrastructure\Privacy\UserDataTables`) with its exporter and eraser
  together. Tables owned by one user also get `ON DELETE CASCADE` as a safety net; tables shared between
  users (duels, friendships) need their own eraser.
- A table has one member in the export, or more when a user has its rows in different roles: `nudges` gives
  `nudgesSent` and `nudgesReceived` (§4.14), because the two are exported with different columns. Every member
  name is used once in the whole export, and the table is erased once.

**Errors:** every error is RFC 9457 `application/problem+json` with a stable `type` slug (e.g.
`validation_failed` with a field list, `invalid_credentials`, `rate_limited`, `service_unavailable`). Each
entry of the field list has the field, a stable `code` from a closed list (clients translate by it) and an
English message for developers. Unknown fields in a request are rejected. A database outage, a deadlock or a
lock wait timeout is answered as `503 service_unavailable` (with `Retry-After` where the server can tell)
and is not retried by the server. Counter work that runs after a commit (taking a counted login attempt
back, clearing the counters of an address or of a deleted account) is the exception: if it fails, the
finished login, confirmation, reset or deletion stands, a warning is logged, and the counter is left to the
2-day cleanup.

**Transactions and locks:** every use case locks the account row first and only then tokens or sessions; the
cleanup uses one transaction per table. A new one-time token replaces the old one with
`INSERT … ON DUPLICATE KEY UPDATE`. A use case queues its mail last, in the same transaction as the token:
if the mail cannot be queued, the token is rolled back too. The mail sender takes its batch in a short
transaction of its own (`SELECT … FOR UPDATE SKIP LOCKED`, touching only `mail_outbox`) and talks to the
mail server outside any transaction. It marks each taken row with its own `UPDATE … WHERE id = ?`. One
`UPDATE … WHERE id IN (…)` for the whole batch is not safe: MariaDB may run it as a scan of the table, which
waits at the rows another run holds, and two runs then deadlock. It does not lock the account. Deleting a sent mail and deleting its
account at the same instant take their locks in opposite order and can deadlock: the sender then leaves
the row held (at worst a duplicate mail 10 minutes later), or the deletion is answered 503. Taking a
batch locks the table for a few milliseconds, and a request that queues a mail at that moment waits.

The read that tells a use case *which* account to lock (user by email, token owner, session by key) runs
**before** the transaction, never inside it, and the transaction starts with the lock on the account.
Reason: MariaDB 11.8 has `innodb_snapshot_isolation` on by default and gives a transaction up with error
1020 ("Record has changed since last read") when it locks a row that changed after the transaction's first
plain read. That happened exactly when two requests about one address arrived together, answered 500, and
which request failed depended on whether the address was registered. As a safety net, errors 1020, 1213 and
1205 are all answered as 503. `LockingTest` checks the lock order with two database sessions for verify-email, reset confirm, refresh
and logout, and runs three real processes at once for register, resend and reset request in each state of
the address (unknown, pending, confirmed). Three logins to one account at once, and logins
racing the deletion of the account, run as real processes too: every login ends with a session or with
`invalid_credentials`, and the deletion goes through.

**Mail:** `Mailer` interface, SMTP implementation (IONOS) and an in-memory one for tests. Templates in German
and English, chosen by the user's locale. Links point to the web app (`APP_URL/verify-email?token=…`,
`APP_URL/reset-password?token=…`). The confirmation link opens a page of the web app that asks for the
sign-up password; the mail says so. The web app takes the token out of the address bar (a history replace)
before it sends any request, keeps it in memory for that page, and sends no referrer (§6.2 "Mail links"). The
request that loads the page still carries the token in its URL, so it can appear in the web server's access log.
**No web request sends mail.** The web PHP on the server cannot keep working after it has answered (§8), so a
mail sent inside a request would show in the response time whether an address has an account, and a slow
mail server would slow every sign-up. Instead:
- A use case stores its mail in `mail_outbox` in the transaction that stores the token of the link. The
  values of the mail (the links) are encrypted before they reach the repository.
- `mail:send`, run by cron every minute, takes due rows oldest first in batches of 10 and sets them aside
  for 10 minutes. It sends them outside any transaction and deletes each row once the mail server has it.
  A mail therefore normally arrives within one or two minutes.
- A mail the mail server does not take is tried again after 1, 5 and 15 minutes and then every 15 minutes
  for as long as its link is valid (24 h confirmation and "already registered", 1 h reset). It is given up
  when the next try would come at or after the link's expiry, or when it is found too old when taken. The
  row is then deleted and the log gets the template name and the exception class only, never the address
  or the link.
- Two failures are not the mail server's and are handled differently. Values that cannot be decrypted (a
  changed `jwt.secret`, a damaged value) can never succeed: the row is deleted at once with an error line.
  A template that cannot be rendered means a broken release: the row is kept and tried again 15 minutes
  later without counting a try, an error line is logged, and the run reports a failure (no heartbeat that
  minute) while the other mails still go out.
- A run that dies between sending and deleting sends the mail again 10 minutes later: a duplicate is
  accepted, a lost mail is not. The same holds when the delete itself fails.
- A run takes no new mails after 40 seconds; the budget is checked between mails, and each read from the
  mail server is limited to 10 seconds. Only templates and locales the running release knows are taken,
  so after a rollback the newer release's mails wait instead of stopping the sender. The cleanup deletes
  queued mails older than 24 hours whatever their template.
- A mail server outage does not fail the cron run (the mails are kept for another try); it shows in the
  run's log line. A row that cannot be read back at all stops `mail:send` loudly until it is fixed or
  deleted.
- A mail that a running sender has already taken can still go out to its own address within that run
  after the account was deleted. Nothing about the account is stored afterwards.

**Config:** one typed `Settings` object read from environment variables in dev/test and from
`shared/config/local.php` in production (named by `SETTINGS_FILE` or found from the release folder, see
below; production from environment variables is refused). Every key is required and unknown keys are rejected, with
one exception: the `push` section and each of its platform sections (`apns`, `fcm`, `webPush`) may be left
out, and are read from the settings file only (§4.15 "The senders"). Nothing secret is committed. The versions
of the three consent texts in force are settings; the apps read them from `GET /legal/consents` and send the
version they showed. `jwt.secret` signs the access tokens, keys the refresh token secrets, keys the encryption of queued
mails and keys the hashes in the rate-limit table. Changing it ends every session, drops the mails that
wait at that moment and starts every rate-limit counter again.

Production finds its settings file in one of two ways. `SETTINGS_FILE`, when set, always wins, and a named
file that is missing stops the application. Without it, code that runs from a release folder
(`<root>/releases/<name>/app`, §8) reads `<root>/shared/config/local.php`. This is how the cron wrapper
works, because the hosting's cron passes neither arguments nor environment, and the web entry point uses
the same rule. In the repository layout the rule never applies. Every environment refuses a relative log
path (cron and the web server start in different directories), and production refuses the mail transport
`null://` (it would delete every mail unsent).

**Local and CI database:** `mariadb:11.8` (docker compose service `db`, GitHub Actions service container).
Every connection sets UTC, strict mode and utf8mb4. Integration tests migrate a fresh schema once and
isolate each test. The dev container mounts only `backend/` and `api/`, never the repository root, so the
git-ignored `.env` and `server.info` are not visible inside it.

### 4.6 Logging, check-in and day finalization (step 4)

**Decided with the owner (2026-11-22):** feedback for a check-in is shown at once and is provisional; a
change of the plan counts from the next local day; after a check-in the day's logs can still be corrected
while the day is inside its 48 hours, and the check-in stays.

**Local days (FR-I18N-02).** A log carries the instant it happened (`smokedAt`, UTC). The server works out
the local date; the client's idea of the date is never trusted.
- The time zone of a user on local date D is the newest `timezone_history` entry with `valid_from ≤ D`.
  A date before the first entry has the zone of the first entry.
- The history starts with the onboarding (first entry: the plan's start date and the zone of the account).
  Before the onboarding no day has been played, so a change of the zone simply takes effect. After it, a
  change made on local day D is stored with `valid_from = D + 1`: today keeps its zone.
- A new zone never lets a day begin in the past. Moving east past midnight (23:30 in Vienna is already
  tomorrow in Tokyo), D + 1 has begun in the new zone, so the change is valid from the first date after
  today that has not begun there (D + 2). Otherwise a change of the profile would turn today into
  tomorrow and leave stored logs on another date than the history gives.
- A new change replaces the changes that were still waiting from its own first day on; a waiting entry
  for an earlier day stays, because it decides when today ends. A change that changes nothing (back to
  the zone the history gives for that day anyway) writes no entry.
- Day D starts at 00:00 of D in the zone of D (where the clock skips midnight: at the first instant of
  the date) and ends where D+1 starts. An instant belongs to the latest day that has started. So every
  instant has exactly one day, also across a change of zone. (Moving east makes the last day in the old
  zone shorter; a jump east across the date line can leave it empty, and then no instant belongs to it.)
- This is pure calculation without I/O: `Application\Time\LocalDays` (zone, start and end of a date, the
  date of an instant) from a list of `ZoneChange`. It sits next to `LocalDate`, which it builds on.
- Every "today" of a user who has a plan comes from `LocalDays`, never from `users.timezone` directly:
  that column may already hold the zone of tomorrow.

**Plan and limit.** The limit of day D is `ReductionPlan::dailyLimit` of the baseline valid on D
(`baseline_history`), the plan valid on D (`plan_history`) and the rules of the plan. `PUT /me/plan` appends
an entry valid from the next local day, or from today when it is the first plan (onboarding). Nobody can
raise today's limit after going over it, and every past day can be recalculated exactly (NFR-04).
- Only goal and taper speed are in the history. The usual product is no rule and changes at once. A
  request that changes neither goal nor taper speed writes no entry.
- `GET /me` shows what the user chose last, the limit of today, and `plan.pendingFrom` (a date) while the
  choice is not in force yet. "The current baseline" is everywhere the entry that is valid today.
- The onboarding also creates `user_progress`: nothing earned, the first day to finalize is the start
  date, and the first weekly baseline is due at the start of the first Monday on which the plan is seven
  days old.
- A change of the time zone moves the two due instants of `user_progress` in the same transaction: the
  day to finalize may end at another instant now, and the user's Monday begins at another one.

**`POST /logs/sync` (FR-LOG-02, -03, -07; NFR-03).** A batch of at most 200 items
`{id, smokedAt, productType, count}` or `{id, deleted: true}`.
- Stored with `INSERT … ON DUPLICATE KEY UPDATE` by the client's UUID. The same item sent twice changes
  nothing. An item with a known id and other values replaces the stored log (back-dating, correcting).
  An id is the same log however the app spells it (upper or lower case); the answer repeats it as sent.
- `smokedAt` needs a UTC offset. Fractions of a second are dropped.
- A deleted log stays deleted: a later item for its id is accepted and changes nothing, so an old item
  that arrives late cannot bring a log back. Deleting a log the server never saw is accepted and stores
  nothing.
- An item that is stored exactly as sent is accepted again even when its day has become final in the
  meantime (NFR-03: the app may never have got the first answer).
- Each item is answered on its own: `accepted`, or `rejected` with a reason. Reasons:
  `day_finalized` (FR-LOG-07; also when a correction would move a log out of or into a final day),
  `in_future` (more than 5 minutes ahead of the server's clock), `before_start` (before the first day of
  the plan), `day_full` (the day would hold more than 300 sessions), `not_yours` (the id belongs to
  another account; the answer is the same as for any id the client must not reuse).
- A count is 1 to 50 per log and a day holds at most 300 sessions (SRS OQ-9). A malformed item makes the
  whole request `422`; the reasons above are answers, not errors.
- The affected days are recomputed in the same transaction (count = sum of the logs that are not
  deleted) and come back in the answer, so the client shows count, limit and what is left (FR-LOG-05).
  The answer holds the day of every accepted item (for a moved log the old and the new one), oldest
  first, also when nothing changed: a repeated batch gets the days again.
- The rules are checked per item in this order: `not_yours`, deleted log (accepted, nothing changes),
  stored exactly as sent (accepted), `in_future`, `before_start`, `day_finalized`, `day_full`.
- Without a plan (onboarding not done) the request is `409 plan_required`.
- One transaction per request, the account row locked first.
- A day takes nothing more once its 48 hours are over, whether the cron job has already made it final or
  not: sync and check-in compare the clock with the end of the day plus 48 hours, not only with
  `user_progress.next_day`. So the grace period does not get longer when the cron job is late.

**`POST /days/{date}/check-in` (FR-LOG-04).** For today and for every earlier day that is not final. It
stores `checked_in_at` once (a repeated check-in changes nothing) and answers with the day and the
provisional feedback described below. A day that is final, in the future or before the plan is refused
with `409` and the type `day_finalized`, `day_in_future` or `day_before_start`; a date that is none is
`422`.

**`GET /days?from&to`** (at most 92 days) lists the days with count, limit, check-in and status. These
are the only query parameters of the API: query strings end up in server logs, and two calendar dates say
nothing about a person (whose days they are is in the token). A test lists the reviewed exceptions.
**`GET /me/dashboard`** gives today (count, limit, remaining), both streaks, freezes, XP and level.
**`GET /me/baseline-history`** lists the baseline entries (FR-PLAN-08).

**Provisional feedback (FR-GAME-06).** Stored progress changes only at finalization. What the user sees
before that is a projection: the stored `user_progress` run through the domain's `DayFinalizer` for the
days that are not final yet, in order, with their counts and check-ins as they stand. A day without a
check-in whose local day is not over is left out of the projection (it is not missed yet).
- The dashboard shows the projected streaks, XP and level and marks them as provisional when they differ
  from the stored ones.
- A check-in answers with the celebration events the projection gives for that day (checked in, under the
  limit, smoke-free, streak extended, milestone, freeze earned, level up).
  It leaves out streak extended, milestone and freeze earned when a later day of the same projection (over, not
  checked in, not covered by a freeze) has ended the check-in streak that day reached, since the progress of the
  same answer shows the streak as it stands after that later day, 0 or a new one that began after it (decided by the owner on 2026-12-09; only the answer changes, not what is
  stored, the XP, the dashboard or the events finalization stores).
- The projection is recalculated on every request and never stored, so it cannot drift. If the user
  corrects a day afterwards, the next answer simply shows the new projection.

**Day finalization (`days:finalize`, a step of `cron:run` after `mail:send`).**
- A day is final 48 hours after its end. `user_progress.finalize_due_at` holds that instant for the user's
  next day, so the job reads the users that are due from one index and nobody else.
- Per user-day, in calendar order, one transaction with the account locked first: build the `DayOutcome`
  (count, limit, checked in or missed), run `DayFinalizer`, store the day as final with its XP and events,
  append `xp_events`, update `user_progress` and move `finalize_due_at` on. Running it again does nothing.
- The count of a final day is counted from its logs once more, not taken from the stored count.
- Days nobody touched get their row here: count 0 from the logs, not checked in.
- Inside the transaction the day is due only if `end of the day + 48 hours` has really passed, worked
  out from the zone history. A stored due instant that is too early finalizes nothing and is put right.
- Weekly baseline: when the user's Monday 00:00 has passed (`baseline_due_at`), `BaselineCalculator` gets
  one entry per calendar day of the previous 28 local days (days before the plan are left out), `null`
  for a day without a check-in, and the result is appended to `baseline_history` valid from that Monday.
  Not before the plan is 7 days old. The counts and check-ins are taken as they stand at that moment:
  Sunday can still be corrected for 48 hours, but a baseline is never recalculated (FR-PLAN-02), and a
  check-in that comes later counts for the next week's month. The 7 and 28 days of the windows come
  from the rule table; the next baseline is due one calendar week later, whatever the rule table says.
- What is due for a user is done in the order it was due (a baseline first when it is due at the same
  instant as a day), so a day is always finalized with the baseline that is valid on it, also when the
  cron job was down for days and catches up.
- Users are taken in batches of 50, the one who waits longest first. The step begins no day and no
  baseline after 20 seconds. What is left is due at the next run a minute later; the command says so,
  and that is no failure.
- A user whose day cannot be finalized (damaged data, a database error) does not stop the others: the
  transaction of that day is rolled back, the failure is logged without naming the user, the run goes on
  with the next user, and the command ends with exit code 1, so `cron:run` says FAILED and writes no
  heartbeat until somebody has looked.
- Two runs at once are safe: the account lock makes them take turns, and the second finds the day final.
  A log that arrives while its day is being finalized is either part of the final day or refused with
  `day_finalized`, never stored and left out (a test runs both as real processes).

**Known limits, accepted for the pilot** (from the audit of this step):
- Limits and finalization always use the current rule table. Stored rows name the version that produced
  them, but there is no way yet to load an older one. Before a second rule table (`v2`) is released,
  `RuleSets` has to give a version by name, and days of a `v1` plan have to be finalized with `v1`.
- If 50 or more users fail in every run (damaged data), they fill the batch and the users behind them
  are not reached. The run fails and writes no heartbeat, so it is seen; nothing is lost.
- `not_yours` tells that an id is in use by another account. Ids are random UUIDs chosen by the app, so
  this cannot be used to find one.
- `POST /logs/sync` has no rate limit of its own. A batch of 200 corrections costs about 1,500 queries
  under the lock of the caller's own account. To be looked at with the limits of step 11.
- The 20 seconds of `days:finalize` do not count the time it waits for an account lock.
- A move across the date line of more than 24 hours (from a zone 11 or 12 hours behind UTC to one 13 or 14
  hours ahead) leaves one date without any instant. That day cannot be checked in and is finalized as
  missed. If it is a Monday, the weekly baseline of that week is stored for the Tuesday and stays on
  Tuesdays from then on. No user of the pilot lives there; to be put right by taking the Monday from the
  weekday instead of from the stored instant.
- The read operations (`GET /days`, dashboard) read plan, progress and days in separate statements. A
  finalization in between can make one answer show a day as provisional that is final a moment later.

**Export and deletion.** `smoke_logs`, `day_summaries`, `user_progress`, `xp_events`, `plan_history` and
`timezone_history` are registered with exporter and eraser (the schema guard fails otherwise). The export
members are `planHistory`, `timeZoneHistory`, `smokeLogs` (deleted logs too, with `deletedAt`), `days`,
`progress` (absent before the onboarding) and `xpEvents`. The two due instants of `user_progress` are the
schedule of the cron job and are not exported.

**No data to carry over.** The migrations of this step only create tables. Nothing was deployed before
them, so there is no plan without a history and no backfill; a local database from before step 4 is
recreated.

**Left for later steps:** duels and leagues read final days (step 5); badges and health milestones (§4.10)
and the feed (step 6); the reminder that a day is still open (step 7).

### 4.7 Friends (step 5, first part)

**Invite code (FR-FRND-01).** Every user has one code: 10 characters out of `23456789ABCDEFGHJKLMNPQRSTUVWXYZ`
(no 0, 1, I or O), made by a secure random generator at the first `GET /me/invite`. That is 50 bits: a code
cannot be guessed. Input in small letters is accepted. `POST /me/invite` replaces the code, and the old one
stops working at once. A code that is taken already is not given out again: after 5 tries in a row the request
fails, because that does not happen by chance. The link is `<app address>/invite#<code>`. The code is behind
a `#`, which a browser never sends to a server, so it is in no access log.

**No id of a person in a URL.** A path ends up in server logs like a query string (§4.4). So every operation
about another user takes the user id in the body: `POST /friends/remove {userId}` and not `DELETE /friends/{id}`.

**Requests.** Whoever has the code can ask its owner, and nothing else: the owner accepts or declines.

| Action | Rule |
|---|---|
| Send (`POST /friends/requests {code}`) | Stores a request. The answer shows name and avatar of the owner, so the sender knows whom they asked. Sent again, nothing changes. If the owner had asked the sender before, both have agreed: the request is accepted at once |
| Refused | `invite_not_found` (404): nobody has the code, or one of the two has blocked the other. `own_invite`, `already_friends`, `friend_limit_reached` (409) |
| Accept | Only by the one who was asked. The friendship keeps who asked and when |
| Decline, withdraw | The request is deleted. The other one is not told, and can ask again |
| Remove | Ends an accepted friendship for both. An open request is not removed this way |

**Limit (FR-FRND-04).** For every user, friends and own open requests together are at most 50. A request
that is sent takes its place among the sender's 50 at once, and keeps it when it is accepted. So a new
request is refused when the sender is at 50, and an acceptance is refused when the one who accepts is at 50.
Requests from others do not count: otherwise strangers with the code could fill the list. Nothing is ever
refused because of the other user's count. That count is nobody else's business: a refusal would tell a
stranger with the code, or somebody who was only asked, how many friends a user has.

**Blocks (FR-FRND-02).** A user can block whom they can see: a friend, or somebody with an open request in
either direction. Anybody else is answered `friend_not_found`, as a user id that does not exist is, so the
answer does not tell whether an id exists. A block deletes the friendship or request and hides the two from
each other: for both, the other one's invite code seems not to exist. Blocking again changes nothing. Only the
blocker sees the block (`GET /friends/blocked`) and can lift it. Lifting does not bring the friendship back.
Nobody learns who has blocked them, not even from their own data export.

**What friends see (FR-FRND-03).** Name, avatar, level, XP, the two streaks (current and longest), and since
when they are friends. The values are the stored ones, as they were when the friend's last day became final.
A friend's open days stay the friend's own business (§4.6 shows them to the user alone). A friend never
sees counts, limits, the baseline, streak freezes, the time zone or the time of a log. Somebody with an open
request sees name and avatar only. Reduction in percent comes with the leagues (§4.9). Of the badges a friend
sees which ones a friend holds and never when they were earned (§4.10). Health milestones follow the user's
own setting, with the second part of step 6.

**Locks.** Every change locks the accounts of both users first, in the order of their ids. Two requests that
cross each other cannot wait for each other, and two acceptances at the same moment cannot pass the limit
together. If an account was deleted while the request waited, the answer is the same as for a user who was
never there. Lifting a block changes a row of the blocker alone and locks that account only.

**Export and deletion (FR-ACC-07, FR-ACC-08).** The export holds the invite code, the friendships and open
requests, and the blocks the user has set. Of the other user it holds the id and nothing else. Deleting an
account deletes its code, every friendship and request it is part of, and every block in both directions.

**Known limits, accepted for the pilot:**

- **No rate limit on friend requests.** A code has 50 bits, so guessing is hopeless, but somebody who has a
  code can send, be declined and send again without end. Blocking stops it. Belongs with the limits of step 11.
- **An invite code does not expire.** It works until the user replaces it.
- **A declined request leaves no trace**, so the sender does not learn it. A notification could tell (step 7).
- **A block can be told from a decline.** After a decline the sender can ask again and gets `pending`. After
  a block the code seems not to exist. That is the same answer as after a renewed code, so the sender cannot be
  sure, but can guess.
- **A replaced invite code is free again.** The generator could give it to another user (one chance in 2^50
  per new code). Somebody who still has the old code would then ask that user.
- **No test with two requests at the same moment.** The tests show that every change waits for both accounts
  (with a second database connection) and that the limit holds one request after the other.

### 4.8 Duels (step 5, second part)

Decided by the owner: friends see percentages, never counts, limits or the baseline; the detail shows the
reduction of every duel day; a running duel ends without a winner when the two stop being friends; when an
account is deleted, its running duels are forfeits without XP for the user who is left.

**Own calendar.** Each of the two is rated over their own local days (§4.6). An accepted duel starts for
each on their own next local day and is exactly N dates of that calendar (FR-COMP-02). So the two sides can
start on different dates, and the detail numbers the days from 1.

**Lifecycle (FR-COMP-01, §5.3).**

| Status | How it is reached |
|---|---|
| `proposed` | `POST /duels {opponentId, periodDays}`: a user with a plan challenges a friend for 7, 30, 90 or 180 days |
| `declined` | The friend declines. The duel stays in both lists |
| `expired` | 72 hours pass without an answer. This is decided by the clock, as the grace period in §4.6: an expired proposal is shown as expired and can be answered or taken back by nobody, also before the cron step has written the status |
| (deleted) | The challenger takes an open proposal back. Or the two stop being friends, or one account is deleted, while it is a proposal |
| `active` | The friend accepts, within the 72 hours, with a plan of their own |
| `completed` | The last day of both is final. Decided by the cron step |
| `cancelled` | The two stopped being friends while it ran (removal or block). No winner, no XP |
| `forfeited` | One account was deleted while it ran. The other user keeps the duel, without a winner and without XP |

A running duel cannot be given up. Leaving it means ending the friendship, which ends it for both without a
result.

**Limits (FR-COMP-05).** Two friends have at most one open duel (proposed or running), whoever proposed it.
A user has at most 5 open duels: running duels and own proposals count. Proposals from others do not count
until they are accepted: otherwise friends could fill somebody's list. The limit is checked for the
challenger at the proposal and for the friend at the acceptance. An expired proposal takes no place, and a
new proposal to the same friend marks it as expired on the way.

**Score (FR-COMP-03, FR-PLAN-07, §5.4).** `CompetitionScoreCalculator` with the frozen baseline: the baseline
entry valid on the side's first day, at least the minimum of the rule table. A day with a check-in counts
with its count. A day without one counts as the baseline, or as what was logged when that is more.

- While the duel runs, the standing is provisional. It counts the duel days up to yesterday, and today once
  today is checked in (the rule of the projection in §4.6). A day without a check-in counts as missed even
  while it could still be checked in.
- The decision reads the final days of both sides and stores per side the frozen baseline, the exact totals,
  smoke-free days, check-ins and XP, with the rules version (NFR-04). The winner comes from
  `CompetitionScoreComparator`: more reduction (compared exactly), then more smoke-free days, then more
  check-ins. Equal on all three is a draw.
- XP by `XpCalculator::forDuel` (won 100, draw 50, lost 20 in v1), paid to a side only for a reduction above
  zero of its own (decided by the owner on 2026-11-24, as for the leagues, §4.9): two who both do nothing
  draw, and would otherwise collect the XP of a draw week after week. The winner is stored all the same. It goes to the ledger with the user's own
  local date of the decision, and to `user_progress` with the level recalculated, in the transaction that
  decides the duel. A reward of 0 writes nothing.

**What the opponent sees (FR-FRND-03).** Of the opponent's side: smoke-free days, check-ins and counted days,
and for each day that counts one of four levels. While the duel runs: who is ahead (`ahead`, `level`,
`behind`, by the comparison that decides the winner, over the days that count so far, once both have one), and
no percentage. Once the duel is decided: the reduction of both sides in whole percent (negative when over the
baseline). The user's own percentage is shown to the user all the time. A day is never a number:

| Level | The day |
|---|---|
| `smoke_free` | checked in without a session |
| `well_under` | checked in with at most half of the frozen baseline |
| `under` | checked in below the baseline |
| `not_under` | at or over the baseline, or not checked in |

**Of the other side, final days only.** The user's own side follows the logs at once: the days up to
yesterday, and today once it is checked in. Everything about the opponent (smoke-free days, check-ins, counted
days, day levels) covers the opponent's final days only, and who is ahead is decided over the final days of
both sides, once both have one. A final day is two days old and cannot be changed by anybody. The price: the
standing lags two days, and a 7-day duel shows its first one on its fourth day.

The figures are coarse and late on purpose, after three audit findings:

- The first version showed every day in percent with one decimal. That gives everything away: two days that
  differ by one session differ by exactly 100 ÷ baseline percent, so a friend could calculate the baseline
  and from it the count of every day. The owner chose levels and whole percent.
- A whole percentage of a running duel still moves every day. A friend who notes it daily can take the
  differences: on the first day the total is that day's reduction, and each later change is about that day's
  share of the baseline. The owner chose: while a duel runs, only who is ahead.
- "Who is ahead", computed live, could be found out by trying. A user can change the own logs for 48 hours:
  set a total, read the standing, change one log, read again. The standing flips where the own reduction
  passes the opponent's. About seven tries give the opponent's reduction of a week to one or two percentage
  points, on the same day. The owner chose: final days only. A user's final days cannot be changed, so each
  of the user's days is one fixed comparison and no more.

The user's own days are shown as levels too; the exact numbers of one's own days are in `GET /days`. The
server keeps the exact totals and decides the winner with them, so two sides can show the same whole percent
and one of them wins. The export holds the user's own exact result.

Never shown: the baseline, a count, a limit, or the totals a percentage was made from. When the two are not
friends any more, each sees the own side of their past duels, with its outcome, and neither the name nor
the side of the other.

**No id in a URL** (as §4.7): the duel id is sent in the body, also for reading one duel (`POST /duels/show`).

**Cron step `competitions:finalize`.** Third step of `cron:run`, after `days:finalize`, so a duel is decided
in the run that makes its last day final. Per run at most 50 proposals expire and at most 50 duels are
decided, proposals first; the rest follows a minute later. Every item is one transaction with both accounts
locked in the order of their ids, and is looked at again after the locks: a duel that was answered, taken
back or cancelled in the meantime is left alone. An item that fails is rolled back, logged without any id
and counted; the others are still done, and the run then fails visibly, without a heartbeat (as §4.6).

**Locks.** Proposing, accepting, declining and taking back lock both accounts first, in the order of their
ids, and read the duel again after that. Lists and details lock nothing. A duel that is gone after the wait is answered
`duel_not_found` after the transaction, so what happened in the meantime stays. The table has no CHECK that
the two ids differ: MariaDB allows none on a column with `ON DELETE SET NULL`. The code makes sure of it.

**Friends (§4.7).** Removing a friend and blocking delete the proposal between the two and cancel their
running duel, in the same transaction.

**Export and deletion (FR-ACC-07, FR-ACC-08).** The export lists the user's duels with the user's own side:
role, dates, outcome, and the own result as it was scored. Of the opponent it holds the id. Deleting an
account deletes its proposals, turns its running duels into forfeits and empties its side of every other
duel: id, first day and result. A duel that belongs to nobody any more is deleted.

**Known limits, accepted for the pilot:**

- **What the final figures still tell.** The whole percentage of a decided duel, with the levels of its days,
  narrows the possible baselines without fixing one (an audit counted hundreds of candidates for a 7-day
  duel) and gives a lower bound for the baseline. A side at exactly 100 % had no session. Accepted: a result
  needs a figure.
- **Who is ahead still tells something, slowly.** Every day that becomes final gives one fixed comparison in
  each competition two friends share: their duel and up to four league periods (§4.9), of which the short
  ones say the most. A user can choose what to log on a day before it is final, and so place the threshold.
  The two users' days become final at different hours, so a comparison can be read twice, before and after
  the other one's day is in. "Level" says that the two are exactly equal. An audit estimated that somebody who
  logs made-up values for a few weeks, with two days of waiting for each answer, could narrow a friend's
  reduction of a week to about one session. The only way to tell nothing is to show nothing until the result
  is final. The owner chose a standing that means something; this is the price, written down so that it can be
  decided again.
- **The standing compares each side's own final days.** They can differ by a day or two in number, because
  each user's days become final by their own clock.
- **Shown days use today's rule table.** A completed duel's days are worked out again from the stored days
  and the stored baseline. After a new rule version the levels could disagree with the stored totals. To be
  settled when rule versions become selectable (§4.6).
- **Leaving instead of losing.** Whoever is behind can end the friendship, and the duel ends without a
  result. The owner chose this over "the one who leaves loses", which would punish a block for good reason.
- **Declined and expired proposals are kept** until one of the two accounts is deleted. The list shows the
  100 newest duels.
- **A failing duel is tried again every minute.** With 50 or more of them, the ones behind are not reached
  (as in §4.6). The run fails visibly.
- **Badges** for duels ("First duel won", "5 duels won") are awarded when a duel is decided, from the stored
  results (§4.10).
- **XP by arrangement.** Two friends can agree to lose in turns: 120 XP per pair and week, each with a
  reduction above zero of their own. Accepted: a week of real days is the price.
- **A reduction is measured against the baseline that counts,** which is at least 1.0 a day (FR-PLAN-07).
  Somebody who smokes less than one session a day has a reduction by doing what they always do, and is
  rewarded for it. The rule closes the case of doing nothing, not this one.

### 4.9 Leagues (step 5, third part)

A league is the user and their friends over a calendar period, ranked by reduction (FR-COMP-06). There are
four period types, and every user is in the league of each type all the time.

**Periods.** Calendar-aligned, the same dates for everybody, each user in their own time zone (§4.6):

| Type | Key | Dates |
|---|---|---|
| `week` | `2026-W47` | Monday to Sunday of the ISO week. The year of the key is the ISO year: 2027-01-01 is in `2026-W53` |
| `month` | `2026-11` | the calendar month |
| `quarter` | `2026-Q4` | three months from January, April, July or October |
| `half_year` | `2026-H2` | six months from January or July |

**The score of a user for a period** does not depend on who looks. It uses the scoring of the duels (§4.8,
§5.4): the user's own days of the period, from the first day of the plan if that is later (FR-COMP-06: "rated
over the days since joining"), against the baseline valid on that first counted day, frozen (FR-PLAN-07). A
league is the same scores, ranked per viewer among the viewer and the viewer's friends of today.

**Final scores.** When `days:finalize` makes a day final that is the last day of a period, it stores the
user's result for that period in the same transaction: frozen baseline, exact totals, smoke-free days,
check-ins, counted days, rules version. One row per user, type and period in `league_results`, never changed
afterwards except for the rank (NFR-04).

**Rank and reward (FR-COMP-08, OQ-8).** The cron step `competitions:finalize` ranks a stored result when every
friend of that user is settled for the period: the friend has a stored result, or cannot get one (no plan, or
a plan that started after the period). A result that has to wait is looked at again 15 minutes later. After 7
days of waiting it is ranked with the results that are there: a friend whose days cannot be finalized must
not hold up everybody else for ever.

- The rank is 1 plus the number of participants who are better: more reduction (compared exactly), then
  more smoke-free days, then more check-ins. Equal on all three share the rank (1, 1, 3).
- Participants are the user and the friends who have a result. With at least `leagueMinParticipants` (3 in
  v1), rank 1 to 3 earns `XpCalculator::forLeague` XP (150 / 100 / 50, times 1, 2, 3 or 4 by period type).
  Only a result with a reduction above zero earns it (decided by the owner on 2026-11-23, after an audit):
  otherwise three friends who all do nothing share rank 1 and collect its XP every week. The rank is stored
  all the same, with 0 XP. It
  is written to the ledger and to `user_progress` as the XP of a duel is (§4.8).
- The rank is the user's rank among the friends of that moment. It is stored with the number of participants
  and the XP, and never recalculated.
- Per run at most 50 results, each in one transaction that locks the account of its user and reads the result
  again. A result that changed in the meantime, or whose account is gone, is left alone. A result that fails
  is rolled back, logged without any id and counted, as a duel (§4.8).

**What a user sees (FR-FRND-03, FR-COMP-08).** `GET /leagues?type=…&period=…` (`period` is a key, or `current`).

| | While the result is not final | Once the user's rank is stored |
|---|---|---|
| Own entry | own reduction in whole percent over the days that count so far, and own rank: one more than the number of friends who are ahead, each over the days that are final for both | own final percent, rank, and the stored reward |
| A friend's entry | ahead of the user, level, or behind. No rank and no percentage | rank, and the percent of a stored result over at least 7 counted days |
| Always | name, avatar, smoke-free days, check-ins, counted days | |

- The user's own entry follows the logs at once, as in §4.8: the days up to yesterday, and today once it is
  checked in. Of a friend all of the friend's final days are shown, and nothing else.
- **Two members are compared over the days that are final for both** (decided by the owner on 2026-12-08,
  FR-COMP-08): up to the earlier of the two last final days, each from their own first day of the period or of
  the plan. A member with a stored result has every day of the period final; two stored results are compared as
  they are, and a stored result against somebody whose days are final only up to an earlier day is read from
  the day records up to that day, against the frozen baseline. A day that is final for one of the two only
  moves nothing, and the two always see the same about each other. Before, each side was compared over all of
  its own final days, so one side could have more days in the comparison than the other. The user's own days in
  a comparison are still final days only, so nothing can be found out by trying (§4.8 says why). The user's own
  rank is one more than the number of friends who are ahead in this comparison, and needs a final day of the
  user. `LeagueComparison` is the one place that decides it, shared with "overtaken in a league" (§4.15 "Part
  3c").
- **A friend who cannot be compared** (final days, but none that is final for the user too, e.g. a friend who
  joined after the user's last final day) is listed with what is always shown of a friend, with no standing,
  after those who are behind and before the entries without figures. Such a friend does not count for the
  user's rank.
- **A stored result against days still open on the other side.** A stored result holds the whole period. When
  the other side has fewer final days, the member with the stored result is compared over the days up to the
  cutoff, read again from the day records with the rules in force now. There is one rules version (§4.6). When
  a second one comes, this read must use the version the stored result was scored with (`rules_version`), or
  the two readings of the same days could differ.
- **Friends are not ranked against each other while the result is not final.** An audit showed why: somebody
  can add accounts of their own as friends, give each a result they choose, and read every day where a real
  friend stands among them. With 48 such accounts that is the friend's reduction to two percentage points,
  day by day: the moving percentage the owner ruled out for duels. Against the user alone it is one
  comparison a day, as in a duel. The list is ordered by group (ahead, the user, level, behind) and by name
  inside a group, so the order tells nothing more.
- **A friend's final percentage needs 7 counted days.** Somebody who joined on the last days of a period has
  a result over one to three days, and its percentage would be nearly the figure of a single day. Such a
  friend has a rank and no percentage. The user's own percentage is always shown to the user.
- A friend without a final day in the period (no plan, a plan that starts later, nothing final yet) is listed
  last, without figures. While the user has no final day in the period, nobody is ahead or behind: friends
  with a final day are listed by name, with their figures.
- A final league is made of stored results: a friend without one is listed without a rank. The list is
  ranked among the friends of today. The stored reward is the one of the moment it was decided, and the two
  can differ when friendships changed.
- A period that has not begun for the user is answered `league_not_found`. A user who has not done the
  onboarding has no calendar yet and is answered `plan_required`, here and for the XP ranking.

`type` and `period` are query parameters. They name a kind of period and a calendar period, and say nothing
about a person (§4.4).

**Weekly XP ranking (FR-COMP-07).** `GET /leagues/xp`: the user and their friends by the XP that became
theirs in the current ISO week. The week is the viewer's: from the start of the viewer's Monday to the end of
the viewer's Sunday, as two instants, for everybody in the list. It is the sum of the ledger entries written
in that time. So it counts final XP only, like everything friends see of each other's progress (§4.7), with one exception:
the XP of a reaction (§4.13, at most 10 a day) is booked and counted at once. The XP of
a day appears when the day is final, two days later. There is no reward for this ranking: XP for XP would
feed itself. XP is among the things friends see (FR-FRND-03), so the numbers are shown.

**Export and deletion.** `league_results` belongs to one user: the export lists the rows with the user's own
exact result, and deleting the account deletes them. A friend's stored rank is not changed when a user is
deleted.

**Stored for good.** The repository inserts a result once. Later writes change the time of the next look and
set the rank, the participants and the XP while they are still empty, and nothing else: a period that was
scored twice by mistake would keep its first score and its rank, and no reward could be paid twice (NFR-04).
A result that fails to be ranked is looked at again 15 minutes later, like one that waits, so it is not the
first of every run.

**Known limits, accepted for the pilot:**

- **What the final figures tell.** A new friend sees the user's final percentages of past periods, back to
  the first one both have a result for. A final percentage over a week narrows the possible baselines and
  totals without fixing them (§4.8). Smoke-free days and check-ins of a running period, looked at daily, tell
  for each day whether it was checked in and whether it was smoke-free: less than the day levels of a duel,
  but for every friend and on the same day.
- **The stored number of participants** can include somebody who is no friend any more.
- **A period whose last day is skipped** by a move across the date line (§4.6) gets no stored result.
- **Ranks are among today's friends.** Adding friends who did badly shortly before a period is ranked improves
  the own rank. Accepted for a pilot among friends.
- **The XP of a day counts in the week it became final,** not in the week of the day. Sunday's XP is in the
  next week's ranking.
- **Badges** ("League champion") are awarded when a rank is stored (§4.10).

### 4.10 Badges and health milestones (step 6, first part)

**Badges (FR-GAME-08, Appendix B).** Seventeen badges, each with a fixed key (`Badge`). The domain's
`BadgeEvaluator` says which badges a set of facts justifies. It names a badge every time its condition holds,
and the storage keeps the first award, so nothing is given twice. A badge that follows a stored total (the
longest streaks, the duels won) is made up for at the next occasion if it was missed once. A badge of a
single day (`first_smoke_free_day`, `limit_halved`, `target_reached`) is not: it is awarded with that day or
with the next day of its kind. The thresholds (7, 30, 100, 365 days, 5 duels, 50 reactions) are part of what a
badge is, so they are constants of the domain and not numbers of the versioned rule table.

| Badge | Justified by |
|---|---|
| `first_check_in` | a checked-in day |
| `first_smoke_free_day` | a checked-in day without a session. A day without a check-in is never smoke-free |
| `check_in_streak_7`, `_30`, `_100`, `_365` | the longest check-in streak has that length |
| `under_limit_streak_7`, `_30` | the longest under-limit streak has that length |
| `limit_halved` | a kept day (checked in, at or under the limit) whose limit is at most half the limit of the first day of the plan. A plan that began with a limit of 0 has nothing to halve |
| `target_reached` | a kept day whose limit has arrived at the target that was valid on that day, in a plan whose first limit was above that target. For "quit" that is a limit of 0, which the weekly baseline reaches after about a month without a session. Not reached: a limit that was the target from the first day, and a target the user set above the limit later (the limit then goes up to it). An audit found both before the first push |
| `first_duel_won`, `five_duels_won` | the number of decided duels the user won with a reduction above zero (§4.8). A draw, a cancelled duel and a forfeit are not won |
| `league_champion_week`, `_month`, `_quarter`, `_half_year` | rank 1 of a league period of that type among at least three (the minimum for the XP of a rank, from the rule table), with a reduction above zero (§4.9). A shared rank 1 makes both champions |
| `cheerleader` | 50 reactions sent. Awarded from the second part of step 6 on, which brings the reactions |

**When a badge is awarded.** Only from what is final, in the transaction that makes it final (`AwardBadges`):
when `days:finalize` makes a day final, when `competitions:finalize` decides a duel (the winner only) or
stores a league rank. A check-in alone earns nothing: the day can still be changed for 48 hours. `awarded_at`
is the time of that step. If the step fails, the badge is rolled back with it. A badge is never taken back,
also not when the streak breaks or a friend leaves the league afterwards.

**The first limit** of `limit_halved` is calculated from the calendar (the baseline and the plan terms of the
first day of the plan), not read from the stored first day. Both are the same as long as the rule table of the
first day is in force. To settle with the first new rule version (§4.6).

**Celebration (FR-GAME-06).** `GET /me/badges` lists the badges with their time. An app celebrates a badge
it has not shown yet, on each device once. There is no `badge_earned` entry in the events of a day: a day
event carries a number, a badge a key, and two of the three occasions are not days.

**What friends see (FR-FRND-03, decided by the owner on 2026-11-23).** `GET /friends` lists the keys of the
badges each friend holds, and no time. Somebody with an open request shows none. A date would say more than
the badge: the day of `first_smoke_free_day` is a day with a count of zero. Known limit: somebody who looks
at the list every day sees on which day a badge appeared, which is two days after the day itself. Accepted:
the activity feed (second part of step 6) announces badges to friends by design (FR-SOC-01).

**Health milestones (FR-GAME-09, Appendix C).** Eight fixed spans of elapsed time since the last session, from
20 minutes to 15 years. A month counts as 30 days and a year as 365 days: the sources give round figures, and a
fixed span needs no calendar and no time zone. `GET /me/health-milestones` works them out at the moment of the
request from the user's last log that is not deleted (`smoked_at`), and stores nothing:

- **No logged session:** the milestones count from the end of the day of the last session before joining,
  if the user names it in the plan (`lastSessionBefore` of `PUT /me/plan`, decided by the owner on
  2026-11-24): somebody who quit before joining would otherwise see none. The end of the day, so that the count
  never says more than the user did. Without that day `since` is null and the list is empty: the app does not
  know when somebody smoked last who never logged a session.
- **The named day** is before the first day of the plan (a session of a day of the plan is logged) and not
  before 1900. It can be named, changed or taken away with every `PUT /me/plan`: `PUT` replaces the plan, so
  a request without the day takes it away. A client must send the whole plan, the day too (an audit pointed
  out the trap). It is the user's own statement and moves nothing a friend sees beyond what §4.11 says.
- **A new session starts the count again.** A deleted log is no session.
- **Vaping only** (`vapingOnly`): every logged session was vaping, or, without a log, the plan names vaping.
  The apps then say that the evidence differs. The texts, their sources and the disclaimer (LEG-04) are in
  the apps.
- **Known limit:** the app knows the logged sessions only. Somebody who stops logging reaches every
  milestone. This view is for the user alone, who knows better.

**What friends see of the milestones** is the user's own setting (decided by the owner on 2026-11-23): see
§4.11.

**Known limits.**

- **The log queries of the milestones.** The last session and the products used are read from the index
  (user_id, deleted_at, smoked_at, product_type) of `smoke_logs`: the last session from the end of one index
  range, the products from the index without the logs. The last session up to a day (§4.11, with
  `local_date <= ?`) is not helped: `local_date` is not in that index, so it still reads the logs of the
  user up to that day. About 7,000 rows for a year of heavy logging, some tens of milliseconds.
- **Compacting old logs** (§11, planned for logs older than 12 months) must keep the last session and the
  products of a user, or the milestones of somebody who quit a year ago start again from nothing.
- **Vaping only** looks at every log there is. Somebody who smoked for a year and vapes since last month is
  not "vaping only".
- **A failing badge step fails its day, duel or rank,** which is tried again at the next run, like every
  other part of that step. A badge is never worth an inconsistent result.
- **Badges by arrangement:** two accounts of one person can win duels against each other, as they can earn the
  XP of a duel (§4.8).

**Export and deletion.** `user_badges` is registered with exporter and eraser. The export member `badges`
holds key and time. The health milestones of this view are not stored and so not exported: the logs they are
calculated from are. (Those that friends may see are stored, §4.11.)

### 4.11 Health milestones for friends, and the settings (step 6, second part)

**The setting (FR-GAME-09, decided by the owner on 2026-11-23).** Every user chooses what friends see of the
health milestones: `from_two_weeks` (the default: the milestones from two weeks on), `private` (none) or
`all` (also 20 minutes and 12 hours). `GET /me/settings` and `PUT /me/settings`; a change counts at once.
Stored in `user_settings`, one row per user, made by the first choice: no row means the defaults. The
notification settings of step 7 will join it.

**The switch for the feed (FR-SOC-01, decided by the owner on 2026-11-25).** The settings have a second
member, `showInFriendsFeed` ("show my achievements in my friends' feed"), `true` by default. What it does is
in §4.12. A `PUT /me/settings` needs both members: a client that does not know the switch must not turn it
off by leaving it out. A value that is not `true` or `false` is `wrong_type`.

**Milestones for friends are reached for good.** A friend does not see where the user stands now (that is
`GET /me/health-milestones`, for the user alone, §4.10). A friend sees which milestones the user has reached
at some time:

- `days:finalize` stores them in the transaction that makes a day final (`AwardMilestones`): from the last
  session logged for that day or a day before it, to the end of that day. A session of a day that is not final
  does not count (§4.8: of another user only final days are shown).
- **A day named before joining** (§4.10) counts for friends from the first day of the plan only: the days
  before it are the user's word, the days of the plan are confirmed by check-ins. Without a logged session and
  without a named day nothing is stored, because nothing says that the user does not smoke.
  Named later, when days of the plan are final already, it lets the next final day store every milestone
  those days reached, so friends see several appear at once in the list and the feed. That tells them that
  the user now says they do not smoke, and not the named day: nothing a friend sees has a time. Taken away
  again, nothing stored is taken back.
- **Only confirmed time counts** (confirmed by the owner on 2026-11-24). A day without a check-in is not a day without a session (FR-LOG-03, as for
  the smoke-free day and the under-limit streak): the count begins again at the end of the last day without
  a check-in, if that is later than the last session. So a day without a check-in stores nothing, and an
  account that logs one session and is never opened again reaches nothing for friends. An audit found that
  such an account would otherwise have collected every milestone up to "15 years". The user's own view
  (§4.10) is not changed by this: it counts from the last logged session, and only the user sees it.
- A milestone is stored once, with the moment it was first reached, and never taken back. So a relapse does
  not show: the list of a friend only ever grows. This is less than "the milestones as they stand", which
  would tell friends the day of every session after a long pause.
- `GET /friends` (and the answer to an accepted request) lists the keys the friend's setting allows, without
  a time. Somebody with an open request shows none.
- With `all`, the two short milestones appear after the first day with a logged session that ends 12 hours
  after it. They say little, which is why they are not in the default.

**Known limits.**

- **A milestone that appears tells a date.** Somebody who looks at the friend list every day sees on which
  day a milestone appeared: two days after the day that completed the span. Counted back, that is the day of
  the user's last session or last day without a check-in: for `circulation` 14 days before, for `breathing`
  30. So a friend who watches closely learns, once per milestone, roughly when the user stopped. It is what
  the milestone says, with a date. A relapse does not show, and the list never shrinks except by the setting.
  Accepted with the setting: the user can choose `private`.
- **What the setting itself tells.** A list that becomes empty at once says that the user chose `private`
  (nothing else empties it, but for a stored value this version does not know, see below). `heart_rate` or `carbon_monoxide` in a list says that the user chose `all`.
- **The moment of appearance** is the user's midnight plus 48 hours, as for streaks and levels: a friend who
  asks very often can tell the user's time zone from it.
- **A milestone whose moment falls on a day with a later session** is not stored: by the end of that day the
  count has begun again. The user's own view showed it for some hours.
- **A stored setting value the code does not know** is read as `private` (decided by the owner on
  2026-11-23): the friend lists and feeds that include that user answer and show none of the user's
  milestones. The API stores no such value; only a later version or a hand on the database does. The user's
  own `GET /me/settings` and the data export say `private` too, and the stored value stays until the user
  chooses again.
- A milestone stays when the logs it came from are deleted with a later correction: a final day cannot be
  changed, so this cannot happen after the fact.
- The last session up to a day is read from all logs of the user (§4.10 "Known limits").

**Export and deletion.** `user_milestones` and `user_settings` are registered with exporter and eraser. The
export members are `healthMilestones` (key and the moment it was first reached) and `settings` (`milestoneSharing`
and `showInFriendsFeed`, the defaults when the user never chose).

### 4.12 Activity feed (step 6, second part)

**What is written (FR-SOC-01).** An entry is written in the transaction that makes its fact final
(`PublishToFeed`), never from an open day:

| Entry | Written when |
|---|---|
| `level_up` | a step raises the level: a final day, the XP of a decided duel or of a league rank. One entry per step with the level reached, also when the step passed two levels |
| `badge_earned` | a badge is stored for the first time (§4.10) |
| `duel_won`, `duel_draw` | a duel is decided, for a side with a reduction above zero (§4.8). The entry keeps the id of the other user. A lost duel is not announced |
| `health_milestone` | a health milestone is stored for the first time (§4.11) |

Streak milestones (FR-SOC-01) are in the feed as their badges: the check-in streaks of 7, 30, 100 and 365
days each have one, and a second entry for the same day would say the same twice.

**What a user sees.** `GET /feed`: the 50 newest entries about the user and the user's friends that the user
may see, the newest first.

- **Friends only.** Somebody with an open request, a removed friend and a blocked user are not in it, from
  the moment the friendship ends. An entry whose account is gone is left out.
- **No time (decided by the owner on 2026-11-23: badges without dates).** An entry has no time, and its id is
  random: the ids of users and logs begin with their time, a feed id must not. The order is by a counter
  that is never sent.
- **Staying out of the friends' feeds (decided by the owner on 2026-11-25).** The setting
  `showInFriendsFeed` (§4.11), "show my achievements in my friends' feed", is on by default. Off, no entry
  about the user is shown to anybody else, from the moment of the change; nothing is deleted, and switched on
  again the entries are back, with those written meanwhile. The user's own feed does not change. The friend
  list still shows the state (level, badges, milestones as their setting allows): the switch is about the
  feed only.
- **Health milestones of a friend** are shown as far as that friend's setting allows at the moment of the
  request (§4.11). The own ones always.
- **The opponent of a duel** is named to the opponent and to friends of the opponent (decided by the owner
  on 2026-11-23). Everybody else reads "won a duel". An opponent who stays out of the feed is named only
  to themselves and to the user whose entry it is (who played the duel): to everybody else a friend's entry
  about a duel against them is shown, since it is the friend's, but reads "won a duel".
- **Reactions** follow the feed (§4.13): an entry hidden by the switch cannot be reacted to
  (`feed_entry_not_found`, as for an entry that does not exist), and a reaction sent to it before stays
  stored but is shown to nobody but the owner of the entry, who sees who reacted as before.
- An entry with a value this version of the code does not know (after a roll-back) is left out. Only a duel
  entry has an opponent, whatever a row says.

**Known limits.**

- **The feed tells when, roughly.** An entry appears about two days after the day it is about, and somebody
  who reads the feed often sees it appear. That is what a feed is for; what the badges and milestones tell
  with their day is in §4.10 and §4.11. A user who does not want that can stay out of the friends' feeds
  (above).
- **What the switch itself tells.** A friend who sees a user's entries vanish, or reads "won a duel" where
  the opponent was named before, can tell that the user switched off. The friend list still shows the level
  and the badges, so a friend can also see that something was reached without an entry.
- **Entries the user may not see never shorten the feed:** the entries are read 200 at a time until 50 are
  found or none are left (an audit found that friends who all begin in the same week have hundreds of hidden
  health milestones among them). The entries of a friend who switched `showInFriendsFeed` off are not read at
  all (an audit of 2026-12-02: read only to be left out, a long history of theirs was paged through on every
  request).
- **After a roll-back** a row whose type this version does not know is left out when it is read from the
  database, so a page of 200 can come back short and end the reading early: the feed can then be shorter
  than 50 until newer entries arrive. Accepted for a state that should not last.
- **A lost duel is not announced by the loser's entry, but it can be read:** somebody who is a friend of both
  sees "won a duel against" the loser in the winner's entry. That follows from naming the opponent to the
  opponent's friends.
- **Duel results are new to friends.** The friend list does not show them. An entry says that a user won or
  drew a duel with a reduction of their own: no count, no limit, no baseline.
- **A new friend sees the newest 50 entries,** also those from before the friendship, as the friend list shows
  every badge from before it.
- **The order tells a little:** entries of one step are written together (badges, then milestones, then the
  level), so entries next to each other are probably from the same day, and a level next to a duel entry
  probably came from the XP of that duel.
- The accounts of the friends are read in one query, here and in the friend list
  (`UserRepository::findAll`), however many friends there are, and so is their stored progress in the
  friend list (`ProgressRecords::findAll`). Other reads per friend may remain: to settle with the pilot's
  numbers.
- **A level entry after a new rule version** could be written or left out by the first reward under it, if
  the level thresholds changed: the reward compares with the stored level. To settle with the first new
  rule version (§4.6).
- **Entries are kept for good.** A clean-up of old entries can come with the housekeeping job.

**Export and deletion.** `feed_events` is registered with exporter and eraser. The export member `feedEvents`
holds the user's own entries with their time, of an opponent the id only.

### 4.13 Reactions (step 6, second part)

**What a reaction is (FR-SOC-02).** One of three preset keys, `cheer`, `strong` and `keep_going`, on a feed
entry of a friend. No text. `POST /feed/reactions {entryId, reaction}`:

| Rule | |
|---|---|
| To what | an entry the user sees in the feed at that moment (§4.12), and never an own one. Everything else is `feed_entry_not_found`, whether the entry exists or not; an own entry is `own_feed_entry` |
| How many | one per user and entry. Sent again, it changes its key and keeps its time. It cannot be taken back |
| XP (FR-GAME-01) | a new reaction earns `XpCalculator::forReaction` XP (2, at most 10 a day in v1), booked on the user's own day and added to the progress at once: it is no smoking data, so it does not wait for a day to be final. A changed reaction earns nothing. Before the onboarding there is no day and no progress, so nothing is earned |
| Level | reaction XP can reach a level, which is an entry of the feed (§4.12) |
| Badge | the 50th reaction a user sent earns `cheerleader` (§4.10). A changed reaction is not one more |
| Limit (FR-SOC-04) | reactions and nudges together: 30 a day per user (`social.actions`, the rate limiter of §4.5, a day in UTC). The 31st is `429 rate_limited`. A changed reaction counts, and so does one that is refused |

**Who sees a reaction.** The sender sees the own reaction on the entry (`myReaction`). The owner of the entry
sees who reacted (`reactions`: name, avatar and key, oldest first), of those who are friends now. Nobody else
sees who reacted to a friend's entry, or how many did.

**What friends can tell from the XP.** The XP of a reaction is added to the sender's total at once. So the
sender's friends can see the XP on the friend list and in the weekly XP ranking (§4.9) go up by 2 at that
moment, and a level that it reaches as an entry of the feed: that somebody reacted to something just now, not
to what or to whom. It tells nothing about smoking. An audit pointed it out; the owner decided on 2026-11-24 to
keep it so (the alternatives were to leave reaction XP out of the weekly ranking, or to book it with the next
final day).

**Locks.** The step locks the account of the sender, as every step that changes the progress does (§4.5).

**Known limits.**

- **A reaction tells its receiver that the sender read the feed,** and roughly when: the receiver sees it at
  the next request. That is what it is for.
- **XP by reacting** is 10 a day at most, for five taps. Accepted: it is the Duolingo-style reward for being
  there for friends, and it is capped.
- **Reactions to entries that left the feed stay stored** and count for the badge.
- **The weekly XP ranking can be moved by reacting:** up to 70 XP a week, against up to 70 XP for one
  smoke-free day.
- **An entry whose owner deletes the account at the same moment** can answer a reaction with a server error
  instead of "not found". The request changes nothing.
- **A move across the date line** gives two local days within 24 hours, and so twice the daily maximum once.

**Export and deletion.** `feed_reactions` is registered with exporter and eraser. The export has the reactions
the user sent (`reactionsSent`: the id of the user whose entry it was, the key, the time) and, with every own
feed entry, the reactions to it (who, key, time). Deleting an account deletes the reactions it sent and those
to its entries.

### 4.14 Nudges (step 6, second part)

**What a nudge is (FR-SOC-03).** A reminder to a friend to check in, with no text. `POST /friends/nudge
{userId}`:

| Rule | |
|---|---|
| To whom | an accepted friend. Everybody else, the user themself and an id that does not exist: `friend_not_found` |
| How often | once per friend and day of the sender (the day in the time zone of the sender's account). The second is `already_nudged`, whatever became of the first |
| Delivered | only if the friend has a plan and has not checked in on the friend's own today |
| The answer | `204` with no content, the same whether it is delivered or not (decided by the owner on 2026-11-23): whether a friend has checked in today is data of a day that is not final, and friends see final days only (§4.8). The SRS had the nudge for "a friend who hasn't checked in today", which would have shown everybody the check-in state of every friend |
| Limit (FR-SOC-04) | one of the 30 actions a day that reactions count towards too (§4.13). A refused nudge counts |
| Reward | none |

**What the receiver sees.** `GET /nudges`: the friends whose nudges of the user's own today were delivered,
the first one first, as name and avatar. No time. Empty once the user has checked in today (the nudges did
their work), before the onboarding, and for a nudge of somebody who is no friend any more. A push message
comes with step 7.

**What is stored.** Every nudge that was taken, also the ones that were not delivered: the sender's limit of
one per friend and day needs them, and the sender must not be able to tell the two apart by sending again.

**Known limits.**

- **A nudge tells its receiver that the sender thought of them now.** That is what it is for.
- **A nudge that is not delivered is still stored about the receiver.** The receiver's data export has it,
  with `delivered: false`. The sender's export has the nudges the sender sent without that value.
- **Timing:** the check-in of every friend is read with one query that always answers one row, whether the
  friend checked in, logged without a check-in, has no day yet or has no plan (an outside audit found that
  reading the stored day made different work before the same answer). What remains, not measured: the plan
  of a friend is read in full only when there is one, which could tell whether the friend did the onboarding
  (not whether they checked in); and for somebody who is no friend the existence of the account is not read.
- **A friend who deletes the account at the same moment** can answer a nudge with a server error instead of
  "not found", as for reactions (§4.13). The request changes nothing.
- **The day of the sender follows the zone of the account,** not the zone history (§4.6): after a change of
  the time zone a second nudge to a friend can be possible within one day.
- **Old nudges are kept.** A clean-up can come with the housekeeping job.

**Export and deletion.** `nudges` is registered with exporter and eraser. The export members are `nudgesSent`
(whom, when) and `nudgesReceived` (who, when, delivered). Deleting an account deletes the nudges it sent and
received.

### 4.15 Notifications (step 7)

Built in parts: devices and notification settings first (this part), then the outbox and the senders, then
the events that write to the outbox. Built against fake push services: the real APNs, FCM and Web Push
credentials come with the first deployment (decided by the owner on 2026-11-24).

**Devices (FR-NOTIF-01).** A device that may receive push is registered by the app after the user allowed
notifications on it: the operating system's permission is the opt-in. `POST /devices {deviceId, platform,
token | subscription}`:

| Rule | |
|---|---|
| Id | made by the app, a UUID, like the id of a log. It names the installation, not the user; it is in the body (§4.7: no id in a path) |
| Platform | `ios` (an APNs device token, 64 to 200 hex characters), `android` (an FCM registration token, 1 to 4096 characters of the token alphabet), `web` (a Web Push subscription: an `https` endpoint of at most 1024 characters, and the keys `p256dh` and `auth` in base64url) |
| Again | registering the same id again replaces token and platform (tokens change). A token or endpoint that another account registered is moved to this one: one phone, one user at a time, so a user never gets the pushes of the previous user of the phone |
| How many | at most 10 devices per user; the eleventh replaces the one registered longest ago |
| Removing | `POST /devices/remove {deviceId}` (the app calls it at logout and when the user takes the permission back). Removing an id that is not the user's, or none, changes nothing and answers the same |

**The server's Web Push key.** `GET /devices/web-push-key` (signed in, like the other device calls; answered with
`Cache-Control: no-store` like every signed-in JSON answer) gives `{"publicKey": "<the VAPID public key>"}` from
`push.webPush` of the settings, or `{"publicKey": null}` when that section is not configured (the app then offers no
notifications in the browser). A browser needs this key as the `applicationServerKey` of its push subscription, which
it then registers with `POST /devices`. The key may leave the server because it is the public half of the VAPID key
pair (RFC 8292): it is the same for everybody, every push service sees it anyway, and it only lets a push service
check that a message was signed with the private key. The private key and the contact (`subject`) never leave the
server. A browser that subscribed with an older key gets nothing after the key changed: the app subscribes again when
the answer differs from the key it subscribed with.

A Web Push endpoint must be a public host name with a path: no IP address, no `localhost`, no name of one
part, no port, no name and password. The server will send requests to it, so it must not be made to call
into its own network. The senders check again where the name leads before they connect (step 7, part 2).
`POST /devices/remove` deletes by device and user in one statement, so a device that moved to another
account a moment ago is not removed by who had it. The device that is being registered is never the one the
limit of 10 replaces.

**Known limits.** Whoever knows the endpoint of a browser's subscription (without its keys) can register it
and so take that browser's registration away until its app registers again; for a phone the whole token is
needed. Accepted: the endpoint is known to the browser and the push service only. The same endpoint written
in another way (capitals in the host, another percent-encoding) counts as another device.

A push service that answers "this token is gone" (APNs 410; FCM 404 `UNREGISTERED`; Web Push 404 or 410, a
refused endpoint, a stored subscription that can never work) deletes the device, while it still has that token
(`Devices::removeWithToken`, §4.15 "The senders").

**What is stored.** `devices`: device_id (primary key), user_id, platform, token (the APNs or FCM token, or the
whole Web Push subscription as JSON), registered_at, updated_at. A unique key on a hash of the token, so that
moving it is one statement. The hash is over the platform and what names the device there: the APNs token in
lower case (hexadecimal digits mean the same in both cases), the FCM token as it is, and for Web Push the
endpoint alone, so that a browser with renewed keys is still the same browser. `registered_at` is kept when
the same user registers the same id again, and it decides which device the eleventh replaces; an id that
comes from another account counts as registered now. The token is a credential for pushing to that phone: it is never sent back to any
client, never logged, and not in the export (the export lists the device id, the platform and the two times,
as it lists sessions without their hashes).

**Notification settings (FR-NOTIF-02, FR-NOTIF-03, FR-ACC-09).** `GET/PUT /me/notification-settings`:

| Setting | Default |
|---|---|
| `checkInReminder` on/off, `reminderTime` (local, HH:MM, in steps of 15 minutes) | on, 20:00 |
| `streakAtRisk` (no check-in by 21:00 local) | on |
| `duels` (invitation, start, result) | on |
| `leagues` (overtaken in a league) | on |
| `reactions` (a reaction to an own entry) | on |
| `nudges` (a friend nudged) | on |
| `badges` (a badge earned) | on |
| `quietHours` from, until (local, HH:MM) | 22:00 to 08:00 |

Stored in `notification_settings`, one row per user, made by the first `PUT`: no row means the defaults.
`PUT` replaces all of them. A notification due in the quiet hours waits until they end (with the senders).
The reminder time may lie in the quiet hours: the check-in reminder comes at that time all the same (decided by
the owner on 2026-12-02, "Part 3b" below; this part first said it would wait for their end). The quiet hours run from
their first minute until before their last and may cross midnight; the same time twice means none (the way to
turn them off).

**Payloads (FR-NOTIF-04).** No counts, no limits, no times of logs, no health milestone: a type, the name of
a friend where there is one ("Anna sent you a cheer"), and ids the app opens. That comes with the outbox. A
push message carries the type, the text, and the ids of the friend and the duel it is about, so that the app
can open the right screen; the push services can see those ids. No health data and no id of the recipient.

**Export and deletion.** `devices` (member `devices`: id, platform, registered, updated; never the token) and
`notification_settings` (member `notificationSettings`, always present, the defaults when no row) are
registered with exporter and eraser.

**Decided by the owner on 2026-11-24:**

- **The server writes the text** of a notification in the user's language (German or English, FR-I18N-01):
  one place for the texts, the same on every platform, and a new text needs no app update. The apps get the
  text and the ids to open.
- **"Overtaken in a league" stays in v1** (FR-NOTIF-02). Standings change only when a day becomes final, so it
  is sent when a friend moves from behind the user to ahead of the user over final days, about two days after
  the day it is about. It needs the last standing per user, friend and period stored, to compare with. Built
  with the events of step 7.

#### Part 2: the outbox and the senders (proposal of 2026-12-02, confirmed by the owner on 2026-12-02 with its three questions)

Built so far: the application layer (`SendNotifications`, the outbox interface, the types and the allow-list of
values), tested against in-memory stores and fake senders; the table `notifications_outbox` and its repository
`PdoNotificationOutbox`; the export (`queuedNotifications`) and the erasure; the texts (`FileNotificationTexts`);
the command `notifications:send` and its step in `cron:run`; the three senders (`ApnsSender`, `FcmSender`,
`WebPushSender`, tested against a fake HTTP client), their credentials in the settings, their wiring into the
container, and what `GET /health` says about which platforms can send (§4.15 "The senders"). It follows the mail outbox (§4.5 "Mail") where it can, and departs from it where
said below. Changed after an audit on 2026-12-02: ids only in `params`, the friend checked when it is sent,
"done once one device took it", errors per row, the sweep of what is too old, rows that cannot be read, and
the eraser; and, found by a later audit of 2026-12-02, an invitation to a duel is sent only while its
proposal is open.

**The outbox (FR-NOTIF-05).** `notifications_outbox`: id (UUIDv7), user_id (`ON DELETE CASCADE`), type, params
(JSON), created_at, expires_at, not_before, attempts. One row is one notification for one user, not for one
device: the devices are read when it is sent, because they change. A use case writes its row in the
transaction of what causes it (part 3). `params` holds ids only: the id of the friend the notification is
about and the id of the duel, which the app opens. Each type says which it names (`NotificationType::params()`):
the duel types both, "overtaken in a league", reaction and nudge the friend, the others none. This is an
allow-list (`QueuedNotification::PARAMS`): exactly the names of the type, each a UUID in lower case, stored in
the order of the list. Anything else is refused when the row is made, with a message that names the
parameter and never a value, so a use case cannot store it by mistake. Why ids only:

- No display name. A name in the row would stay there after the friend renamed, after the friendship ended
  and after the friend's account was deleted, and would go out in a text. The sender reads the name when it
  sends, and only while the two are still friends (below).
- No key of a badge. Some keys say how long a streak is, which a lock screen must not show (FR-NOTIF-04). The
  text of a badge does not say which one; the app shows it.
- Never a count, a limit, a time of a log or a health milestone (FR-NOTIF-04).

So the longest `params` is 99 characters, and the column is VARCHAR(255).

**Sending.** `notifications:send` is a step of `cron:run`, after `competitions:finalize`, with 10 seconds of
the minute. First it deletes every row that is too old (`expires_at` at or before now), whatever its type or
state, in a short transaction of its own (`NotificationOutbox::deleteExpired`), and counts them as dropped:
also a row that a run which died had set aside, one that waits for the quiet hours, and one this release
cannot read, which would otherwise never go. Then it takes due rows oldest first, 20 at a time, in a short
transaction of its own, sets them aside for 10 minutes and talks to the push services outside any
transaction. Taking is two steps, unlike `mail:send`: first the ids of the due rows in order, without a lock;
then each one by primary key with `FOR UPDATE SKIP LOCKED`, until there are 20. One locking `SELECT … ORDER BY
created_at LIMIT 20` would lock every row it reads (there is no index to read in that order), and a second
run would find nothing. A row this release cannot read (a type it does not know, `params` that are not JSON,
`params` the allow-list refuses: after a rollback, a restored backup, a change by hand) is skipped: not set
aside, not deleted, and the rows after it are taken. It waits for a release that can read it, until it is too
old. Such a row is neither logged nor counted (the repository has no logger): it shows only as a row that stays
until it is too old. Only the content of `params` and the type make a row unreadable; a column that cannot be
read (missing from the query, a wrong type from the driver, a `user_id` that is no UUID) is a bug and ends the
run. For each row taken:

| Step | Rule |
|---|---|
| Too old | at or past `expires_at` (it became so while the run was busy): deleted, not sent |
| Account gone | deleted (the row goes with the account anyway) |
| Switched off | the user's setting for the type is off now: deleted. The settings count when a notification is sent, not when it was written |
| Quiet hours | the user's local time (the account's time zone) is in the quiet hours: `not_before` is set to their end, no try is counted. Not for `check_in_reminder`, which comes at the time the user chose (decided by the owner on 2026-12-02, "Part 3b"). If that is at or past `expires_at`, the row is deleted. The end is the next time the user's clock shows it, found on the user's wall clock, so a change of the clock in the night moves it with the clock. On the night the clock goes forward, an end inside the skipped hour is read as an hour later (02:30 becomes 03:30); on the night it goes back, an end inside the repeated hour is the next time the clock shows it |
| Friend | for a type about a friend: the friend's account must exist and the two must be friends now (an accepted friendship, not an open request), otherwise the row is deleted without a word in the log. Nobody is told about somebody who removed or blocked them, and no name of a deleted account goes out. The text gets the name the friend has now. Checked after the quiet hours, so that a row that waits for the morning is checked in the morning |
| Duel proposal | for `duel_invitation` only: the duel it names must exist and be an open proposal now (`Duel::isOpenAt`: still `proposed` and before its `expires_at`), otherwise the row is deleted without a word in the log and counts as dropped. While the row waits (for the cron job, for the end of the quiet hours) the proposal can be taken back, declined, accepted, expire, or be deleted with a friendship that ended (and the two may be friends again): nobody is asked to answer what is gone (found by the audit of 2026-12-02). Checked after the friend, so also after the quiet hours; the duel is read for this type alone. `duel_started` and `duel_result` are sent whatever became of the duel |
| No device | deleted, also when the user's devices are all of platforms without a sender. What the notification was about is still in the app (nudges, duels, feed) |
| Text | written now, in the user's language (FR-I18N-01), from the type and the friend's current display name. The texts live in `backend/templates/notifications/<locale>.php`, a short title and one sentence of body per type; the only value one can hold is the friend's display name, put in as it is, and none holds a digit or anything about health (rules in the README there). A text that cannot be written (a release without it, or a text about a friend without the name) is the release's fault: the row is kept as it is, no try counted, looked at again in 15 minutes, and logged as an error |
| Each device | sent by the sender of its platform, outside any transaction, with the type, the text and the ids of `params`. A device that fails does not keep the others from being tried. "This token is gone" removes the device, but only if it is still registered for that user with that same token (by its hash), in one statement (`Devices::removeWithToken`): while the push service was asked, the app may have registered a new token under the same id, or another account the same device. A find and then a remove would not do, even in one transaction: the find locks nothing, and a registration that commits in between would be removed. If the removal fails, a warning is logged (type, platform, exception class), the token still counts as gone and the notification is not kept for that device; the device stays, and the next notification finds its token gone again |
| Afterwards | at least one device took it: done, the row is deleted and counts as sent, also when another device failed (that failure is still logged). None took it and at least one failed: tried again (below), on every device. None took it and the token was gone on every one: deleted, dropped |
| A push service fails | the answer "failed" and an exception of the sender are the same. Tried again after 1, 5 and 15 minutes (counted from when the push service answered), then every 15 minutes, as long as the next try comes before `expires_at`; otherwise the row is deleted with one error line. Each failing device logs a warning with the type, the platform and the exception class only: never a token, a name, a text, an id of a user or a device, or the message of an exception |

A run takes 20 rows at a time, sets them aside for 10 minutes, and starts no row after 10 seconds: what it took
and did not start goes back unchanged. A row that was sent but cannot be deleted counts as sent and is logged
as a warning; it goes out again when its lease ends. One row cannot stop the rest: anything thrown while one
row is handled (the database, a time zone that cannot be built, a bug) is caught for that row, logged as an
error with the type and the class of the exception only, and the run goes on with the next row. That row stays
as the run took it: set aside for the lease, no try counted, taken again afterwards. This holds for the work on
one row only: a failure of the sweep, of taking a batch or of putting a row back ends the run, and `cron:run`
reports it. Nothing is lost: rows stay set aside for the lease at most. The run reports, per row,
not per device: sent, retried, dropped (deleted unsent on purpose: too old, account gone, switched off, too old
by the end of the quiet hours, no friend any more, no device, every token gone, given up), deferred (quiet
hours), not made (no text) and errors. With "not made" or errors, `notifications:send` prints a line for each
(`Could not write …`, `Could not handle …: see the log.`) and exits with 1, so `cron:run` says FAILED.

**Done once one device took it** (a change to the confirmed proposal, made on 2026-12-02 after an audit; to be
confirmed by the owner). The proposal tried a row again on every device whenever any device failed, and relied
on the collapse key (the row's id as `apns-collapse-id`, FCM `collapse_key`, the Web Push `Topic` header) to
keep the second message from showing twice. That is not enough: FCM and Web Push replace only a message they
have not delivered yet, so a device that took the first try would show the second as a notification of its
own. So a row is done once any device took it, and a device that failed then misses that one notification:
the smaller harm, since what it was about is in the app. The collapse key stays: it still keeps two tries from
piling up while a phone is offline, and a row that goes out again after its deletion failed or a run died.

**How long a notification is worth sending** (`expires_at`, set when the row is written):

| Type | Until |
|---|---|
| Check-in reminder, streak at risk, nudge | the end of the user's local day |
| Duel invitation | the proposal expires (§4.8) |
| Duel start and result, overtaken in a league, reaction, badge | 24 hours |

Delivery within 15 minutes of the event (FR-NOTIF-05) holds whenever cron runs and the push service answers:
a row is normally sent by the next run, one or two minutes later. Quiet hours and failures of a push service
are the exceptions, by design.

**The senders.** One interface, `PushSender::send(PushToken, PushMessage): PushResult` (delivered, token gone,
failed), and one implementation per platform behind an HTTP client that tests replace by a fake:

| Sender | How | Token gone | Credentials (settings file, secrets) |
|---|---|---|---|
| `ApnsSender` | POST over HTTP/2 to `api.push.apple.com/3/device/<token>` (`api.sandbox.push.apple.com` when the settings say sandbox). Headers `apns-topic` (bundle id), `apns-push-type: alert`, `apns-priority: 10`, `apns-collapse-id` (the row's id), `apns-expiration` (`expires_at`). Provider token: a JWT signed with ES256 (`kid`, `iss` = team, `iat`), used for 50 minutes, also by the cron runs that follow (kept in the file `apns-provider-token`, below), dropped at once on 403 `ExpiredProviderToken` | 410 only | key id, team id, the `.p8` key (PEM), the bundle id, sandbox or not |
| `FcmSender` | Sign-in at `oauth2.googleapis.com/token` with a JWT bearer assertion (RS256, scope `firebase.messaging` only), the access token kept until a minute before it ends and dropped on 401; then HTTP v1 `messages:send` with `notification`, `data` (type and ids) and `android` `collapse_key` and `ttl`. A failed sign-in throws (`FcmSignInFailed`, no text of the answer) and posts nothing | 404 whose JSON error has a `details` entry with `errorCode` exactly `UNREGISTERED`, nothing else | project id, client e-mail and private key of the service account JSON |
| `WebPushSender` | POST to the subscription's endpoint, at the address `PublicEndpoint` checked. Body: the JSON of title, body, type and ids, encrypted with the project's own RFC 8291 (`WebPushEncryption`). Headers `TTL`, `Content-Encoding: aes128gcm`, `Content-Type: application/octet-stream`, `Topic` (the row's id without dashes), `Urgency: normal`, `Authorization: vapid t=<JWT ES256: aud = origin of the endpoint, 12 hours>, k=<public key>` | 404, 410; also, without asking anybody, an endpoint `PublicEndpoint` refuses and a stored subscription that can never work (no JSON of the expected shape, keys that are no keys) | the VAPID key pair (65 and 32 bytes, base64url) and a contact (`mailto:` or `https:`) |

Every other answer is "failed" (tried again later); nothing else of an answer's body is followed, and a body
that is not the JSON expected is just that.

"Token gone" only for an answer that a wrong setting cannot cause, because it removes the device for good.
A wrong setting must make a platform fail, which is tried again and seen in the log, never remove every device
of it. So APNs 400 `BadDeviceToken` is "failed": Apple also says it of a good token sent to the wrong one of its
two hosts (a wrong `environment`). For FCM a bare 404, or a 404 with another code, is also what a wrong project
id gets, and 403 `SENDER_ID_MISMATCH` what a token of another Firebase project gets (a wrong project or service
account): only Google's own word for "the app is gone", `UNREGISTERED`, removes the device. The price: a device
whose token is dead but never gets one of these answers keeps failing, and its notifications are given up or
dropped as too old like any other failure (above). Plainly: a device whose push service refuses it for good with
an answer that is not one of the "gone" answers (Web Push 401/403 after a change of the VAPID key, APNs 400
`BadDeviceToken`, FCM 400 `INVALID_ARGUMENT`) is kept, and is tried again for each notification until that
notification expires. The time to live (`apns-expiration`, `ttl`, `TTL`) is what is left
until `expires_at`, 0 for a message that is too old already. A connection that fails is passed on as the
exception of the HTTP client. A key that cannot be read fails before anybody is asked. No exception message
holds a device token, an endpoint, a key, the client e-mail or text of an answer. The VAPID key and the keys
of a message are built from raw bytes by one helper (`P256Key`).

**The APNs provider token outlives the run that made it.** The cron job is a new process every minute, and
Apple refuses a provider that comes with a new provider token more often than every 20 minutes
(`TooManyProviderTokenUpdates`); a token made per run would be refused within the hour. So the token is kept
(`ProviderTokens`, on the server `FileProviderTokens`) in the file `apns-provider-token` next to the
application log, like the cron heartbeat: JSON with the token, key id, team id and the time it was made,
mode 0600 (the token signs in at Apple for up to an hour), written under another name in the same directory
and renamed, so a reader never sees half of it. `ApnsSender` uses a stored token only when it was made with
the same key id and team id, is not from the future (a clock set back) and is younger than 50 minutes;
otherwise it signs a new one and stores it. A 403 `ExpiredProviderToken` forgets it. A file that is not
exactly what this class writes (other keys, other types, more than 2 KB) counts as no token. A store that
cannot be read or written does not fail a send by itself: the run signs a new token and uses it. But the
next run cannot find it either and signs another, which Apple refuses within 20 minutes of the last (429
`TooManyProviderTokenUpdates`), so those sends fail and are tried again. That is why a store that cannot be
written is logged: one warning per sender (so per run), naming the provider token and with only the class of
the exception as context, never the token, a path or the exception's message. Within one run the token is
also kept in memory. Where the log goes to a `php://` stream (development, tests) nothing is kept.

**Web Push without a library** (a change to the proposal of 2026-12-02, to be confirmed by the owner). The
proposal named the library `minishlink/web-push`. The sender encrypts with its own implementation of RFC 8291
("aes128gcm" of RFC 8188, one record of 4096 bytes) instead: the library brings its own HTTP client and further
dependencies, and the server must control which address it connects to (below). The example of the standard
is the test, byte for byte. All three senders share one HTTP client on curl (`CurlPushHttp`).

**The credentials** are the optional section `push` of the settings file (template:
`backend/config/settings.example.php`, where each key is explained). There are no environment variables for
them: a key of several lines is nothing for one, and the environment of a web server shows up in `phpinfo()` and
crash reports. So development and the tests run without credentials.

| Section | Keys | Where they come from | Checked when the application starts |
|---|---|---|---|
| `push.apns` | `keyId`, `teamId`, `privateKey` (secret), `bundleId`, `environment` | a key with the APNs capability in the Apple developer account: its id, the team id, the `.p8` file; the bundle id of the app; `production` or `sandbox` | ids of 10 characters A-Z/0-9; the key in the form of a PEM private key; a bundle id of dot-joined parts of A-Z, a-z, 0-9, `-`; `environment` one of the two |
| `push.fcm` | `projectId`, `clientEmail`, `privateKey` (secret) | `project_id`, `client_email` and `private_key` of the JSON file of a service account of the Firebase project | Google's form of a project id (6 to 30 characters a-z, 0-9, `-`, starting with a letter); an e-mail address; the key in the form of a PEM private key |
| `push.webPush` | `publicKey`, `privateKey` (secret), `subject` | a VAPID key pair made once (the web app subscribes with the public key) and a contact | 87 characters of base64url starting with `B`; 43 characters of base64url; `mailto:` with an e-mail address, or an `https` address |

They become `Settings::$push` (`PushSettings`: `apns`, `fcm`, `webPush`, each null when its section is left
out). A section that is there needs every one of its keys, and no other key is taken. A message about a value
names the setting and never repeats the value. Only the form is checked: whether a key really is a key of the
right kind is found out by its sender when it is first used (it then fails before anybody is asked, and
`notifications:send` logs it). So a key that is no key does not keep the web requests or the other cron steps
from running, as with mail settings that cannot work. The container builds one sender per platform that has its
section, all on one `CurlPushHttp`, with the application's clock.

A platform without credentials is "not configured": it has no sender, its devices are skipped, the row is
treated as if those devices did not exist. So a missing key never loses the notifications of the other
platforms. `GET /health` answers which platforms are configured, as `push: {ios, android, web}` (booleans,
also when nothing is configured), and nothing of the credentials: the deploy smoke test sees whether the
settings file was read as meant. It does not say whether a push service can be reached or takes the key.

**Where the server connects.** APNs and FCM have fixed hosts. A Web Push endpoint comes from a client: before
the connection the sender resolves the host and refuses loopback, private, link-local and other reserved
addresses (IPv4 and IPv6), connects to the address it checked, follows no redirect, and gives up after 5
seconds to connect and 10 in all. A refused endpoint deletes the device like "token gone".
`PublicEndpoint` does the check: `https` on port 443 only, a host name (no address, no user), and every
address the name resolves to must be public, not only the first; the connection then goes to the address it
checked (curl's `CURLOPT_RESOLVE`), so no second lookup can lead elsewhere. Which addresses are public is a
table of its own (`PublicAddress`), because PHP's filters let through carrier-grade NAT, the documentation
blocks, multicast, NAT64, 6to4 and Teredo.

Refused as hosts, besides addresses: a name of one part (`intranet`, `localhost`), a name ending in
`.localhost`, a name with a dot at its end, and a name whose last part is all digits or starts with `0x`
(`127.1`, `push.example.127`, `push.0x7f`). curl and the C library could read those as an address, or treat
them otherwise than the name that was checked.

A lookup that fails is a failed try, not a refusal (`HostLookupFailed`, passed on by `WebPushSender`; the
outbox sender counts the try and logs the class). That is the case when the name server does not answer, when
the A or the AAAA lookup fails (half an answer is not pinned: the other half could hold a private address),
and when both answer with no address at all. A refusal removes the device for good, and a name server that is
down for a minute must not remove every browser: nothing is known, so nothing is decided. The price: an
endpoint whose name has gone for good keeps failing until its notifications are given up or too old, like any
other failure, and its device stays. Endpoints are the hosts of the browsers' push services, which rarely go.

A second check before anything is sent: with a pinned address, curl calls `CURLOPT_PREREQFUNCTION` after it
connected and before it sends a byte, and the request goes on only when curl connected to exactly the pinned
address (compared as addresses with `inet_pton`, not as text) and the port of the URL. Should curl ever not
take the pinned address and look the name up itself, the request is stopped there and fails like any other
connection (`PushHttpFailed`).

The answer is read up to 64 KB (`CappedBody`, curl's write callback; push services answer with a few hundred
bytes): a host that sends more, or streams until the 10-second limit, is stopped there and the try fails
(`PushHttpFailed::answerTooLong()`, whose message names the limit and nothing of the request or the answer), so
no endpoint can fill the memory of the cron run and end it for everybody.

**Known limits.** A slow name server of a registered endpoint can hold up one run of `notifications:send`:
PHP's lookup (`dns_get_record`) has no time limit of its own. The steps before it (mail, day and competition
finalization) have run by then, only `housekeeping:purge` waits, and overlapping cron runs are designed for
(rows are taken with `SKIP LOCKED`). A response body is read up to 64 KB (above). A name
that is gone for good never removes its device: the sends to it fail until each notification is given up.

**Export and deletion.** `notifications_outbox` is registered: the export lists what waits (type and time,
as `queuedNotifications`, like `queuedMails`; never `params`, which names other users). Its eraser
(`NotificationsOfUser`) deletes the rows for the user and the rows of other users whose `params` names the
user as `friendId`: the sender would not send them any more, but the id of a deleted account is not kept in
somebody else's rows. `friendId` is matched exactly, as the JSON value at the top level of `params`
(`JSON_VALUE`, only for rows that `JSON_VALID` accepts), against the id bound as a parameter. It is one
statement that reads the whole table in the order of the primary key, so two deletions at the same moment
wait for each other instead of locking in opposite orders; the sender takes rows with `SKIP LOCKED` and does
not wait for it. It runs last of the erasers, so its locks are held for the shortest time.

**To be found out with the first deployment.** That the hosting's PHP curl speaks HTTP/2 to APNs is recorded
as tried in §11. Still open: whether outgoing
connections to FCM and to the Web Push services are allowed from the webspace; how long one send takes from
there, which decides the batch size; a real delivery on each platform, which needs the credentials.

**Decided by the owner on 2026-12-02.** (1) The lifetimes in the table above. (2) The settings count when a
notification is sent: a type switched off after the event sends nothing, one switched on after it sends.
(3) The export lists waiting notifications (type and time, as `queuedNotifications`).

#### Part 3a: the events that write notifications (built)

`QueueNotifications` writes one row per notification into the outbox, inside the transaction of the use case
whose event it is: an event that is rolled back (a refused nudge, a refused proposal, a reaction to an entry
that cannot be seen) writes nothing. Every row is due at once (`not_before` = `created_at` = the moment of the
event), with no failed tries and an id of the `IdGenerator`.

| Event | Use case | For whom | Names | Worth sending until |
|---|---|---|---|---|
| Nudge | `SendNudge` | the friend nudged | the sender (`friendId`) | delivered: the end of the receiver's local day (the instant the receiver's next local day begins, in the calendar of the receiver's plan). Not delivered: the moment of the nudge (below) |
| New reaction | `React` | the owner of the entry | who reacted | 24 hours. A changed reaction writes nothing |
| Duel proposed | `DuelInvitations::propose` | the friend challenged | the challenger, the duel | the proposal expires (`Duel::$expiresAt`, 72 hours). Sent only while the proposal is open: one taken back, declined, accepted, expired or deleted before the row is sent is dropped (§4.15 "Sending", found by the audit of 2026-12-02) |
| Duel accepted | `DuelInvitations::accept` | the challenger (type `duel_started`) | the opponent, the duel | 24 hours. Written when the opponent accepts (decided by the owner on 2026-12-02), although the duel begins on each one's next local day. Declining, taking back and expiring write nothing |
| Duel decided | `DecideDuels` | each of the two, the challenger's row first | the other, the duel | 24 hours from the decision. Only a duel stored with a decision: an expired or deleted proposal writes nothing |
| Badge earned | `AwardBadges` | the user | nothing | 24 hours. One at a time (below) |

**The writer reads nothing of the receiver** for the notification: not the settings, not the devices, not the
quiet hours. Those are read when it is sent (§4.15 "Sending", decision (2) above), so a switch turned on or
off after the event counts.

**A nudge is one row, delivered or not.** Like the nudge itself (§4.14 "Timing"), its notification must not make
the work of a nudge depend on whether the friend has checked in: so every nudge writes the same one row, and the
end of the receiver's day is worked out whether the friend has checked in or not. A nudge that is not delivered
(the friend checked in, or has no plan) gets `expires_at` = the moment of the nudge: it is too old from the start,
and the next run of the sender deletes it unsent. Known side effect: for the minute or two until the cron job
deletes it, the receiver's data export lists a waiting `nudge` notification (`queuedNotifications`, type and
time) although the nudge is not shown to them. The export already lists the nudge itself with `delivered:
false` (§4.14 "Known limits"), so it tells the receiver nothing new.

**Badges: one waiting notification at a time.** When a step stores at least one badge that the user did not
hold, a `badge_earned` row is written, unless one waits for the user already (`NotificationOutbox::isWaiting`:
any row of that type, whatever its `not_before`, tries or age). Several badges at once, or one after another
before the push went out, are one push; it names no badge, and the app shows which. A badge earned after the
row was sent or deleted is a new notification. Every step that awards badges locks the user's account first,
so two of them do not both find none waiting.

**Known limits.**

- **Two users acting on each other in the same instant can deadlock:** `React` and `SendNudge` hold the acting
  user's row locked, and their insert into the outbox (or into `nudges`) takes a shared lock on the other
  user's row through the foreign key. The database then ends one of the two, and that request gets `503` and
  can be repeated.
- **"Same work on both paths" holds for a nudge to a friend who has checked in versus one who has not.** A
  friend without a plan is answered a few queries faster (`Calendars::of` returns early), as before this part,
  which tells whether a plan exists and nothing about the check-in (§4.14 "Known limits").

#### Part 3b: the reminders (built)

The two notifications no user action causes, `check_in_reminder` and `streak_at_risk` (FR-NOTIF-02), are
queued by a cron step of their own, `notifications:remind` (`QueueReminders`), directly before
`notifications:send` in `cron:run`, so a reminder goes out in the run that queues it (§5.2).

**The rule.**

| Type | Due when the user's clock shows | And only when |
|---|---|---|
| `check_in_reminder` | the reminder time of the settings (20:00 for somebody who never chose), or later | the user has not checked in today |
| `streak_at_risk` | 21:00 (`QueueReminders::STREAK_AT_RISK_AT`), or later | the user has not checked in today and has a check-in streak of at least one day (`user_progress.check_in_current`; no progress stored means no streak) |

Each once per user and local day. "At or past", not "at": a user whose reminder time has passed when the
first device of the day is registered is reminded by the next run, not a day later. Both are worth sending
until the end of that local day (the instant the next local day of the plan's calendar begins), name nobody
and say nothing of how long a streak is.

**Whom the step looks at** (`ReminderCandidates`, `PdoReminderCandidates`): one query for every user who has
a plan and at least one device, each once, in the order of their ids, with the account's time zone and the
reminder time of the settings (the default of `NotificationSettings::defaults()` without a settings row).
Without a plan there is no day to check in on; without a device the reminder could not go out. A row that
cannot be read (a stored time zone the server does not know, or no longer knows; a reminder time that is none)
is passed over and the others are returned: the value objects `TimeZone` and `TimeOfDay` refuse it
(`InvalidValue`, the only exception caught), and one damaged row must not make the step fail for everybody,
every minute (an audit of 2026-12-02). Such a user gets no reminder until the row is repaired.

**The table `reminders_sent`** (user_id, type, local_date; primary key all three, its first column serving
the foreign key; `ON DELETE CASCADE`; index `reminders_sent_date` on `local_date`). Every run deletes the old
rows and reads the rows of three days, both by `local_date` alone: without the index each run, every minute,
would read the whole table and, for the delete, lock every row it visits (an audit of 2026-12-02). A row says: this reminder of this local day is *dealt
with*. It is written whether a notification was queued or not: a user who has checked in, or has no streak to
lose, is dealt with for the day all the same, so no later run reads their day again. The insert itself
decides whether the row was there (`ON DUPLICATE KEY UPDATE` that changes nothing, as for `nudges`): of two
runs at the same moment only one gets "new".

**A run:**

1. In a short transaction: delete the rows of a day more than two days (`KEEP_DAYS`) before the UTC date of
   now. No zone of the world is still on such a day. (The proposal had `housekeeping:purge` do this; the step
   does it itself, so the table needs nobody else.)
2. Read the candidates once, and what is dealt with once, for the UTC date of now minus one day to plus one
   day: every zone's today lies in that range.
3. Decide per candidate and type, without another read: due (above, on the clock of the account's time zone)
   and not dealt with for the user's local date.
4. Each remaining (user, type) in a transaction of its own: lock the account (gone meanwhile: passed over,
   no trace), read the plan's calendar (none: passed over, no trace), insert the row for the calendar's today
   (already there: another run has it, passed over), then queue the notification if the user has not checked
   in (`DayRecords::isCheckedInOn`) and, for "streak at risk", has a streak.

A reminder that cannot be worked out (the database, a bug) is rolled back, row included, so the next run
tries it again; it is logged as an error with the type and the class of the exception only (no user id, no
message), counted as failed, and the others go on. `notifications:remind` prints `Queued <n> reminders.` and,
with failures, `<n> reminders could not be worked out. The next run tries again.` and exits with 1, so
`cron:run` says FAILED.

The step reads no setting but the reminder time: whether the user wants the type is looked at when it is
sent, like every other type (decision (2) of part 2). A reminder switched off is queued, and the sender drops it.

**The check-in reminder is not held back by the quiet hours** (decided by the owner on 2026-12-02, question 1
below). The user chose its time; with the lifetime "until the end of the local day" a reminder at 23:00 with
quiet hours from 22:00 would otherwise never come. Every other type, "streak at risk" included, still waits
for the end of the quiet hours, and is dropped when that is at or past the end of its day.

**Known limits.**

- **The time is judged in the account's time zone, the row is written for the plan calendar's today.** The two
  differ only around a change of time zone (the calendar follows the zone history, which changes from the next
  local day on). On such a day a reminder can be judged due an hour early or late, and the dealt-with row of
  one day may be looked up under the other: then the next run locks the account again and the insert finds
  the row. Nobody is reminded twice of one day.
- **Every candidate every minute.** The step reads the whole list of candidates and the dealt-with rows of
  three days each minute and decides in memory; a transaction per user is spent only on a reminder that is
  due and not dealt with. Fine for the expected number of users; a larger one would want the list narrowed
  to the zones whose time has come.
- **The settings switch is read when the push is sent.** A user who switched the check-in reminder off still
  gets a dealt-with row each day and a row in the outbox that the sender deletes; neither is shown to anybody
  but in the user's own export.
- **A queued reminder can arrive after the check-in.** Whether the user has checked in is looked at when the
  reminder is queued, not when it is sent. A reminder whose push fails is tried again by the sender until the
  end of the local day, so it can still arrive after the user has checked in meanwhile.
- **A user for whom the step fails every time** (damaged data that the candidate query still reads) is tried
  again every minute and logged each time, and keeps the exit code of `notifications:remind` at 1, which keeps
  the cron heartbeat from being written, as for the other cron steps, until the data is repaired.

**Export and deletion.** `reminders_sent` is registered: the export lists the rows as `remindersSent` (`type`,
`date`, the oldest day first; at most the last few days), the eraser is `RowsOfUser`.

**Decided by the owner on 2026-12-02**, the six questions of the proposal of part 3, each answered "yes":

1. A check-in reminder whose time lies in the quiet hours is sent at that time: it is the one type the quiet
   hours do not hold back, because the user chose its time.
2. A push for a nudge only when the nudge is delivered (built in part 3a as one row either way, with a lifetime
   that ends at once for a nudge not delivered).
3. Duels: the challenger is told when the opponent accepts; nobody is told about a decline.
4. Several badges at once: one notification.
5. The two new tables `reminders_sent` and `league_overtakes`, with their migrations, on local and CI databases
   only, each registered for export and erasure. (Both are built: `reminders_sent` in part 3b, `league_overtakes`
   in part 3c.)
6. "Overtaken in a league" as a pull request of its own, last.

#### Part 3c: overtaken in a league (built)

`league_overtaken` (FR-NOTIF-02, setting `leagues`), the decision "Overtaken in a league stays in v1" above. A
pull request of its own, as the owner decided (question 6 of part 3b).

**When the look happens (reworked after the audit of 2026-12-02).** `FinalizeDays` calls `NoticeOvertakes`
**after** the days a run made final for a user are committed, never inside their transaction: once per user and
run, with the **last** day the run made final for that user (also when a later step of the user failed or the run
ran out of time; a user whose run made no day final is not looked at). The audit found that the look inside the
day's transaction cost too much: any failure there (a friend's damaged row, a foreign-key error when a friend
deletes the account, a deadlock) rolled back the user's own day, every minute, for ever; writing rows that refer to
the friend took a shared lock on the friend's `users` row while the user's own was held exclusively, so two
overlapping runs that finalize two friends could deadlock and friends' requests waited behind the cron job; the
views were read without a lock, so two transactions could both see "not told"; and after an outage every day of the
backlog was compared, so a lead that existed for one intermediate day only was told as news. Hence:

- **One small transaction per pair of friends.** It locks both accounts first, in the fixed order of `LockedPair`
  (the smaller id as text first, §4.7 "Locks"), and only then reads the friend's calendar, the two scores and the two
  stored views, and writes. An account that is gone (deleted since, the link not yet erased) passes the pair over
  without a word. So does a pair that is no friendship any more: the friends are listed in a transaction of their
  own before the pairs, and in between one of the two may have removed or blocked the other, so whether the two
  still have an accepted link is asked again under the two locks (which every change of a link takes, §4.7). Any other look at the same pair waits for the locks, and a transaction's snapshot begins with its
  first plain read, after the locks: the views it reads are the ones the look before wrote, nobody is told twice,
  and no order of the two row writes is needed.
- **A failure costs a notification, never a day.** A pair that fails is rolled back as a whole (neither view is
  written), logged as an error with the class of the failure only (no ids, no message), and the other pairs go on.
  A failure while listing the friends is logged the same way and looks at nobody. Nothing is thrown back to
  `FinalizeDays`, not even when the log line itself cannot be written (it is then given up): `FinalizeDays` calls
  the look outside its own guards, so anything thrown would end the run for every user after this one. The days
  stay final and the report of the run does not change.
- **Only where things stand at the end.** After an outage the backlog of a user is made final in one run, and only
  its last day is compared: a lead that held for one day of the backlog was never the state of things anybody could
  have seen.
- **Seven days of news** (`NoticeOvertakes::NEWS_FOR_DAYS`). A day whose week ended more than seven days before the
  user's today (the week's last day plus seven days lies before the user's local today) is not compared at all: a
  push about a week long over is no news.
- **A final league tells nothing.** A view is touched only while its user's own league of that week is not final:
  a user whose stored result of the week has its award (§4.9 "Rank and reward"; the league screen shows them no
  "ahead" or "behind" any more) is neither told nor is their view rewritten. The other user's view of the pair
  still follows.

**The rule.** The league is the **week** that holds that day; the monthly, quarterly and half-year leagues tell
nobody. The user and each friend of today (`LeagueFriends`) are compared:

- **"Ahead" is the league screen's own comparison** (§4.9 "What a user sees"): the two are compared over the
  days of the week that are final for both (decided by the owner on 2026-12-08), each from the first day of the
  week or of the plan, against the frozen baseline; two stored results are compared as they are. Better is
  decided by `CompetitionScoreComparator` (exact reduction, then smoke-free days, then check-ins). Level is not
  ahead. The code is shared (`LeagueComparison`, used by `ShowLeague` too), so a notification and the screen
  can never disagree. A day that is final for one of the two only moves nothing: a lead shows once the day is
  final for the other one as well, and then it is told by whichever of the two days became final last. The
  user's own days in the comparison are final days only, so nothing can be found out by trying.
- A friend without a plan, or a pair without a day of the week that is final for both, is not compared, and
  nothing is written.
- Each pair is written down from both sides: the user's view of the friend, and the friend's view of the user.
  **The first look at a pair in a week tells nobody:** nothing moved.
- A view whose friend was not ahead and now is, and whose user has not been told this week, queues
  `league_overtaken` for that user, naming the friend (`friendId`), worth sending for 24 hours
  (`QueueNotifications::leagueOvertaken`). The view is then `told` for the rest of the week: **once per friend
  and week**, however often the lead changes. A view whose lead changed otherwise is written down without
  telling; a view that did not change is not written again.
- **Falling behind by an own day counts**: the view of the user whose day became final is compared, too, so a
  user who drops behind a friend by their own final day is told that the friend is ahead.
- A new week begins without a memory: its first look tells nobody.

**The table `league_overtakes`** (user_id, friend_id, period, friend_ahead, told; primary key the first three,
an index on friend_id for its foreign key; both ids `ON DELETE CASCADE`). Its rows are written only under the locks
of both accounts (above), so the two views of a pair need no order of their own. Rows of past weeks are kept; they
are small, and go with either account.

**Export and deletion.** Registered like the other tables that name two users: the export lists the user's own
views as `leagueStandings` (`period`, `friendId`, `friendAhead`, `told`; by week, then by friend id). A friend's
view of the user is the friend's data and is not in the user's export. The eraser is `RowsOfEitherUser`
(both columns), and the foreign keys delete the rows with either account all the same.

**Known limits.**

- **The cost:** per user that a run of `days:finalize` makes a day final for, one small transaction per friend
  (two account locks, one stored-result lookup and one range of day records per side, at most two view rows
  written, and the link of the two asked again). Fine for the expected circles of friends; a large one would want
  the friends' scores kept.
- **The user's own score is read again for every friend,** inside each pair's transaction, though it is the same
  for all of them. Cheap at the expected sizes, and it keeps every pair's reads after its locks.
- **The looks are not counted into the time budget of `days:finalize`** (20 seconds, §5.2): a run that made days
  final for many users with many friends still does one small transaction per friend after its 20 seconds are
  over. Bounded by the batch size of the run, not by the budget.
- **A look that keeps failing shows only as error lines** with the class of the exception, not in the report of
  the command or its exit code.
- **A user whose first comparison of the week already finds the friend ahead is not told:** the first look of a
  week tells nobody, because nobody moved.
- **The notification comes about two days after the day it is about,** because a day is final 48 hours after
  it ended (§4.6), and a friend's days count only once final.
- **A failed look is not tried again.** The pair is looked at again only when the next day of either becomes
  final; a change in between that the failed look would have told is then told (if it still holds) or lost.
- **A run that ends between a day and its look** (the process dies after the commit) loses that look the same way:
  the day is final, the notification is not sent.

---

## 5. Key flows

### 5.1 Offline logging & sync (FR-LOG-02, NFR-03)
```mermaid
sequenceDiagram
  participant U as User
  participant C as Client (outbox)
  participant S as API
  participant D as DB
  U->>C: tap "+1"
  C->>C: create log {uuid, smoked_at, tz} → local store + outbox
  C-->>U: instant UI update + sound (optimistic)
  Note over C: when online / app foreground / periodic (WorkManager, BGTask)
  C->>S: POST /logs/sync [logs + tombstones]
  S->>S: validate: day not finalized (else per-item rejection)
  S->>D: INSERT … ON DUPLICATE KEY UPDATE (by uuid)
  S->>D: recompute day_summaries for affected dates (provisional)
  S-->>C: {accepted[], rejected[{id, reason}], days[]}
  C->>C: clear accepted from outbox, surface rejections
```

### 5.2 Day finalization & scoring (cron, every minute)
`cron:run` runs its steps in this order, each isolated from the others: `mail:send` (step 3),
`days:finalize` with the weekly baseline (step 4, §4.6), `competitions:finalize`, which lets duel proposals
expire, decides the duels whose days are all final and ranks league results (step 5, §4.8 and §4.9),
`notifications:remind`, which queues the check-in reminders and "streak at risk" that are due (step 7,
§4.15 "Part 3b"), `notifications:send`, which sends the notifications outbox (step 7, §4.15; after the steps
that cause notifications, so they go out in the same run), and last `housekeeping:purge`.

Every step is safe to run twice at once and stops taking new work after its share of the minute
(`mail:send` 40 s, `days:finalize` 20 s, `notifications:send` 10 s). Leftover work is picked up by the next run.

### 5.3 Duel lifecycle
```mermaid
stateDiagram-v2
  [*] --> proposed
  proposed --> declined
  proposed --> expired : 72h
  proposed --> [*] : taken back, friendship ended, account deleted
  proposed --> active : accepted (starts on the next local day of each)
  active --> cancelled : friendship ended or blocked
  active --> forfeited : account deleted
  active --> completed : both users' last days final (+48h)
  completed --> [*]
```
The rules are in §4.8.

### 5.4 Reduction formula (FR-COMP-03/06)
```
B0             = max(1.0, baseline_history value valid at window start (or join date))   # frozen, used everywhere below
counted_days   = days in window since max(window_start, signup_date)
expected       = B0 × counted_days
actual         = Σ count(day)             where day checked in
               + Σ max(B0, count(day))    where day NOT checked in (a streak freeze does not change this)
reduction      = 1 − actual / expected
```

The reduction is kept as the exact pair (actual, expected) in tenths of a session and compared by
cross-multiplication, so ties are detected exactly. Percentages are rounded for display only. A window
without any counted day has no reduction: that participant is unrated.


---

## 6. Client design (all three follow the same shape)

```
UI (screens)  →  ViewModel / state  →  Repository  →  ├─ Generated API client (from openapi.yaml)
                                                     └─ Local store + Outbox (offline logs, cached dashboard)
SoundManager / Haptics / Celebration overlay ← driven by server "events" in responses
```

| | Web | iOS | Android |
|---|---|---|---|
| UI | React 18 + Vite + TS | SwiftUI, iOS 17+ | Jetpack Compose, minSdk 26 |
| State | TanStack Query + small store | Observation (`@Observable`) | ViewModel + StateFlow |
| API client | `openapi-typescript` + `openapi-fetch` | `swift-openapi-generator` | `openapi-generator` (kotlin + ktor/okhttp) |
| Local store / outbox | IndexedDB (via `idb`) + Service Worker | a JSON file per user (§6.5; SwiftData was planned) | Room |
| Background sync | on focus / online event | BGAppRefreshTask + foreground | WorkManager |
| Token storage | access in memory, refresh in httpOnly cookie | Keychain | EncryptedSharedPreferences / DataStore+Tink |
| Push | Web Push (VAPID) via Service Worker | APNs | FCM |
| i18n | i18next | String Catalogs | `strings.xml` (de/en) |
| Tests | Vitest, Testing Library, MSW, Playwright | Swift Testing / XCTest, XCUITest | JUnit 5, Turbine, Compose UI tests, Robolectric |

**Celebrations are server-driven.** Responses to sync and check-in include an `events[]` array (e.g.
`streak_extended`, `level_up`, `badge_earned`). The event names are fixed by the domain (`DayEventType`): `checked_in`, `under_limit_day`, `smoke_free_day`, `streak_extended`, `streak_milestone`, `freeze_earned`, `freeze_used`, `streak_broken`, `level_up`, always in that order. Negative moments are deliberately never sent as events: the end of the under-limit streak (on an over-limit day or on a day covered by a freeze) and a freeze dropped at the cap. The user sees the changed counter on the dashboard instead. Clients map each event to an animation and sound. Clients
never compute XP themselves, so the three platforms can't drift apart. The one exception is an
optimistic "+1 saved" sound/animation that plays locally.

Sounds and animations live in `shared/assets/`. They must be original or licensed (OQ-1).

### 6.1 Web client: the core without screens (first part of step 8)

Built before the screens, because it needs no visual decision and everything else stands on it. Plain
TypeScript in `web/src/core/`, no React in it:

| Module | What it does |
|---|---|
| `api/api.ts` | Calls typed from the contract (`web/src/api/schema.d.ts`, generated; a check fails when it is out of date). Answers with the data of a success and throws for everything else: `ApiProblem` (the problem document of the server) or `NetworkError` (no answer). On `401 unauthorized` it renews the access token once and sends the request again |
| `session/session.ts` | The access token, in a variable and nowhere else. Login asks for the refresh token as an `HttpOnly` cookie. At the start of the app the session is restored from that cookie. Refreshes that overlap are one request |
| `logging/logbook.ts` | The outbox in IndexedDB: a log is stored on the device first, with an id made on the device, and sent later in batches of at most 200. Accepted items leave the outbox. Refused items leave it too and are kept with their reason for the user to see (FR-LOG-07). Without a connection everything stays and goes out unchanged later |
| `logging/autosync.ts` | Sends the outbox when the app starts, when the connection comes back and when the app comes to the front |

- A log counts as sent from the moment its batch leaves, because the server may have it from then on.
  Deleting such a log queues a deletion; deleting a log that never left only takes it out of the outbox.
- The tests run against a mocked server (MSW) and a real IndexedDB implementation in memory. A request
  that no test expects fails the test.
- Dependencies are pinned to exact versions and install scripts are switched off (`web/.npmrc`).

- Requests carry cookies and the token to the app's own origin only (`credentials: 'same-origin'`, AD-9).
- **A logout without a connection** forgets the token on the device at once, but the server has not heard
  of it and the refresh cookie is still good. So the device notes that a logout is owed (a flag in
  `localStorage`, never a token). The next start delivers it before anything else and stays signed out,
  with or without a connection. A new login replaces the cookie and clears the note. A logout the
  server answered with a failure is owed in the same way. While one is owed nothing renews the session,
  and the other tabs of the app are signed out as well.
- **A session that is over on the server** (the account was deleted, the password was reset: the server has
  ended every session of the account) ends with `Session.end()`: the token is forgotten at once, the status is
  `signedOut`, and nothing is sent (§6.2 "Deleting the account").
- Every request has a time limit (30 seconds). One that hangs counts as "no connection", so a sync can
  never hold its lock for ever.
- A request that comes back unauthorized after the user logged out never renews the token.
- **Every user has a logbook of their own** on the device (the database is named after the user id). What
  one user has not sent yet is never sent with another user's token, also on a shared computer: the API a
  logbook sends with is bound to its user (`createApi({ asUser })`), and a request whose token names another
  user (the `sub` of the JWT, read without checking it) is not sent (`WrongAccountError`). It is checked where
  the token is attached, so a token renewed in the middle of a sync is checked too. A token that cannot be
  read stops nothing.
- **The account last signed in here** (FR-LOG-02, NFR-03; decided by the owner on 2026-12-08; `app/lastAccount.ts`):
  its id and nothing else, in `localStorage` under `smoke-detector.last-account`, for the start without a
  connection (§6.2 "Starting without a connection"). The account gate writes it whenever a signed-in start knows the
  account, so another account that signs in replaces it. One listener on the session, installed once by
  `createServices`, removes it whenever the status becomes `signedOut`: a logout here (`logOutHere`), a logout owed
  by another tab, a "signed out" answer of the server at a start or a renewal, a logout still owed at the start, and
  `Session.end()` (the account was deleted, the password was reset). A start without a connection leaves the status
  `unknown` and keeps it. The session module is not changed for it.
- **Tabs take turns** (Web Locks): a sync of one tab waits for the sync of another, so an old item cannot
  reach the server after its correction. Reading a batch and marking it as sent is one database
  transaction, so a log that is deleted at the very moment it goes out gets its deletion queued. A log
  that was corrected on this device counts as known to the server too.
- A log the server could never take (a date outside the years 1 to 9999, a count outside 1 to 50) is
  refused when it is made, so it cannot block the outbox for everything behind it.

Not built yet (they belong to the screens): a timer that tries again while the browser says it is online
and the server cannot be reached, asking the browser to keep the storage (`storage.persist()`), and
emptying the list of sent ids.

### 6.2 Web client: the screens (step 8)

The screens are built on the draft in `docs/BRAND.md` (decided by the owner on 2026-11-25). Step 8 is built
in slices, each with its tests first:

| Slice | Content | State |
|---|---|---|
| 1 | The shell and the account screens: login, registration, the page behind the confirmation link, asking for a password reset, the page behind the reset link | Built |
| 2 | Onboarding (plan and baseline) and the dashboard, with logging and the check-in | Built |
| 3a | Friends: the list, requests both ways, the invite code and its link, adding by code, removing and blocking; the main navigation | Built |
| 3b | Duels: challenging a friend, answering a challenge, taking one back, the running duels with who is ahead, the days as levels, the finished duels | Built |
| 3c | Leagues: week, month, quarter and half-year, running and final, the period before, the XP of the week | Built |
| 4 | Badges, health milestones, the feed, reactions and nudges | Built |
| 5 | Settings, data export and account deletion, PWA and Web Push | |

**The shell.** `AppShell` takes the services (session and API, `createServices`) and the language. It lives
under a router of `react-router`: `BrowserRouter` in the browser (`App.tsx`), `MemoryRouter` in the tests.
First it takes the token of a mail link out of the address bar ("Mail links" below). Then it restores the
session from the refresh cookie. Meanwhile it shows only "Loading". Without a connection and with an account
remembered on this device it shows the offline start ("Starting without a connection" below); otherwise, without a
connection (or with a 5xx) it says so and offers "Try again". Then it shows the routes and follows `session.onChange`: a session that ends
in this tab (logout, a refused renewal) leads to the login at once. A session that ends in another tab or on
another device is noticed here at the next request that needs it (its renewal is refused). The exception is
a logout that is still owed to the server (§6.1): the flag in `localStorage` signs the other tabs out at
once. It sets `document.documentElement.lang`. The browser's language is German when a German locale comes
before an English one in `navigator.languages`, English otherwise. Until the script has run, `index.html`
says `lang="en"`: its only words then are the title "Smoke Detector", which is English in both languages.

**Starting without a connection** (FR-LOG-02, NFR-03; decided by the owner on 2026-12-08 in exactly this narrow
form; `app/offline-start.test.tsx`). When `session.restore()` fails for lack of a connection (`NetworkError`) and the
device remembers the account last signed in here (§6.1 "The account last signed in here"), the shell shows
`OfflineStartScreen` instead of "cannot start". A logout that is still owed never gets there: `restore()` answers
`signedOut` then, and the login comes. Without a remembered account nothing changes: "cannot start" with "Try again".
Nor at the pages of the mail links (`/verify-email`, `/reset-password`; decided after the audit of 2026-12-09): their
token is held for the page it came with, and the offline start, which leads to the app's start afterwards, would
swallow it. There it is "cannot start" with "Try again", and the retry reaches the page of the link.

- *What it shows*: the heading "No connection" ("Keine Verbindung"), "You can log now. It is sent when the connection
  is back.", a select "What do you log?" ("Was trägst du ein?") with the products of the contract (`PRODUCTS` of
  `app/products.ts`, `ui/Choice` `SelectField`), set to the first of them (cigarette), one button "+1 <chosen
  product>", and "Try again". It names no product of the account: not the one logged last on this device (it says
  what somebody smokes; changed after the audit of 2026-12-09), and the choice is not remembered anywhere. After a
  log of this visit: "Logged in this visit: 1. It waits on this device." (2 and more: "They wait"), as a live
  status, with "Undo" for the last log of this visit. Nothing else: no name, no menu, no count of the day, no
  history, and not how many logs waited before. Undo takes back only the logs of this visit, with `Logbook.remove`:
  a log that never went out is dropped from the outbox; one that went out already (sent by the app in another tab,
  say) gets a deletion queued in its place, which the account's next sync sends. The words are in the browser's
  language.
- *Where the logs go*: into that account's logbook (`services.logbookFor(id)`, `Logbook.log`). This screen sends
  nothing.
- *Trying again*: "Try again" and the browser's `online` event run `restore()` again; meanwhile the screen stays, with
  "Try again" busy, and the logs of this visit stay counted. Signed in (any account): the app opens at its start
  (`/`, replacing the address), whatever address the offline screen was opened at, because the waiting logs are sent
  when the app's start screen (the dashboard) opens; opened at another address they would wait. Signed in as the same
  account: its dashboard sends the logs. Signed in as another account: their app, the remembered account becomes theirs, and the
  offline logs stay in the first account's logbook: they are never sent with another token, because the API a
  logbook sends with is bound to its account (§6.1, `WrongAccountError`). Signed out: the login, the remembered account
  removed, the logs kept in that account's logbook until it signs in here again. Still no connection: the screen
  stays with its count, "Try again" usable again, and says "Still no connection." ("Immer noch keine Verbindung.") in
  a live status. Any other failure: "cannot start".

*Known limits.*

- Whoever opens the browser without a connection can add a log to that account (and undo it in that visit); they
  can read nothing of it. The owner of the account sees it after the next sync and can delete it like any log, while
  its day is inside the grace period (48 hours after the day's local midnight, FR-LOG-03).
- The screen names no product of the account, but that it is shown at all tells whoever has the browser that
  somebody was signed in here and never signed out.
- Logs made offline stay in this browser, unsent, when the account's session ended on the server, when the account
  was deleted on another device, or when somebody else signed in here afterwards: until that account signs in here
  again or the browser's data is cleared (for a deleted account: for good, since it can never sign in again).
- The account's language is not known without a connection: the screen speaks the browser's.

**Routes and guards.**

| Route | Screen | Who |
|---|---|---|
| `/` | The dashboard: today's count, "+1", the check-in, earlier days still open, the progress, "Log out" | Signed in with a plan; without a plan to `/onboarding`; signed out to `/login` |
| `/friends` | Friends: the list, requests to the user and of the user, adding by code, the user's invite code, blocks | Signed in with a plan; without a plan to `/onboarding`; signed out to `/login` |
| `/duels` | Duels: challenges to the user and of the user, the running duels, a new duel, the finished duels | Signed in with a plan; without a plan to `/onboarding`; signed out to `/login` |
| `/leagues` | Leagues: the week (first), the month, the quarter, the half-year and the XP of the week; the period before and back | Signed in with a plan; without a plan to `/onboarding`; signed out to `/login` |
| `/more` | "More" (a proposal, "The main menu" below): links to the feed, the progress and the settings, each with a line on what is there | Signed in with a plan; without a plan to `/onboarding`; signed out to `/login` |
| `/invite#<code>` | Not a screen: the shell holds the code and goes on to `/friends` (history replace), which sends the request | Everybody: signed out, the login comes first (and says why), then `/friends` |
| `/onboarding` | The plan: today's number, the goal, the target, the pace, the product; "Log out" | Signed in without a plan; with a plan to `/`; signed out to `/login` |
| `/login` | Login, with "Send the confirmation link again" after a refusal, and "Set a new password" after a wait of more than 15 minutes | Signed out; otherwise to `/` |
| `/register` | Registration, then "Look into your inbox", with "Send the link again" behind "Nothing arrived?" | Signed out; otherwise to `/` |
| `/verify-email?token=…` | Asks for the password of the sign-up, confirms and signs in. After a wrong password: "Sign up again" next to the message. After `invalid_token`: the login, a new confirmation link for an address the user types, and "Sign up again" | Everybody (another person's link opened in a signed-in browser is not dropped silently, and the open session is not used for it) |
| `/forgot-password` | Asks for a reset link | Everybody |
| `/reset-password?token=…` | Sets the new password; then leads to the login | Everybody |
| anything else | "Page not found" with a link to the start | Everybody |

**The account gate** (`app/AccountGate.tsx`). The signed-in routes share one layout route. Once the session is
restored, it loads `GET /me` once (again after a new login, and when the session's token names another user than
the account shown: see "Changed after the audits of 2026-12-02"); meanwhile it shows "Loading", and when that fails
it says why (in the words of `explain()`) with "Try again" and shows no screen. Without a plan (`onboardingComplete`
false) every signed-in route leads to `/onboarding`; with a plan `/onboarding` leads to `/`. A `plan_required`
(409) of the dashboard marks the account as without a plan, which leads to the onboarding too. `PUT /me/plan`
answers with the account: it replaces the loaded one, and the app goes to `/`.

**Language.** Signed in, the app speaks the account's `locale`, not the browser's: the gate wraps the signed-in
area in an i18next instance of that language and sets `document.documentElement.lang`. After the logout the
browser's language is back.

**The onboarding** (FR-PLAN-01, FR-PLAN-03). The number of today is a text field with `inputmode="numeric"` (a
whole number from 1 to 80); its hint asks for an honest number and says that it cannot be changed later. The goal is
"Smoke less" (default) or "Quit completely"; only "Smoke less" asks for the target (a whole number, at least 1,
below the number of today), and a target typed before choosing to quit is not sent (`quit` sends 0). The pace is
Gentle, Normal (default) or Fast; the product one of the eight of the contract (cigarette by default). The form
checks all of this before anything is sent, and the server's codes for `startingBaseline` and `target` are said at
the fields. `lastSessionBefore` is not asked yet.

**The dashboard: counting** (FR-LOG-01, -02, -05, -06). The big "+1" logs one of the product this account used
last on this device (kept in `localStorage` under a key with the account id; the plan's product until then);
"Something else" opens the other seven. A click stores the log in the logbook, counts at once (optimistic: on top
of the server's day), then syncs. When a sync has emptied the outbox, the logs written before it are in the
server's count, and the day its answer brings is shown. A sync that refused logs, or brought nothing about today,
or found the outbox emptied by another visit of the app, makes the dashboard be asked again. An answer of the
dashboard does not replace a day that a newer answer (of a sync or a check-in) brought meanwhile. "Try again" after
a dashboard that could not be loaded sends what waits first, then asks for the dashboard. "N logs waiting to be
sent" (a polite live region, not an alert) is said once a sync could not send them. "Undo" takes back the last log
of this visit (`logbook.remove`, then a sync); a log that a sync already tried to send gets a deletion queued (§6.1).
Refused logs are listed with the words for their reason until each is dismissed with "OK"; they are kept in the
logbook, so they survive a restart. The outbox is sent at the start, when the connection comes back and when the app
comes to the front (`startAutoSync`); coming to the front also loads the dashboard again. A sync never starts after
the dashboard is gone. In a browser without Web Locks the syncs of one page take turns (`app/services.ts`), so a
visit and the one after it never send the same outbox at once. If the dashboard cannot be loaded: an alert with
"Try again"; the heading and the log buttons stay, the check-in does not.

**The check-in** (FR-LOG-04). "Done for today" first sends what waits; if something still waits it says "no
connection" and checks nothing in. Then `POST /days/{date}/check-in`; the answer's day and progress are shown, and
its events in a status region "Checked in" (a type this version does not know is left out). `day_finalized` says
"This day is already closed.", takes that day out of "Still open" and loads the dashboard again. A checked-in day says so instead of the button. Once
today's date is known, `GET /days` asks for the two days before it (worked out from the server's date string, never
from the device's clock or zone); the days among them that are open and not checked in are offered under "Still
open" ("Yesterday", the day before by its date, with day and month from `Intl` in UTC; English uses the British
order, "30 November"). A failure of that request is silent. When a check-in of an earlier day answers without
`streak_extended` and a later day is still open and not checked in (the server leaves the streak out when such a
day has ended it), "Checked in" also says so and that checking that day in keeps the streak ("Yesterday is not
checked in yet, and that ended your check-in streak. …", or the day by its date); otherwise nothing of the kind.

**Nudges on the dashboard** (FR-SOC-03; §4.12). The dashboard asks `GET /nudges` when it opens and when the app comes
to the front again (`app/useToday.ts`). While today is not checked in, a region "Nudges" above the check-in lists
"<name> nudged you to check in." per friend, the first one first; without a nudge there is no region. After the
check-in it is gone, whatever an earlier answer said. A failure of that request is silent: a nudge is a hint, and
the dashboard works without it. A nudge belongs to the day it was asked for: when the date of the server's today
changes, the nudges shown are dropped at once and asked for again, so that a failed request on the new day shows none
rather than yesterday's.

**The progress** (FR-GAME-06): check-in streak, under-limit streak, freezes, level and XP as the server has them
(numbers formatted for the language), a progress bar "XP to the next level", and a note while `provisional`.

**The main menu: a proposal waiting for the owner** (branch `proposal/web-main-menu`, not decided). The dashboard and
the friends, duels, leagues, "More", feed, progress and settings screens share a layout route with
`<nav aria-label="Main">` ("Hauptmenü") and five entries: "Today" (`/`, "Heute"), "Friends" (`/friends`, "Freunde"),
"Duels" (`/duels`, "Duelle"), "Leagues" (`/leagues`, "Ligen") and "More" (`/more`, "Mehr"). The onboarding has none.

- *Why.* The seven entries before (the five above without "More", plus "Feed", "Progress" and "Settings") took three
  rows on a phone, above every screen. Five fit one row. The four kept are what a user opens daily; the three moved
  are opened now and then.
- *What it costs.* The feed, the progress and the settings are one step further away: "More", then the screen. The
  feed is the one a user may miss most, since it is where the friends' news is; nothing on the menu says that
  something new is there.
- *The page "More"* (`screens/MoreScreen.tsx`, `/more`, heading "More"/"Mehr"). A page, not a pop-up: it has an
  address, the back button leads back to it, and nothing has to be opened to be read. Three links in this order, each
  a large plain row in the style of the panels, its name and a line on what is there: "Feed" ("What you and your
  friends reached."), "Progress" ("Your badges and health milestones.") and "Settings" ("Your profile, what friends
  see, notifications and your data.").
- *The current entry* has `aria-current="page"` (react-router's `NavLink` for the first four). "More" is the current
  entry on `/more`, `/feed`, `/progress` and `/settings`, and nothing else is then, so the menu still says where the
  user is.
- *On a phone* (narrower than 40rem, 640px) the menu is a bar fixed at the bottom of the screen, where a thumb reaches
  it: the five links side by side in one row, equal shares, each 48px high (`--touch`), the words not broken (12px on
  a 320px screen, growing to 14px at about 390px, so that "Freunde" and "Leagues" fit five across even in a wide font;
  with enlarged text a word that does not fit its share ends in "…" inside it and never runs over its neighbour).
  There are no icons (no artwork). The current entry is a filled block with heavier letters, so it does not depend on
  colour alone. The bar keeps out of the safe area (`env(safe-area-inset-bottom)` below, the insets at the sides;
  `index.html` sets `viewport-fit=cover` so that a phone reports them). The page gets room at its end for the bar
  (its last button can be scrolled above it), and `scroll-padding-bottom` keeps a field or button that gets the focus
  above the bar. A dialog lies above the bar. On a wider screen the menu stays a row of pills above the page.
- *Order.* In the document the menu stays before the page (`<main>`), one menu and not two, so the keyboard and a
  screen reader meet it first, as before; only its place on a phone's screen moves.

**The friends screen** (FR-FRND-01 to FR-FRND-04; §4.7). It loads `GET /friends`, `GET /me/invite` and
`GET /friends/blocked` together (once, also under strict mode) and shows "Loading" until they answer; only the
newest load is shown. If they fail: the alert in the words of `explain()` with "Try again", the heading and no lists.
Then, in this order: "Requests to you" (only when there are any: "<name> wants to be your friend." with Accept,
Decline, Block), "Your friends" (name, level, XP formatted for the language, both current streaks, the number of
badges; under these the friend's badges and health milestones, see "What a card shows of a friend"; Nudge, Remove,
Block; without friends a sentence on how to get one), "Your requests" (only when there are any:
"Waiting for <name>." with "Take back"), "Add a friend", "Your invite", "Blocked" (only when there are any, with
Unblock and the sentence that lifting a block does not make friends). The buttons of a line carry the name in their
accessible name ("Accept Carol"), and show the verb alone. Every request names the other user in its body, never in
the URL.

- *Changes.* One at a time for the whole screen (see "Changed after the audits", 7); the button of the change is
  busy meanwhile, every other is disabled. Accept answers with the new friend, which is
  put into the list by name (without regard to capitals) at once. Decline, take back, unblock and remove answer
  204: the user leaves the lists at once and the screen says what happened in its status region. Block takes the
  user out of the lists and loads all three lists again (the list of blocks is the server's). After a change whose
  button is gone the focus goes to the heading "Your friends". `friend_not_found`, `friend_request_not_found` and
  `block_not_found` say so in an alert and load the lists again; `friend_limit_reached` says the limit and changes
  nothing.
- *Questions.* Remove, Block and "Get a new code" ask first, in the modal question shared with the logout
  (`ui/Question.tsx`: `alertdialog`, the page behind it `inert`, focus on the safe answer, Tab stays inside, Escape is
  the safe answer). The safe answer gives the focus back to the button that asked.
- *Adding by code.* The field "Invite code of a friend" (`autocomplete="off"`, `autocapitalize="characters"`) loses
  its spaces and dashes and is put in capitals, then checked before sending, each with its own words at the field, which takes the
  focus: empty; not 10 letters and digits; one of 0, 1, I or O. `pending` and `accepted` are said in the status
  region and the lists are loaded again; the field is emptied. `invite_not_found`, `own_invite`, `already_friends`
  and `friend_limit_reached` have words of their own in an alert, and the code stays to be corrected. A 422 on
  `code` is said at the field.
- *Nudging* (FR-SOC-03, FR-SOC-04). Every friend has "Nudge" ("Nudge <name>"), `POST /friends/nudge` with the user
  id in the body, in the screen's one lane. The app never suggests it knows whether the nudge arrived (the server
  answers the same either way, §4.12). After 204 the button gives way to "Nudge sent to <name>. <name> sees it only
  on a day without a check-in.", after `already_nudged` to "You nudged <name> today already."; the sentence takes the
  focus (the button that had it is gone). It is held in the screen's state only: loaded anew, the screen offers the
  nudge again. A 429 is the daily limit of reactions and nudges ("That was the last reaction or nudge for today…",
  not a wait in minutes) and the button stays; `friend_not_found` says so and loads the lists again.
- *What a card shows of a friend* (FR-FRND-03, FR-GAME-09). Below the facts and above the buttons, two quiet lines
  of chips, each led by a word ("Badges", "Health milestones") so they are told apart without colour: the list
  "<name>’s badges" with the names of the badges (`badges.name.*`), and the list "Health milestones <name> reached"
  with only the time of each milestone (`milestones.time.*`: "20 minutes" … "15 years"), both in the app's own
  order (`BADGE_KEYS`, `MILESTONE_KEYS` in `achievements.ts`) whatever order the server sends, and each once: friends
  may see which badges somebody holds but never when they were earned, and an order of arrival could say which came
  first. Keys this version does not know are left out, and the number of badges counts what is shown, so number and
  list agree. Never when a badge was earned, never what a milestone means for the body (that
  is the friend's own health, LEG-04), nothing worked out by the client. A line without an entry is not shown. For
  milestones nothing at all is said then: an empty list from the server means either "none reached" or "kept
  private" (the friend's setting, FR-GAME-09), the screen cannot tell which, and either sentence could be wrong
  about the friend or give away a setting.
- *The invite code.* The code, what it allows, "Copy the link" (`navigator.clipboard.writeText` with the server's
  `url`; "Copied." in a status region of the panel; when the browser refuses or has no clipboard, a read-only field
  "Your invite link", focused and selected, to copy by hand), and "Get a new code" behind its question.

**The invite link** (`<app>/invite#<code>`, built by the server). The code is behind a `#`, so it reaches no server
log. The shell (`InviteLinkGate` in `AppShell.tsx`) takes it from the hash before anything below it is rendered,
holds it in memory (React state of the shell: not in `localStorage`, not in the history, not in the address) and
replaces the address with `/friends` (a history replace: a reload or the back button sends nothing again, and the
code is not left in the history). A hash that is no valid code is held as "broken". Signed in, the friends screen
takes the held invite once (a second call gets nothing, so React's strict mode sends nothing twice) and sends it:
the outcome is said as after the form (status for `pending`/`accepted`, the same alerts for refusals); a broken one
says "This invite link is not complete…" and sends nothing. A code that was not sent (no connection, a refusal) is
put into the field "Invite code of a friend", to be sent again. Signed out, the guard leads to the login, which says why
("Log in to answer the invitation…"); after the login the app goes to `/friends` instead of `/`. An account without
a plan does the onboarding first (the plan is the gate of the whole signed-in area): the invite waits in memory, and
after the plan the app goes to `/friends`, not `/`. The held invite is lost with a reload of the page, before it
was answered: the link has to be opened again. Somebody without an account is asked to sign up first and then open
the link again, since the sign-up goes through a mail link in another tab.

**Not built yet** (slice 3a): the avatar (no artwork; §6.2 "Open points"), the longest streaks, "friends since",
a share button of the system
(`navigator.share`), and a QR code of the link.

**The duels screen** (FR-COMP-01 to FR-COMP-05, FR-COMP-09; §4.8). It loads `GET /duels` and `GET /friends` (whom
to challenge) together, once, and shows "Loading" until they answer; only the newest load is shown
(`app/useDuels.ts`). If they fail: the alert in the words of `explain()` with "Try again", the heading and no lists.
Without any duel to list: "No duel yet. Challenge a friend: who reduces more wins." Then, in this order, each list
only when it has a duel in it, in the server's order (newest first):

- "Challenges to you" (`proposed`, not the challenger): "<name> challenges you to a duel over <period>." and "You can
  answer until <day month>" (the date of `expiresAt` in the account's time zone, `me.timeZone`, not the device's),
  with Accept and Decline ("Accept the duel with <name>"). Accept answers with the duel: the status says "The duel
  with <name> is on. It starts on <startsOn>." and the duels are loaded again.
- "Your challenges" (`proposed`, the challenger): "Waiting for <name>." with the period and "Take back".
- "Running" (`active`): "Against <name>", "<period>, <startsOn> to <endsOn>" ("1 week, 30 November to 6 December 2026":
  both dates, because an accepted duel starts on the next day; the period alone while a duel has no dates; the year
  by the rule of the leagues screen, `periodEnds`: the end always with its year, the start only when its year differs,
  "1 December 2026 to 29 May 2027", as a duel may last half a year and a finished one stays in the list), the user's own reduction ("You: 40 % less", or
  "12 % more" above the baseline: never a minus sign), who is ahead ("You are ahead.", "<name> is ahead.", "You two
  are level."; without a standing "No day counts yet." when no day of either side counts, otherwise "Who is ahead
  shows once you both have a final day."), of the friend only "<name>: N days counted", and one note for the list:
  "Open days can still change. Of your friend only final days count." "Show the days" (`aria-expanded`) loads
  `POST /duels/show` and shows a table "The days of the duel with <name>" (Day, You, <name>) with the levels in
  words (Smoke-free, Well under, Under, Not under; an own day that does not count yet is "Still open", a day of the
  friend that is not final "Not final yet"); a second click hides it, and the next one loads it again.
- "New duel": "Whom do you challenge?" (the friends by name, the first one chosen), the period as four radios (1 week
  by default, 1 month, 3 months, 6 months), "Challenge" (`POST /duels`): the status says "<name> is challenged and has
  72 hours to answer." and the duels are loaded again. Without friends: "You need a friend to duel with." and a link
  "To your friends".
- "Finished" (every other status, except a challenge the user declined themself, which is nothing to list): a
  completed duel says who won ("You won against <name>.", "<name> won this one.", "A draw with <name>."), both
  reductions in whole percent and "+N XP" only when the XP are above zero (FR-COMP-03: a reward of 0 is not
  celebrated), with "Show the days" as above, and the dates line as for a running duel. `declined`, `expired`, `cancelled` and `forfeited` say what happened.
  An opponent that is `null` (not friends any more, or the account is gone) is not named: general words instead.

*What is shown of the other side, and why.* Exactly what the server sends and nothing worked out from it: while a duel
runs, who is ahead and how many of the friend's days are final (the server also sends the friend's smoke-free days
and check-ins; the screen leaves them out to keep the running duel to the standing), never a percentage of the friend
(the server sends none: a figure that moves daily could be calculated back, §4.8); the friend's reduction only once
the duel is decided. The note says that the user's own open days can still change and that the friend's side lags
(final days only). The levels are words, never numbers.

*Where ids travel.* The duel id goes in the body of `/duels/show`, `/duels/accept`, `/duels/decline` and
`/duels/cancel`, the friend's user id in the body of `POST /duels` (as the value of the select's options); none is
ever in a URL or in the address bar.

*Changes.* One at a time for the whole screen (see "Changed after the audits", 7); the button of the change is busy
meanwhile, every other is disabled. Decline and take back answer 204: the duel
leaves the lists at once and the status says what happened. After accept, decline and take back the focus goes to the
heading "New duel" (the button that had it is gone). `duel_exists`, `duel_limit_reached`, `friend_not_found` (when
challenging), `duel_not_open` and `duel_not_found` (when answering, taking back or showing the days) have words of their
own in an alert, and the duels are loaded again; `plan_required` has words of its own; every other error is said by
`explain()`.

**Not built yet** (slice 3b): the avatar, the time of day until which a challenge can be answered (only the date is
said), the friend's smoke-free days and check-ins, and a link from a friend in the friends screen to challenge them.

**The leagues screen** (FR-COMP-06 to FR-COMP-08; §4.9). Under the heading, a row of toggle buttons (`aria-pressed`,
in a group "Which league"): "Week" (pressed when the screen opens), "Month", "Quarter", "Half-year" and "XP of the
week". The first four load `GET /leagues?type=<week|month|quarter|half_year>&period=current`, the last
`GET /leagues/xp` (`app/useLeague.ts`). The pressed button follows the newest click at once; only the answer to the
newest question is shown, an older one that arrives late is thrown away. While it is on its way the screen says
"Loading" and shows no league (not the one of the button before). A league shows its dates ("16 November to
22 November 2026", from `startsOn`/`endsOn` as plain dates in UTC, never the device's zone) and an ordered list
"Standings" in the server's order. The year is always said, as a period looked back on may be of an earlier year, and
at both ends when the period crosses one ("28 December 2026 to 3 January 2027"; `periodEnds` in `app/dates.ts`). The
dates, or "There is no league for you in this period.", are in one live region (`aria-live="polite"`, no role, not a
boxed notice) that is in the page under the toggles from the start and stays the same element, so a new period is
read out (NFR-09). When the user's own entry is the only one, "Nobody to compare with yet." follows the list with a
link "Add friends" to `/friends`. The rows of the list:

- *Running* (`final` false): of the period asked for as `current`, one sentence that the league still runs and that
  of the friends the user sees who is ahead, over the days final for both. The server calls a league final only when
  a result is stored for the user, so an earlier period can stay not final for good (the user was not in it, or its
  result is still being worked out); of such a period the sentence is "This period is over. There is no final result
  for you: it is still being worked out, or you were not in it." Which one is said follows the period the screen asked
  for, never the device's clock. A friend is "<name> … ahead of you", "level with you" or "behind you", without
  a rank or a percentage (the screen shows none even if one were sent); without a standing "No day counts yet" when
  the friend has no day that counts, otherwise "compared once you have a final day". The user's own entry
  (`aria-current="true"`) is "<rank>. You … N % less" ("N % more" above the baseline, never a minus sign), without a
  rank while the server sends none, and "No day counts yet" without a percentage.
- *Final*: "<rank>. <name> … N % less" for everybody with a rank, without a percentage where the server sends none
  (a result over fewer than 7 days: "too few days for a percentage" then), and "<name> … No day counted" for somebody without a stored result. Above the
  list, the user's award: "You finished 2nd of 3 and earned 100 XP.", without XP "You finished 4th of 5." (English
  ordinals by `Intl.PluralRules` with `type: 'ordinal'`; German "Du bist 2. von 3 geworden …").
- Of everybody with a day that counts, the figures the server sends of everybody (§4.9 "Always"): smoke-free days,
  check-ins, counted days, in a line under the name. The standing, the percentage or the XP ends each row.
- *The period before.* "The one before" asks for the period before the one shown, by its key, worked out from
  `startsOn` and the type in `app/periods.ts`: the period that holds the day before `startsOn` (ISO week with the ISO
  year, `2027-01-04` → `2026-W53`; `YYYY-MM`; `YYYY-Qn`; `YYYY-Hn`), pure date arithmetic on the date string in UTC.
  Any period but the current one has "The current one" (`period=current`). `league_not_found` (404, a period that has
  not begun for the user) is no error: "There is no league for you in this period." with "The current one". When the
  button that was clicked goes with the league it belonged to, the heading takes the focus (`Page`'s `view`).
- *The XP of the week*: its dates, "<rank>. <name> … N XP" (the user as "You", numbers formatted for the language),
  and the sentence "XP say how active somebody was, not how much they smoked." It has no "The one before": the
  server has only the running week.
- *Failures.* The alert in the words of `explain()` (and words of its own for `plan_required`) with "Try again",
  which asks the same question again; the heading and the toggles stay.

A percentage and its sign, and a number and "XP", stay on one line through a span that does not wrap (`.nowrap`),
not through a non-breaking space as on the duels screen: the text of a row is what the tests match.

*Where ids travel.* Nowhere: `type` and `period` name a kind of period and a calendar period, and say nothing about
a person; the address bar stays `/leagues`.

**Not built yet** (slice 3c): the avatar; the period shown in the address (a reload starts with the running week
again); a period chosen directly (only one step back at a time); a way forward other than "The current one".

**The feed screen** (FR-SOC-01, FR-SOC-02, FR-SOC-04; §4.12). It loads `GET /feed` once and shows "Loading" until it
answers; only the newest load is shown (`app/useFeed.ts`). If it fails: "The feed could not be loaded." with the words
of `explain()` and "Try again". The entries are a list "What you and your friends reached" in the server's order, each
a card with one sentence (`screens/feed/words.ts`): "Bob reached level 5.", "Bob earned the badge “7-day check-in
streak”.", "Bob won a duel against Carol." ("Bob won a duel." without an opponent), "Bob and Carol drew a duel.",
"Bob reached a health milestone: 12 hours since the last session."; an own entry speaks to the user ("You reached
level 3."). An entry of a type, badge or milestone this version does not know, or without the value its type needs
(a `level_up` without a level, whether the value is `null` or missing from the JSON), is left out; with nothing left: "Nothing here yet. What you and your friends reach
shows up here." No entry has a time, and the page has no `<time>` (FR-FRND-03). The names of all badges and the
milestone words are under `badges.name.<key>` and `milestones.name.<key>` (`app/achievements.ts` says which keys this
version knows), for the badges screen to reuse. In German the milestone words say "seit dem letzten Eintrag", the
app's word for a session (as English says "session"), not "Rauchen": the friend may only vape.

- *Reactions.* An entry of somebody else has a group named "Your reaction: <the entry's sentence>", so that a
  screen reader says which entry the buttons are for, with three toggle buttons (`aria-pressed`):
  👏 Cheer, 💪 Strong, 🔥 Keep going (the emoji hidden from screen readers). `POST /feed/reactions` with the entry id
  in the body; the button marked is the reaction the answer says is stored. XP above zero are said in a status inside
  the entry ("+2 XP for your reaction."); a changed reaction earns nothing and says nothing. The reaction chosen
  already is not sent again. One request at a time for the whole screen: meanwhile every reaction button is
  disabled, and the focus goes back to the clicked one afterwards. `feed_entry_not_found` says "This entry is not in
  your feed any more." and loads the feed again; a 429 is the daily limit of reactions and nudges; everything else is
  said by `explain()`. Nothing is marked after a failure.
- *Own entries* have no buttons, and list who reacted ("Reactions": "👏 Bob cheers", "🔥 Carol says keep going"), as
  the server sends it (only to the owner); without a reaction there is no list.

*Where ids travel.* The entry id goes in the body of `POST /feed/reactions`, the friend's user id in the body of
`POST /friends/nudge`; the address bar stays `/feed`.

**Not built yet** (slice 4a): the avatar, and a feed that loads more than the server's 50 newest.

**The progress screen** (FR-GAME-06, FR-GAME-08, FR-GAME-09, LEG-04; slice 4b). `/progress`, "Progress"
("Fortschritt") on the page "More" after "Feed" (§6.2 "The main menu"). Two regions, "Badges" and "Health milestones", each loaded by
itself (`useBadges` and `useHealthMilestones` in `app/useProgress.ts`), each with "Loading" until it answers, only its
newest load shown, and its own lane: if one fails, it says "The badges could not be loaded." (or "The health
milestones could not be loaded.") with the words of `explain()` and a "Try again" that loads only that one; the other
region stays as it is. "Try again" gives the focus back to itself when the load fails again, and to the region's
heading when it succeeds (`useRetry` in `app/hooks.ts`): never to the top of the page (NFR-09). Dates are said in the
account's time zone (`me.timeZone`) and language, never the device's.

- *Badges.* All 17 of `BadgeKey`, in its order (`BADGE_KEYS` in `app/achievements.ts`), each a card with its name
  (`badges.name.<key>`), what it is for (`badges.about.<key>`, written from SRS Appendix B) and "Earned on 22 November
  2026" or "Not yet". Under the heading, always: "A badge is awarded when what earns it is final: a day 48 hours after
  it ended, a duel when it is decided, a league when its ranks are stored." (§4.10 "When a badge is awarded"), so that
  nobody waits for one right after a check-in. Above them "N of 17 earned", which counts only the badges this version knows; a badge the
  server sends that this version does not know is left out. Earned and not yet differ in words; a gold edge only adds
  to that. Nothing is red. "Limit halved" and "Target reached" are about a checked-in day, "Target reached" only in a
  plan that began above the target, and a league champion is first among at least three people who reduced, as
  Appendix B says.
- *A new badge* (FR-GAME-06). A badge is new when this device has not shown it to this account and it was awarded
  in the last 14 days by the device's clock. This is the one place where the web client reads the device's clock: a
  device that has shown nothing yet (a new browser, cleared storage) must not celebrate badges of years ago, and a
  wrong clock costs a celebration, nothing else. A new badge is celebrated once: a status "New badge" says "New
  badge: <name>" (one line per badge, its own class `.badge-celebration`), and its card carries the word "New". It is
  remembered as shown only after the render that put it on the screen (an effect in `useBadges`): an answer that
  arrives after the user left the screen, or that was thrown away for a newer one, was not shown, and the next visit
  celebrates it. It is kept in `localStorage` under `smoke-detector.shown-badges.<user id>` (`app/shownBadges.ts`,
  kept like the last product): per account, so that another account in the same browser has its own. A few keys need
  no database of their own. Logging out on the dashboard or the onboarding removes the entry of that account. Where
  the browser keeps nothing, every visit celebrates the badges of the last 14 days again, which is accepted. The
  celebration is words and a quiet gold edge: no sound and no animation. Two costs of this memory are accepted:
  after a logout and a new login, the badges of the last 14 days are celebrated again on that device (the logout
  forgot which were shown); and a badge this device first sees more than 14 days after it was awarded (the app not
  opened for that long, or opened only on another device) is shown as earned but not celebrated.
- *Health milestones* (LEG-04). They are told as what studies found for people who stopped smoking, never as facts
  about the user's body and never as a promise for a day. First the disclaimer ("This is general information, not
  medical advice. It says nothing about your own health."), then "Counted from 1 December 2026, 08:00." (a 24-hour
  clock in both languages; it does not say what kind of start it is, since it can be a logged session or the day
  named in the plan), then the lead "What studies found for people who stopped smoking, by the time since the last
  cigarette:", then the 8 of `HealthMilestoneKey` in its order, each with a heading "After 20 minutes" … "After 15
  years" (`milestones.after.<key>`), the summary of SRS Appendix C as a sentence and nothing more
  (`milestones.summary.<key>`; where the appendix gives a span of time, "Time span: 2 weeks to 3 months."), and "Time
  reached" or "This time is reached on 15 December 2026, if no session is logged before then." No sentence says
  "your" heart, blood, lungs, circulation or risk; English and German say the same. German says "Eintrag" where
  English says "session", and says "Rauchen" only where the sentence is about what the studies looked at (the lead,
  the vaping note), since the words are also shown to somebody who only vapes. Both come from the server (`reached`,
  `reachedAt`): the app works out no milestone and reads no clock of the device. A milestone this version does not
  know is left out. With `vapingOnly`, after the lead: "These milestones were worked out for smoking. For vaping the
  evidence base differs." With `since: null`: "Nothing to count from yet. The milestones start with your first
  logged session." and no list. The disclaimer and the sources (the World Health Organization and the US Centers for
  Disease Control and Prevention, named without links, at the end) are always there, also while loading and after a
  failure. No milestone is celebrated or sent anywhere from this screen, and the region has no button except "Try
  again".

*Where ids travel.* Nowhere: both requests are for the signed-in user; the address bar stays `/progress`.

**Not built yet** (slice 4b): a celebration of a new badge on other screens (the dashboard, the feed) or as a
notification; sound and haptics (FR-GAME-06 names them; the web client stays silent); badge images; a memory of the shown badges shared between devices (each device celebrates a badge once).

**The settings screen** (FR-ACC-07, FR-ACC-09, FR-GAME-09, FR-SOC-01, FR-NOTIF-03; slice 5a). `/settings`,
"Settings" ("Einstellungen") last on the page "More" (§6.2 "The main menu"). Six regions, each saved by itself with its own button and
its own lane (one request at a time), each saying what the server answered: nothing is shown as saved that the
server did not take. A button that is disabled while its request is on its way gets the focus back after a success;
after a problem the alert or the field takes it (NFR-09).

- *Profile* (`screens/settings/ProfileSection.tsx`). Display name, avatar (the 12 presets of `AvatarKey` as radios
  "Avatar 1" … "Avatar 12": there is no artwork yet), language (a select, each language named in its own words) and
  time zone (a select of the browser's zones, `Intl.supportedValuesOf('timeZone')`, with the account's own and the
  device's added when the browser does not list them, so that a zone the server knows under another name is still
  shown as it is). When the device's zone differs from the one chosen, a button "Use this device's time zone
  (<zone>)" chooses it and gives the focus to the select. The email address is shown as text, with "It cannot be
  changed here." "Save profile" sends `PATCH /me` with only the members that differ from the account, the name
  exactly as typed (the server trims it); with none it sends nothing and says "Nothing was changed.". An empty name
  is caught before ("Please enter a display name." at the field). A refused name or zone is said at the field, which
  takes the focus, as on the register screen. After a success the form shows the account the server answered with
  ("Profile saved."), and the account goes to the whole app through `setMe`: a changed language switches the app
  only then, after the server took it. After a failure the choice stays, and the next "Save profile" sends it again.
- *What friends see* (`PrivacySection.tsx`; FR-GAME-09, FR-SOC-01). Loaded with `GET /me/settings`. A radiogroup
  "Your health milestones" with "From two weeks on", "None" and "All" (`from_two_weeks`, `private`, `all`), each with
  a sentence of what friends see with it, and a checkbox "Show my achievements in my friends' feed" with what "off"
  means. "Save" sends both with `PUT /me/settings`, exactly as chosen, and says "Saved. It counts from now on." with
  what the server answered. This changes what other people see, so it is exact: a sharing value this version does
  not know is shown as no choice with a note (never replaced by a guess that the next "Save" would store), and
  saving without a choice asks for one ("Please choose what friends see of your health milestones.") and sends
  nothing. Choosing one removes that alert and the note at once, not only at the next "Save". After a failure the
  choice stays on the screen, and an alert says "Not saved: what was set before still counts." with the words of
  `explain()`; choosing again does not remove that one, since it stays true until something is saved. The sentence
  of what "off" means is the checkbox's accessible description (`aria-describedby`, the `hint` of `Checkbox`).
- *Notifications* (`NotificationSection.tsx`; FR-NOTIF-03). Loaded with `GET /me/notification-settings`. The choices
  hold for every device of the account. A checkbox for each kind, in the
  order of the contract ("Daily check-in reminder", "Streak at risk", "Duels: invitation, start and result",
  "Overtaken in a league", "Reactions to your entries", "Nudges from friends", "Badges"), the reminder time as a
  select of the 96 quarter hours (the contract's steps), and the quiet hours "Quiet from" and "Quiet until" as the
  same selects (a time set elsewhere that is not a quarter hour is added as it is). Under them "Quiet hours hold
  back everything except the check-in reminder: it comes at the time you chose.", and with the same time twice
  "The same time twice: no quiet hours." "Save" sends every member with `PUT /me/notification-settings` (it replaces
  all) and says "Saved." with what the server answered; a refused time is said at its field, with "Not saved" in
  the alert.
- *Notifications in this browser* (`PushSection.tsx`, with `core/push/webPush.ts`; FR-NOTIF-01): see "Notifications
  in this browser" below.
- *Your data* (`DataSection.tsx`; FR-ACC-07). "Everything we store about you, as one JSON file. It holds your logs:
  keep it somewhere safe." and "Download my data": `GET /me/export` with the signed-in API client (a plain link
  could not carry the access token), handed to the browser as `smoke-detector-data.json` through a link to an object
  URL, which is revoked 30 seconds after the click (some browsers start the download only after `click()` has
  returned), or at once when the screen is left before that. The export lives only in that function: it is not kept in the state of
  the screen, not written to storage and not logged. "Your data was downloaded as a file." after it; at the limit of
  5 exports an hour the alert says when the next one is possible ("… in 30 minutes.").
- *Delete account* (`DeleteSection.tsx`; FR-ACC-08), last: see "Deleting the account" below.

"What friends see", "Notifications" and "Notifications in this browser" are loaded each by itself
(`app/useSettings.ts` and `PushSection.tsx`, with `useLoaded` in `app/useLoaded.ts`, which the progress screen uses
too), each with "Loading" until it answers. One that cannot be
loaded says "These settings could not be loaded." with "Try again" and shows no form: a form over settings that
were never loaded would show defaults as if they were the user's, and saving it would overwrite them. The other
regions stay as they are.

*Where ids travel.* Nowhere: every request is for the signed-in user; the address bar stays `/settings`. The device
id of Web Push travels in the body of `POST /devices` and `POST /devices/remove` only.

**Notifications in this browser** (FR-NOTIF-01, FR-NOTIF-03; §4.15; approved by the owner on 2026-12-08;
`app/web-push.test.tsx`). Web Push, with the browser's permission as the opt-in. `core/push/webPush.ts` holds the
browser's side; the settings, the start of the signed-in app, the logout and the deletion of the account use it, and
every request goes through the API bound to the account (`services.apiFor(me.id)`).

- *The region* "Notifications in this browser" ("Mitteilungen in diesem Browser"), after "Notifications". Opening it
  asks the browser for nothing (no permission, no subscription). It says one of: "This browser cannot show
  notifications of the app." (no `Notification`, `navigator.serviceWorker` or `PushManager`: nothing is asked of the
  server either); "Notifications cannot be set up yet: this page is not ready for them. Try again in a moment." with
  "Try again" (no service worker of the app after waiting 5 seconds for one: a worker that is merely slow, and always
  the dev server; nothing is asked of the server);
  "Notifications in the browser are not set up on this server." (`GET /devices/web-push-key` answers `null`); "The
  browser does not allow notifications for this site. You can change that in the browser's settings for this site."
  (permission `denied`: the app does not ask again, so there is no button); "Notifications are off in this browser."
  with "Turn on notifications in this browser"; "Notifications are on in this browser." (a subscription and the
  permission `granted`, and the account's own: see "Nobody inherits a subscription") with "Turn off notifications in
  this browser". A key that cannot be loaded says "These settings could not be loaded." with "Try again", like the
  other regions.
- *Turning on* first checks that the server's key has the right shape (65 bytes), so that nobody sees the browser's
  question for something that then fails; a key of another shape says "Notifications could not be turned on." Then
  it asks for the permission, on the button only and as the first thing the click does for the browser (some
  browsers allow the question only right after a click of the user). `denied`: the words above, no button. No answer
  (the question closed): "The browser's question was not answered, so notifications stay off." `granted`: the push
  manager subscribes with `userVisibleOnly: true` (every push shows a notification) and the server's key as its 65
  bytes, and the subscription is registered with `POST /devices {deviceId, platform: 'web', subscription: {endpoint,
  keys: {p256dh, auth}}}`. Right before that request leaves, the device remembers that this account turned it on
  (`smoke-detector.push-account` = the account's id; changed after the audit of 2026-12-09: written only after the
  server's answer, a start of the app in another tab during the request found a subscription of nobody and ended the
  fresh opt-in). When the server refuses it, the account is forgotten again, the subscription is ended (none is left
  that the server knows nothing of) and an alert says "Notifications could not be turned on." with the words of
  `explain()`; the subscription is not ended when the request was not sent because the token is somebody else's by
  now (`WrongAccountError`: somebody else signed in in another tab), nor when it is remembered as somebody else's: it
  may be theirs by now.
- *A turn-on that is overtaken.* A logout, a turn-off or a deletion of the account in this page overtakes a turn-on
  that is still underway. The generation it compares against is taken after the browser's question was answered (the
  question can stay open for a long time, and nothing done meanwhile concerns the answer). Overtaken before
  `POST /devices` leaves: nothing is sent, the subscription made for it is ended and the account is not remembered.
  Overtaken while the request was out: the device is removed again (`POST /devices/remove`, while the token is this
  account's) and the subscription ends, unless it is remembered as somebody else's by then. Either way the region
  says "Notifications could not be turned on."
- *Turning off* forgets the account as the owner (`push-account` removed) and stops what the start and the settings
  do in the background, sends `POST /devices/remove {deviceId}`, then ends the subscription. The subscription ends
  also when the server cannot be told: the browser gets nothing from then on, and the server deletes a device whose
  push service says it is gone (§4.15). It does not end when the removal was not sent because the token is somebody
  else's by now (`WrongAccountError`), and a subscription remembered as somebody else's is not touched at all. When
  the browser does not end the subscription (`unsubscribe()` answers `false`), the region says "Notifications could
  not be turned off."; the account is not remembered any more, so the next start ends the subscription instead of
  registering it against the user's "off".
- *Nobody inherits a subscription* (LEG-03; decided after the audit of 2026-12-09, replacing the earlier choice to
  move a subscription to whoever is signed in). The browser has one subscription for the site, whoever is signed in,
  and the permission was given by whoever pressed the button. So the device remembers whose choice it was
  (`push-account`, an id and nothing else). A subscription whose remembered account is not the signed-in account
  (somebody else's id, or no id at all) is never registered for the signed-in account: at the start of the app and
  when the settings load it is ended (`unsubscribe()`, the key removed), without a request to the server and without
  a question, and the settings say "off". Whoever signs in next has allowed nothing: they get no notifications until
  they press the button, and the browser stops showing the notifications of the one before. Only `core/push/webPush.ts`
  writes and removes the key: turning on writes it (and takes it back when it fails or is overtaken); turning off, the logout (`leaveOnLogout`), the deletion of the
  account (`endSubscription`, or `forgetPushAccount` when somebody else is signed in by then) and every path that
  ends the subscription remove it. `forgetAccountOnDevice` does not need to know it.
- *Registered again.* The account's own subscription with the permission `granted` is registered again at every
  start of the signed-in app (`registerAtStart`, in the account gate) and when the settings load, without asking for
  anything and without a request in a browser that has no subscription, so that a subscription the push service
  renewed reaches the server without the user opening the settings. One registration per account and subscription in
  a page: the start and the settings share it, so opening the settings right after the start sends one `POST
  /devices`. When the browser says which key a subscription was made with, the start asks for the server's key, and
  when it is not the same the subscription is made anew first (the permission is given already). When the settings
  say "on" and that registration is refused, the region keeps "on" and says "The server could not be told that
  notifications are on in this browser, so they may not arrive. The app tries again at the next start." with the words
  of `explain()`. A subscription whose permission was taken back (`denied`) is removed and ended at the start.
- *Logout, turning off and deleting come first.* Each of them, and ending somebody else's subscription, counts a
  generation on before anything else (`stopUnderway`). A registration of the start or of the settings that began in
  an earlier generation, or whose account is not remembered any more, sends nothing: it is checked right before
  `POST /devices` leaves, also when the server's key arrives only after the logout. A registration already on its way
  is waited for before the device is removed, so the removal comes after it.
- *The device id* is made once per installation (`crypto.randomUUID()`) and kept in `localStorage` under
  `smoke-detector.device-id` (in a browser that keeps nothing: one for the page). It names the installation, not the
  user, so neither a logout nor `forgetAccountOnDevice` nor deleting the account removes it.

*Known limits.*

- Safari on iOS and iPadOS gives Web Push only to the app added to the home screen (opened from there): in a tab of
  Safari the region says the browser cannot do it.
- A subscription the browser dropped by itself (it cleared site data, or the push service renewed it while the app
  was closed) is not made again by the app: the region says "off", and the user turns notifications on again. The
  worker does not handle `pushsubscriptionchange` (it has no token to register with); the next start registers a
  renewed subscription that the browser has. The server deletes the dropped one when its push service says it is
  gone.
- A session can end without the device being removed: a renewal that is refused (the session ran out or was ended
  on the server), and a password reset in this tab. A logout in another tab does remove it: that tab runs the same
  logout, and the subscription is the browser's, not the tab's. Then the server keeps the device row of the account
  before until a push to the ended subscription fails with 404 or 410 (§4.15). Until the next start of the app, this
  browser can still show that account's notifications; from the next start on (whoever signs in, the subscription is
  not theirs) the subscription is ended and nothing is shown in this browser any more.
- A logout without a connection: the device cannot be removed, but the subscription is ended all the same, so the
  browser shows nothing more; the server keeps the device row until a push to it fails with 404 or 410.
- The start asks for the server's key once more (`GET /devices/web-push-key`) when the browser says which key its
  subscription was made with, also when the settings ask for it again shortly after.
- Turning off and logging out wait for the server's answer (at most the API's 30 seconds) before the subscription
  ends.
- A logout in another tab overtakes only what that tab does. A tab that still holds a valid access token can turn
  notifications on (and the server registers the device) for up to the lifetime of that token after a logout in
  another tab. Whoever uses the browser then can see that account's notifications until the next start of the app
  ends the subscription or keeps it (it keeps it only for the account it is remembered for).
- When the device's storage was cleared but the browser kept its subscription (`push-account` is gone), the next start
  finds a subscription of nobody and ends it: the user has to turn notifications on again.
- Nothing here has run in a real browser in the tests: the browser's parts are stand-ins (`app/web-push.test.tsx`).

**Deleting the account** (FR-ACC-08; slice 5a, with the change to the session code approved by the owner on
2026-12-08; `app/delete-account.test.tsx`). The last region of the settings, "Delete account" ("Konto löschen"):
what deleting means (everything stored about the user is deleted at once and cannot be restored; running duels end
without a winner; to keep the data, download it first), the field "Your password" (`type="password"`,
`autocomplete="current-password"`), a checkbox "I understand that my account and all my data are deleted for good."
and the button "Delete my account". Without the password ("Enter your password.") or without the tick ("Tick the box
to confirm.") nothing is sent, and the words are said at the field and the box. Then `DELETE /me` with
`{password}`, exactly as typed, through the API bound to the account; the button is disabled while it is on its way.

- *204:* the device forgets what it kept for the account, in every case (its keys in `localStorage` through
  `forgetAccountOnDevice`, and its logbook: `services.removeLogbook`, see below; a database that cannot be deleted
  stops nothing). The server deleted the account's devices with it; when the session is still this account's (see
  next), the browser's push subscription ends too, without a request (unless it is remembered as somebody else's),
  and the account is no longer remembered as its owner (`push-account`; when somebody else is signed in by then, only
  the key goes, and their next start ends a subscription that is not theirs). Then the session ends with `Session.end()`, **but only when it is still this account's**:
  `session.userId()` is the deleted account's id, or `null` (whose it is cannot be told). All tabs share one refresh
  cookie, so somebody else may have logged in in another tab while the deletion was on its way, and this tab's token
  is theirs now. Their session is not ended: the account gate sees the other user and builds the signed-in area anew
  for them, and no word about the deletion is shown or left for a later login screen (it is not their account).
  When the session ends, the word for the login is taken first, in the account's language ("Your account and
  everything stored about you is deleted."); the guard of the signed-in area then leads to the login, which shows the
  word in a status region, in the language the deletion was asked in (`lang` on it), while the login itself speaks the
  browser's language again: the account's language is gone with the account. The region is in the page empty first,
  and the word is put into it a moment after the login screen appeared (an effect, in a later task): several screen
  readers pass over a live region that arrives already filled. The word is handed over in memory
  (`LoginNoteContext`, held by the shell), not in the address or the history, so a reload does not say it again.
- *401 `invalid_credentials`:* "That is not your password. Nothing was deleted." The tick stays, the user stays signed
  in. A wrong password is no expired session: the API layer renews the token only for `unauthorized`, so nothing is
  asked again and nothing is sent twice.
- *429:* "Too many attempts. Nothing was deleted. Try again in N minutes." with the wait the server sends
  (`Retry-After`, in whole minutes rounded up, as `minutesToWait` elsewhere; "1 minute" in the singular). Without the
  header: "Too many attempts. Nothing was deleted. Try again a little later." The limit may be the one on wrong
  passwords (§4.5) or another one, so the words do not name a reason.
- *500 with the server's own problem document:* "The server could not delete the account. Nothing was deleted. Try
  again later." The server rolls the deletion back as one transaction when it fails.
- *No answer, 502, 503, 504, or a 500 that is not the server's problem document* (the HTML page of a proxy or of the
  hosting): "No answer from the server. Your account may or may not be deleted. Load the page again to find out." A
  proxy that gave up waiting knows nothing of what the server did meanwhile. Nothing is forgotten on a guess: the
  session and the device stay as they are.
- After every answer, and without one, the password field is emptied.

*Removing the logbook* (`services.removeLogbook`). From its first step on, the services open nothing of that account
again in this page: `logbookFor` of the deleted account rejects with `LogbookUnavailable` (which the dashboard's sync
and `logOutHere` already take as "no logbook"), so neither a sync of the dashboard nor the background sync can make
the database again after it was deleted. Then the logbook this page has open is emptied and closed, and the database
is deleted with `indexedDB.deleteDatabase`. Every connection of the logbook closes itself when another connection
wants to delete or upgrade its database (`openLogbookDatabase`, idb's `blocking`): another tab of the app that holds
the deleted account's logbook open lets it go at once, and the deletion is not held up. A logbook on a closed
connection fails each call with a rejection (the browser's `InvalidStateError`): a sync then fails as a sync can
(the dashboard says nothing and tries again at the next trigger), never with a crash. The services forget a
connection that let itself go, so the next `logbookFor` of a live account (the database was upgraded by a newer
version of the app in another tab) opens a fresh connection instead of reusing the closed one.

*`Session.end()`.* The server has ended every session of the account already, so there is nothing to log out of:
`end()` sends nothing, forgets the token at once, sets `signedOut`, tells the listeners and raises the generation, so
that an answer on its way (a refresh) cannot sign anybody in again. It leaves no "logout owed" flag (and clears one
from before): an owed logout would be sent at every start, and the start would never ask for a token again. The
reset page uses it too: a password reset in a tab that was signed in ends the session there at once, instead of
asking for a new token to find out (an answer that never came left the tab looking signed in with a token the server
refuses).

*The password* lives in the field only. The field is not controlled by React (so the password is not mirrored into
the page as an attribute); it is read when the form is sent and emptied after every answer. It is never written to
the state of the screen, to storage, to the address, to a log or to the console.

*Known limits.*

- Other tabs of the account are not told: they notice at their next request (refused, the renewal refused too,
  signed out). Their keys in `localStorage` are gone already, and their connection to the logbook closes itself when
  the deletion asks. A tab that still runs a version of the app from before this rule (its connection does not
  close itself) holds the database: the deletion waits for it, and when the deleting tab closes first the browser
  gives the deletion up, so that database stays on the device. (Changed after the audit of 2026-12-09: before, this
  said the browser deletes it once that tab closes it, which is not so, and no connection let go.)
- Another tab of the deleted account can put a logbook back on the device (second audit of 2026-12-09). Its
  connection lets go, but the tab does not know yet that the account is gone: a log made there before its next
  request opens a new logbook for the account and stores the log in it. The request that follows is refused, the
  session ends by itself, and a session that ends by itself does not clean the device (the limit under "Logout").
  That database, with the logs made in that moment, stays until the browser's data is cleared. The price of the
  alternative was worse: without letting go, the other tab kept the whole logbook on the device.
- A logbook connection that closes itself while its tab is at work makes that one step fail: a check-in or a log in
  the same instant is answered with an error and works at the next try; a sync is sent again. Nothing is lost
  silently, but the message can be the one for a browser that keeps no data.
- (Changed after the audit of 2026-12-09.) Before, every 5xx said "Nothing was deleted", which a proxy's 502, 503 or
  504 cannot know, and a 429 named "wrong passwords" and a fixed quarter of an hour, whatever the server sent.
- An answer that never came leaves it open whether the account exists. Loading the page again finds out: the
  restore of the session is refused when the account is gone.
- A reset of the password in a tab that is signed in with another account than the one of the link ends that
  session here as well; the next login brings it back.

**Not built yet** (slice 5a): avatar artwork.

**Logging out with logs waiting** (NFR-03). "Log out" on the dashboard first tries to send what waits. If
something still waits it asks ("Log out anyway?", a modal `alertdialog`, the focus on "Stay logged in"). Logging out
empties the logbook of the account on this device (`logbook.clear()`) and forgets what the app keeps for the
account in `localStorage`, the product logged last and the badges shown (`forgetAccountOnDevice` in
`app/deviceMemory.ts`), before `session.logOut()`. "Log out" on the onboarding does the same through the same
function (`logOutHere` in `app/deviceMemory.ts`): an account whose plan is gone may have logged before. A logbook
that cannot be opened does not stop either logout. Before all of that, while the token is still good, a browser with
a push subscription removes the device on the server (`POST /devices/remove`) and ends the subscription, so that
nobody gets the notifications of who was here before, and the account is no longer remembered as its owner; a failure
there never stops the logout (the subscription ends also without a connection), and a browser without a
subscription asks nothing about devices. A subscription remembered as somebody else's is not touched, and neither is
one whose removal was not sent because the token is somebody else's by now (`WrongAccountError`). The device id stays
(see "Notifications in this browser").

**Changed after the audits of 2026-12-09** (`app/copilot-findings.test.tsx`).

- The onboarding saves the plan (`PUT /me/plan`) through the API bound to its account (`services.apiFor(me.id)`),
  so a plan never goes out with the token of somebody who logged in in another tab meanwhile. The account gate's
  `GET /me` stays unbound on purpose: it asks whose the session is. The screens before signing in (login, register,
  password, confirmation) have no account to bind to.
- "Log out" on the onboarding empties the logbook too (above).
- Every `<ul>` and `<ol>` says `role="list"`: Safari with VoiceOver drops a list (and its number of entries) when its
  markers are styled away, and every list of the app is styled.
- An address with a slash at its end (`/feed/`) marks the same entry of the main menu as without it.

**Changed after the audits of 2026-12-02.**

1. *Another account in the same browser* (NFR-03). All tabs share the refresh cookie, so after somebody else logs in
   in another tab, this tab's next access token is theirs. `Session.userId()` says whose the token is (the JWT's
   `sub`, decoded without a check; `null` when it cannot be read, which changes nothing) and `onUserChange` tells
   when that changes. The account gate then loads `GET /me` again and builds the whole signed-in area anew for that
   account (keyed by its id: its logbook, its last product). Every request of an account's dashboard, days, check-in,
   logbook and screens (and its plan, since 2026-12-09) goes through an API bound to that account (`services.apiFor(userId)`), which refuses to send with
   another user's token, also after a renewal in the middle of a sync: the logs stay in that account's outbox and go
   out when it is signed in again.
2. *A browser that keeps no data* (IndexedDB cannot be opened, e.g. some private windows). A log says "This browser
   does not let the app keep your logs. Is it in private mode?" in an alert and is not counted. The dashboard asks
   for the logbook at each use instead of keeping a rejected one. An error of the logbook does not stop a logout
   (nothing waits in a logbook that cannot be opened).
3. *Check-in answers.* `day_in_future` and `day_before_start` say "This day cannot be checked in."; `plan_required`
   leads to the onboarding; an earlier day that answers `day_finalized` leaves "Still open".
4. *Refused logs* with a reason this version does not know are said with the general words (`rejection.unknown`).
5. *Accessibility* (NFR-09). The count ("3 of 5") is one polite, atomic live region inside "Today's count", the same
   element across changes. Escape closes the product list and gives the focus back to "Something else"; after a
   product is chosen and after "Undo" the big "+1" button has the focus. The question before logging out is a modal
   for the keyboard: Tab and Shift+Tab stay inside, Escape closes it from anywhere in it, and the focus goes back
   to "Log out". The log buttons are disabled while a logout is under way.
6. *Slice 1.* On the reset page and on the confirmation page a 422 on the field `token` and a 400
   `malformed_json`/`bad_request` are handled like `invalid_token` (`isDeadLink` in `problems.ts`): the link does
   not work, with the way to a new one and no form to try again. After "new password set" and after "link sent" the
   focus is on the heading (`Page`'s `view`). The alert for a link without a token, the shell's "cannot start" and
   the account gate's alert do not take the focus. On the login and the confirmation page a submit stopped by a
   field check clears the alert of the try before.
7. *The friends and duels screens* (the audit of slices 3a and 3b, `app/friends.audit.test.tsx` and
   `app/duels.test.tsx`).
   - *An invite link that could not be sent* (FR-FRND-01; no connection, a 5xx, too many requests, the account
     guard, and also a definite refusal such as `invite_not_found`) keeps its code: the address no longer has it and
     a reload cannot bring it back, so the screen puts it into the field "Invite code of a friend", where "Send the
     request" sends it again; after a success the field is empty. The friends screen holds what is in the field.
   - *A code* loses every space and dash in it (also the typographic dashes), not only at its ends, and is put in
     capitals: in the field and in the hash of a link (`normalizeCode` in `app/invite.ts`).
   - *A held invite code is dropped* when the user of the session changes from somebody to nobody (a log out) or to
     somebody else, so that it is never sent for another account (`InviteLinkGate`, through `onUserChange`). Once
     the friends screen took it, it goes with that screen, which the account gate builds anew for another account.
   - *One request at a time, for the whole screen* (NFR-09). The friends screen and the duels screen each have one
     lane: while an action is on its way (with the load of the lists it asks for, which is awaited in the lane),
     every other action button of the screen is disabled, also the buttons that open a question (a question
     answered while something else runs would close and do nothing) and "Try again". Friends: accept, decline,
     take back, remove, block, unblock, a new code, sending a code. Duels: accept, decline, take back, challenge.
     "Show the days" is a read and not part of the lane. So a load started by one action cannot be thrown away by
     the next one. In `useFriends`/`useDuels` a change made while a load is on its way still keeps that load's
     lists from being shown, but the load is no longer counted as never answered: when it succeeds, the alert
     "could not load" goes away.
   - *Focus* (NFR-09). A button that is disabled while busy cannot take the focus, so it gets it after the
     re-render that enables it again (`useFocusWhenFree` in `app/hooks.ts`): "Get a new code" after the new code
     came, "Show the days" after the days loaded, "Challenge" after a challenge. A refusal leaves the focus on its
     alert.
   - *The modal question* (`ui/Question.tsx`, also the logout question). It is rendered at the end of
     `document.body` (a portal); while it is open every other child of the body (the app's root) is `inert`, and
     that is undone when it closes, also when it goes away with the screen. The document listens to the keyboard
     while it is open: Escape gives the safe answer and Tab stays inside wherever the focus is, also after a click
     beside it. After the safe answer or Escape the question itself gives the focus back to the button that asked
     (`returnTo`), once the page is not inert any more.
   - *The days of a duel*: the day number is a row header (`<th scope="row">`).
   - *Words.* What is written on a button is part of its accessible name: German "Tage zeigen" is named "Tage
     zeigen: Duell mit <name>" (the other verb-only buttons of both screens, in both languages, already contained
     their words). Removing a friend says "<name> gets no message about it." ("<name> bekommt darüber keine
     Nachricht."), not "is not told", because the friend can see a running duel end; the block question is as it
     was. The duels screen has words for `plan_required` ("Set up your plan first: a duel needs it.").

**Known limits** (accepted after the audits; not built):

- After a restart with logs that were not sent and a sync that fails, the count does not include them; the line
  "N logs waiting to be sent" shows them.
- A tab left open over midnight shows the day before until it comes to the front again or a log is sent.
- A dashboard answer and a sync answer that cross can show one too many for a moment, until the next answer.
- "Undo" has no time limit. An undo of a log whose day became final meanwhile is refused by the server and said as
  "A log was not counted".
- Two tabs of one account can show a count that is short until the next reload (each tab adds only its own logs
  on top of the server's day).
- An invite link with anything between `/invite` and `#` (such as `/invite/#<code>`) is not recognised: the app
  shows "not found" and the code stays in the address.
- An open table of the days of a duel is not loaded again when the duels are.
- A stale answer to "Show the days" (`duel_not_found`) loads the duels again only when no change of the screen is on
  its way.
- Only a logout started in this tab (on the dashboard or the onboarding), or deleting the account in this tab,
  forgets the account's keys in `localStorage` (the product logged last, the badges shown) and empties its logbook. A session that ends by itself
  (a refused renewal) or a logout in another tab leaves them on the device until the next logout of that account
  in this browser. Cleaning up there would need a change to the session module (`core/session`), which is not made.

**First run against the real server (3 December 2026).** The web client was used against the real API for the first
time. Fixed after it: a past league that is not final was called "still running"; a running duel did not say when it
starts; the progress screen did not say when a badge comes; `index.html` had no icon link, so browsers asked for
`/favicon.ico`. Found and left as they are:

- The XP of the week count final days only, so they can show 0 while the dashboard already shows provisional XP.
- The friends screen does not load again by itself when a friend request arrives.
- Logging out is offered on the dashboard only (and in the onboarding), not on the other screens.
- The local development stack answers the consent versions the client is built for (`draft-2`, in
  `docker-compose.yml`; changed on 2026-12-09). A new version of the texts needs both places changed.

**Not built yet** (slice 2): back-dating a log, a list of today's logs to delete older ones (only the last log of
the visit can be undone), `lastSessionBefore` in the onboarding, and changing the plan.

Confirming the address answers with a session, like a login. The core's `Session` has a method for it
(`verifyEmail`), which adopts the answer the way `logIn` does. A refresh after the confirmation would not
do: a logout still owed to the server would end the new session.

**Where things live** (`web/src/`):

| Folder | What |
|---|---|
| `app/` | The shell (`AppShell.tsx`), the account gate (`AccountGate.tsx`), the main menu (`MainLayout.tsx`), the invite code and the held invite link (`invite.ts`), the state of the friends screen (`useFriends.ts`), of the duels screen (`useDuels.ts`) and of the feed screen (`useFeed.ts`) and of the progress screen (`useProgress.ts`) and of the settings screen (`useSettings.ts`), a region's own load (`useLoaded.ts`), the badges and milestones this version knows (`achievements.ts`), the badges shown on this device (`shownBadges.ts`), what is forgotten of an account at logout (`deviceMemory.ts`), the services (with a logbook per user), the consent versions (`consents.ts`), the words for errors (`problems.ts`), the checks of the plan (`plan.ts`), the state of the dashboard (`useToday.ts`), dates and products, small hooks (one request at a time, the token of a link) |
| `screens/` | One file per screen; the parts of the dashboard in `screens/dashboard/`, of the friends screen in `screens/friends/`, of the duels screen in `screens/duels/`, of the feed screen in `screens/feed/`, of the progress screen in `screens/progress/`, of the settings screen in `screens/settings/` |
| `ui/` | Small shared pieces: page frame, text field, checkbox, radios and select, button, alert and status notices, the modal question, the Dex placeholder; `tokens.css` (the tokens of `BRAND.md`, light and dark) and `ui.css` |
| `i18n/` | The words in German and English (`de.ts`, `en.ts`), with the same keys (the compiler checks), i18next |

**Rules for every screen.**

- **Words from the app, never from the server.** Errors are turned into words in one place
  (`app/problems.ts`): by status, `type` and the `code` of each field, never by `title`, `message` or
  `detail`. A field error is shown at its field. A wait (`rate_limited`) is said in whole minutes, rounded
  up from `Retry-After`.
- **Mail links** (NFR-05; the contract's note "Mail links"). The shell (`LinkTokenGate` in `AppShell.tsx`)
  reads `token` from the address and replaces the address without it (a history replace, not a push) before
  it renders anything that could send a request, and whether or not the start of the session then succeeds.
  It keeps the token in memory for the page it came with, so a second try after a wrong password sends it
  again. `index.html` sets `<meta name="referrer" content="no-referrer">`, so no request of the app names the
  page it came from. What this protects: the token is not in the history (the back button does not bring it
  back), not in the address bar for a screenshot or for what the browser offers to complete, and not in a
  referrer. What it does not: the request that loaded the page reached the server with the token in its URL
  (the web server's access log can hold it), and a reload of the cleaned page has no token any more, so the
  user has to open the link from the mail again.
- **Mails** (the contract's notes "Mails take a minute or two" and "Mail limits"). A 202 means a mail is
  queued, never that it was sent: the screens say "… is on its way. It can take a minute or two." The answer
  never says whether an address has an account, so neither do the words. Sending again is never the first
  thing offered about an empty inbox: it is behind "Nothing arrived?", which first says to look in the spam
  folder and what a new link costs (every new link makes the earlier one stop working, and only a few mails
  go out per hour). On "Reset your password" that leads back to the form with the address kept, and also
  offers the confirmation link (a registration that is not confirmed yet gets no reset mail).
- **Login limits** (the contract's note "Login limits"). A 429 with a wait of up to 15 minutes means this
  device tried too often: the message says how long to wait, nothing else. A longer wait comes from the limit
  per address over all devices, which locks the owner out too: then the message offers "Set a new password"
  (a reset clears that count).
- **No request to another origin.** No fonts, scripts or images from elsewhere (GDPR). The font is a
  rounded system stack (`ui-rounded`, "SF Pro Rounded", "Nunito" if installed, `system-ui`, …).
- **One request at a time.** While a request is on its way its button is disabled; a second click sends
  nothing. On the friends and the duels screen this holds for the whole screen: one lane, every other action
  disabled meanwhile. Passwords are sent exactly as typed.
- **Accessibility** (NFR-09). One `h1` per screen. The document title is "<heading> · Smoke Detector". The
  `h1` takes the focus when the screen opens, also after a change of the route, unless something in the
  screen took it already. Every field has a label; its hint and its error are tied to it with
  `aria-describedby`, and an error sets `aria-invalid`. Errors are `role="alert"`. A problem that belongs
  to no field moves the focus to its alert (the button that sent the request was disabled meanwhile and lost
  the focus); a problem of a field moves it to the first invalid field. An alert about something that failed
  to load, not about something the user did, leaves the focus at the heading. A neutral notice that appears
  after something the user did is a live region that is in the page from the start, empty, and is filled
  later (`LiveStatus`): several screen readers miss a `role="status"` that arrives already filled. Fields
  carry `autocomplete` and `required`. Forms have `noValidate`, so the browser's own messages do not hide
  the app's. Focus rings are visible. Buttons, links of the navigation and fields are at least 44 px high
  (48 px used). A checkbox itself is 24 px; its label belongs to it, so the whole row of at least 44 px
  ticks it. Animations stop under `prefers-reduced-motion`. The layout is one phone-width column.
- **Colours** (BRAND.md; WCAG 1.4.3 and 1.4.11, checked by `ui/tokens.test.ts` from `tokens.css` in both
  modes). Every colour is a token in `tokens.css`; `ui.css` has none of its own. Text has at least 4.5:1
  against its background. The edge of a field (`--line`), the focus ring (`--focus`) and the mark of a field
  with a problem (`--problem`) have at least 3:1 against `--surface` and `--cloud`. Where a brand colour is
  too weak for that, the token keeps its hue and only its lightness moves, as little as reaches the number:

  | Token | Light | Dark | From |
  |---|---|---|---|
  | `--line` | `#82929d` (3.2:1 / 3.1:1) | `#606f78` (3.1:1 / 3.4:1) | `--neutral-over`, a little darker in both modes (it was `#c9d6d2` and `#2c4149`, 1.4:1 to 1.7:1) |
  | `--focus` | `#1c97dc` (3.2:1 / 3.1:1) | `--sky` as it is (8.2:1 / 9.2:1) | `--sky`, darker in light mode (`#3ba9e6` is 2.5:1) |
  | `--problem` | `#64747f` (4.8:1 / 4.6:1) | `--neutral-over` as it is (4.47:1 / 5.0:1) | `--neutral-over`, darker in light mode, so it stands out from `--line` |

  (Ratios against `--surface` / `--cloud`.) White text on `--air` is only 3.3:1, so in light mode filled
  buttons and links use `--air-deep` (5.3:1 and 5.1:1).
- **Never red** (BRAND.md). A problem is drawn in `--problem`, a neutral grey, with a dashed edge and words
  under the field.

**The registration and the consent texts** (FR-ACC-02, LEG-03). The page asks `GET /legal/consents` first.
When the versions in force differ from the ones of this build (`CONSENT_TEXT_VERSIONS` in
`app/consents.ts`), or the registration answers `outdated_version`, the page offers "Load the page again"
instead of the form. None of the three boxes is ticked for the user. Each consent is sent with the version
of its text. The registration also sends the language of the app as `locale` and the browser's time zone.

**Open points.**

- **The consent texts are drafts** (version `draft-2` for all three; `draft-2` made the Art. 9 text name
  everything friends see per FR-FRND-03: XP, and health milestones as far as the user's own setting allows).
  They were written for the build and must be reviewed by the owner and a lawyer before any release. The
  privacy policy cannot be linked until the legal pages exist (step 11); until then the page says that it
  will be linked there. A change of wording needs a new version in `app/consents.ts`, in both languages, and
  on the server (`consents` in the server's settings): until the server has `draft-2` in force, the
  registration offers "Load the page again" instead of the form. `app/consents.test.ts` holds a fingerprint
  of each text, so a wording cannot change without its version.
- **No Content Security Policy yet.** There is no `.htaccess` for the web app yet; a CSP (and a
  `Referrer-Policy: no-referrer` header next to the meta element) belongs there.
- **The avatar** is a fixed preset (`avatar-01`) at registration; the settings screen lets the user choose another
  of the 12 presets, which have no artwork yet (they are offered by number).
- **Nunito is not self-hosted.** `BRAND.md` names Nunito from Google Fonts; loading it from there is a
  request to another origin. Self-hosting the font files is open; until then the system's rounded font is
  used.
- **No artwork for Dex.** `ui/DexPlaceholder.tsx` stands in for the mascot until the artwork and its moods
  exist.

### 6.3 Web client: opening offline and installing

Slice 5b of step 8 (FR-LOG-02, NFR-03). The outbox (§6.1) lets the app log without a connection; a service
worker lets the page itself open without one, and a web app manifest makes the app installable. The worker is
written by hand (no Workbox) and stays small. Plain TypeScript in `web/src/pwa/`:

| Module | What it does |
|---|---|
| `strategy.ts` | Which requests the worker answers: `routeOf(request, scope, files)` is `shell` (a page), `file` (a file of this version), `earlier` (a built file below `assets/` this version does not have, asked for by a page of an earlier version) or `network` (left to the browser). The cache of a version is `cacheNameOf(version)` |
| `worker.ts` | `install`, `activate` and `answer`, with the scope, the version, the list of files, `fetch`, the caches and the worker's memory (`newMemory()`: what it remembers between requests while it runs) passed in (`WorkerWorld`), so they are tested under Vitest |
| `push.ts` | What the worker does with a push: `notificationOf(text)` (the notification for the message's text) and `targetOf(data, scope)` (the address a tap opens); see "Notifications" below |
| `sw/sw.ts` | The glue: the browser's `install`, `activate` and `fetch` events call `worker.ts` with the real caches and `fetch`, and one memory made when the script starts; `push` and `notificationclick` call `push.ts` ("Notifications" below). Anything thrown or rejected while answering, and anything left unanswered, falls back to the browser's own `fetch(event.request)`; keeping a page or filling the cache again is handed to `event.waitUntil` and does not hold back the answer. The worker's own fetches use `cache: 'no-cache'` and the browser's default credentials (same-origin, so a staging host behind HTTP basic auth answers them). A failed install writes one `console.warn` with the error's message. It has its own `tsconfig.json` (the types of a worker, not of a page); `npm run typecheck` checks both |
| `build.ts`, `plugin.ts` | A Vite plugin (build only) bundles `sw/sw.ts` into one classic script and writes `sw.js` at the root of `dist/`, with the list of the build's files in front of it (`precacheOf`: everything except source maps, `sw.js` and names beginning with a dot such as `.htaccess`) and the version (`versionOf`: a hash of the worker's code and of every file's name and bytes, as written to `dist/`). The same build gives a byte-identical `sw.js`. The plugin fails the build if `dist/assets/` has more than one `.js` file (see "How a version replaces another") |
| `register.ts` | Registers `sw.js` from `main.tsx`: only in a production build, only when the browser has service workers, after the page has loaded, with `updateViaCache: 'none'`. When the app comes back to the front it asks the browser to look for a new `sw.js` (`registration.update()`), at most once an hour after the last check that succeeded (a failed check does not count; a clock that went backwards means "ask now"). Failures are silent (the app works as before, only not offline). The dev server and the tests have no worker |

**Notifications** (FR-NOTIF-01, FR-NOTIF-02; §4.15, §6.2 "Notifications in this browser"). A push carries a small
JSON text: `title` and `body` (written by the server in the user's language), `type`, and at most the ids of a friend
or a duel. The worker's `push` event always shows a notification (`event.waitUntil(registration.showNotification(…))`),
also for a message that cannot be read: the subscription promised the browser that (`userVisibleOnly`), and a browser
takes the permission away from a site whose pushes show nothing. When the browser refuses to show it, the worker tries
once more with only the app's name and icon. It shows the title and the body (a message without a
title: "Smoke Detector" and no body), the app's icon (`icons/icon-192.png` of the manifest), and the type as the tag,
so that a second message of one type replaces the first. The type decides only where a tap leads: the dashboard
(`check_in_reminder`, `streak_at_risk`, `nudge`, and any type this version does not know, also one named like a part
of every object such as `constructor`: the table is a `Map`), `duels`, `leagues`
(`league_overtaken`), `feed` (`reaction`) or `progress` (`badge_earned`). Nothing of the ids is shown or kept with the
notification. `notificationclick` closes it and brings a window of the app to the front (focused first, then navigated
to the screen when the worker controls it), or opens one; the address is always inside the worker's scope, from a fixed
list of paths, so a notification can never lead to another site.

**What is kept.** Only the files of the build: everything Vite writes to `dist/` except source maps, `sw.js` and
names beginning with a dot (today `index.html`, `assets/`, the manifest and the icons), in one cache per version
(`smoke-detector-app-<version>`). The cache of the version before is kept for one generation (see "How a
version replaces another"). The cache is a favour, never a condition: a cache that cannot be
read counts as empty, and one that cannot be written (the storage is full) changes nothing for the answer.

- Installing fetches every file of the list and checks every answer: a failure status, a redirect, an HTML
  answer where a script, a style sheet, the manifest or an image belongs (a server that answers a missing file
  with the app's page), or an `index.html` that is not **this build's page** fails the install. This build's
  page is a positive check: an HTML success, not redirected, that names at least one script of this version's
  list and no built file (below `assets/`) that is not in it. Everything is checked before anything is kept,
  and `index.html` is kept last; if keeping fails half way, the version's cache is removed again. A failed
  install leaves the running version in charge; the browser tries again at its next update check.
- A file of the app is answered from the cache, and from the network if the cache lost it or cannot be read.
- A built file below `assets/` that this version does not have (`earlier`: not a navigation, no query) is
  answered from the kept caches of earlier versions of this app; if none has it, the browser asks the network.
  Built files carry a hash of their content in their name, so a file kept under that name is that file,
  whichever version kept it. A page is never answered from an earlier version's cache.
- A page (a navigation) is answered with the app's `index.html`, never with its own address. With a connection:
  this build's page from the network is shown and replaces the kept one, but only when every other file of the
  version is kept too: a kept page does not prove that its files are (the browser may lose single files). The
  worker looks for each file of the list in the cache; a file that cannot be read counts as missing. If any is
  missing (the browser threw the cache away, it was never filled, or it lost single files), the missing files
  are fetched and kept again, with the page last; if that fails, the new page is not kept. A cache that was
  being filled from nothing is removed again when keeping fails half way; a cache that only lacked some files
  keeps the files it holds and its kept page (they are this version's and work offline), plus any missing file
  that was kept before the failure. (Changed after the audit of 2026-12-09: a failed try to add one lost file
  threw the whole cache away.) The page is answered from
  the network meanwhile. There is one such fill at a time, shared by every page that asks meanwhile, and after
  a fill that failed the worker does not try again until it is started anew (the browser stops an idle worker),
  so a bad deploy or a full device does not fetch the app at every navigation. (Changed after the audit of
  2026-12-09: before, a kept page was taken for a whole cache.) **A page is never kept without its files.** The page of another build (it names built files
  this version does not have) gives the kept page, whose files are all on the device. A server error gives the
  kept page. Any other success (a maintenance page, a hotel portal) is shown as without a worker and never kept.
  Without a connection the kept page is shown.
- A navigation to an address whose last segment has a file ending and is not a file of the app (`sw.js`,
  `robots.txt`) goes to the network: it is a file of the server, not a page of the app. A dot in a folder name
  does not count.
- Without a connection and with nothing kept, a page fails as it would without a worker.

What the device has is not always a whole app: when the browser evicts the cache, or storage is full, the
device may hold some files of a version, or none. It never holds a page without the files that page names.

**What is never kept or answered.** Anything of the API (every request below `api/` of the scope, also a
navigation to it): personal data stays between the browser and the server. Requests other than `GET`. Other
sites. The address of a page: a mail link carries a token in it, so it is never a cache key and is never sent
anywhere it would not go without a worker (the network is asked for `index.html` instead). `sw.js` itself.

**Below a folder.** The worker takes its scope from the registration, and every file is named relative to
it; the registration uses Vite's `base` (`import.meta.env.BASE_URL`). The manifest's `start_url` and `scope`
are `.`.

**How a version replaces another.** Any change to a file of the build or to the worker's code gives another
version and a `sw.js` that differs. The browser installs it into a cache of its own. As soon as the install is
complete the new version takes over (`skipWaiting()`, then `clients.claim()`): the next navigation of every
open page is answered by it. Taking over at once (instead of waiting until no page of the app is open) is a
decision: a waiting version cannot repair a running one that is broken, and an installed app is rarely closed
completely.

A page that is already open, or is still loading, keeps running the version it loaded until its next
navigation or reload; nothing reloads it. Such a page may still ask for a built file of its version after the
server has moved on. So activating **keeps the version before for one generation**: it removes the caches of
this app except its own and the one made last before it (the browser lists caches in the order they were made),
and leaves caches of anybody else alone. A cache of this app made after its own (a newer version installing
right now) is left alone too. A built file of the version before is answered from the kept cache (`earlier`).

The plugin fails the build if `dist/assets/` ever has more than one `.js` file. What this guard guarantees: a
running page has all of its code and never needs code of its version from the server or a cache again. What
it does not: a second style sheet, an image or a font from `assets/` loaded later is served from the kept
earlier cache, which holds only one generation back and only while the browser has not thrown it away (after
two deploys during one open page, or an evicted cache, it gets the server's 404). A changed file in `public/`
without a hash in its name (an icon, the manifest) is answered with the new version's file. Whoever adds a
script loaded later (a dynamic `import()`, a split chunk) must change this rule first.

**How a device gets out of a bad state.**

- *Storage full:* keeping fails, answering does not; pages and files come from the network. An install that
  cannot keep its files fails and the running version stays. A cache that only lacked some files and cannot
  take them keeps what it has.
- *Cache thrown away by the browser, or single files lost:* files come from the network; the next page with a
  connection fetches and keeps the missing files again.
- *A broken deploy* (missing files, a page answered where a file should be, a maintenance page): the new
  version's install fails, the running version stays and keeps showing its own page. Once the deploy is
  repaired, the next update check (a navigation, or the app coming back to the front, at most once an hour)
  installs the repaired version, which takes over at once.
- *A broken worker:* anything thrown while answering falls back to the browser's own `fetch`. A fixed `sw.js`
  is fetched past the HTTP cache (`updateViaCache: 'none'`) and takes over as soon as it is installed. As a
  last resort, a `sw.js` that only unregisters itself can be deployed.
- *A broken version* (one that installs but does not work): an open page stays broken until the next version
  is installed and the page is opened once more (a navigation or a reload). Nothing reloads a page by itself.

**Known limits.**

- An install that fails for everybody (a deploy that breaks installing) is silent apart from one
  `console.warn` in the browser's tools with the error's message; the running version stays in charge and
  nothing tells the user or the server.
- The glue (`sw/sw.ts`) and the registration (`register.ts`) have no automated test; they were checked by
  hand in headless Chromium (install, a second build taking over an open page, a page of the first build
  fetching its script after the server no longer has it, opening with the server stopped).

**Installing.** `web/public/manifest.webmanifest` (name "Smoke Detector", short name "Smoke Detect",
`display: standalone`, the brand's `--air` as the theme colour, `--cloud` as background) and two icons,
192 and 512 pixels. The icons are **placeholders** (a light circle on the brand's green) until the artwork of
Dex exists (`BRAND.md`, "App icon"). `index.html` links the manifest and names two theme colours, `--air` of
light and of dark mode, one per colour scheme.

**For deployment** (settings of the web server, not part of this change):

- A missing file must be answered with **404**, never with the app's page (no "fallback to `index.html`" for
  addresses with a file ending). A page where a file belongs makes every install fail.
- `index.html` must not be redirected (for example to `/`): a redirected answer is never kept.
- `sw.js` and `index.html` must not be cached for long by the server or a proxy (`Cache-Control: no-cache` for
  both). The files in `assets/` can be cached for a long time; their names change with their content. The
  registration already asks the browser not to use its HTTP cache for `sw.js`.

**Not built yet.**

- A hint "an update is available", or an automatic reload, to take a new version at once (today an open page
  gets the new version at its next navigation or reload).
- Artwork for the icons (see above), and an `apple-touch-icon`.

### 6.5 iOS client: the core and the first screens (step 9)

**The core: built; checked on Linux and on a Mac.** The core of the iOS app without screens is a Swift package,
`ios/SmokeDetectorCore`: Swift and Foundation only, no dependencies, iOS 17 and macOS 14, Swift 6 language mode
with strict concurrency (no warnings). It has the same parts as the web core (§6.1): `Session`, `API` (bound to one
account with `api(for:)`), `APIProblem` / `NetworkError`, `Logbook` and `AutoSync`. Its tests (100 ported one by
one from the web core's tests or new for a device, 50 written after two audits, and those of a second audit of the
built code and of the logbook's file store) pass, and were not changed to make them pass. `ios/README.md` has the commands, the table of ported tests and the concurrency decisions.

How it differs from the web core:

- **The refresh token is no cookie.** The app asks for `refreshIn: body` (contract), keeps the token behind a
  `TokenStore` protocol (the Keychain, in the app) and sends it in the body of refresh and logout. Every refresh
  stores the new token in place of the old one. The access token stays in memory only.
- **When the token leaves the store.** On a delivered logout (only a `204` counts as delivered; a logout the server
  refused with its own problem document for 400 or 422 is given up, because it will never take it), on `end()`, and
  when the server refuses a renewal as the contract says: `401 invalid_refresh_token`, or `422 validation_failed`,
  each with the server's problem document. Any other answer to a refresh (5xx, a 400, `401 unauthorized`, the page of
  a proxy) keeps the token and the session and is thrown as `APIProblem`. A logout that could not be delivered keeps
  the token until the next start delivers the logout; until then nothing renews the session with it. The logout is
  noted as owed before it is sent (the web: after the answer), so an app ended while it is in the air still delivers
  it. An owed logout is read together with its token in one step, so it is delivered with the token it was owed for,
  never with the token of a login that came in between, and it leaves such a login alone.
- **A refresh whose connection failed is asked again.** When the transport threw (`NetworkError.kind ==
  .connectionFailed`), the refresh is sent again at once with the same token, while less than 8 seconds have passed
  since its first try (an injected clock), at most three tries, inside the one refresh that all callers share. The
  server answers a repeated refresh of the token it has just replaced with the same new token (10 seconds of grace),
  so an answer lost on the way does not cost the login. A try that ran out of its time limit (`.timedOut`) is not sent
  again, because it may have reached the server, and any answer is final; a logout, `end()` or login in between ends
  the tries. Each try keeps the normal time limit of 30 seconds. A first version gave each try a short time limit of
  its own; that was wrong, because it abandons slow answers after the server has already rotated the token, which is
  exactly how a login gets lost on a slow network, so it was removed.
- **What a refresh that ran out of time leaves** (the owner's issue #61). Such a try is not sent again, because the
  server may already have rotated the token. If it did, the new token never arrived, and the server accepts the old
  one only for ten seconds after the rotation. So the next refresh, normally minutes later, sends a token the server
  has replaced: it answers `401 invalid_refresh_token`, the token is removed, and the user must log in again. A slow
  network at the moment of a refresh can therefore cost the login; it cannot sign anybody in wrongly. Whether the
  server's grace should be longer, or a timed-out refresh asked again within it, is open in #61.
- **A Keychain that refuses or is slow.** A rotated token the store cannot write is kept in memory for this run: the
  refresh succeeds, the next refresh writes it again before sending it, and a logout carries it. A store that cannot
  be read is "cannot tell", never "signed out": `restore()` and `refresh()` throw its error and the status stays.
  `logOut()` and `end()` never throw. Reading the session (`status`, `accessToken`, `userId`, `generation`) never waits
  for the store: one lock guards the state in memory and is never held while the Keychain or `UserDefaults` is
  called; a second lock orders the store's calls (a step checks `generation`, writes, commits, checks again).
- **Late answers are dropped.** A login or verify-email answer that arrives after `logOut()`, `end()` or a login
  started later throws `CancellationError` and leaves the Keychain and the note of an owed logout as they were: when
  its token was already written (a newer login started while the Keychain was writing it), the token before it is put
  back, so the next start never signs in as a login that was called off.
- **A login over an owed logout** clears the note before the session counts as signed in, so an app ended in between
  does not log the new session out at its next start. It does not deliver the old logout: the old token is replaced
  in the Keychain, and its session on the server runs out by itself (60 days after its last use).
- **A listener that unsubscribed** is not called, also not for a change queued before.
- **The session answer is checked against the contract** (`tokenType` `Bearer`, `expiresIn` at least 1, both tokens
  not empty); anything else is `unexpected_response` and stores nothing.
- **Listeners hear changes in the order they happened**, also when two happen at once on two threads (a queue that
  whoever finds idle delivers).
- **Nothing prints a secret** (NFR-06): requests, responses, endpoints, the session, the session answer and the auth
  bodies print no token and no password, the login request no e-mail address, also through `Mirror`, `dump` and the
  debugger.
- **https only** (NFR-05): a `Session` or an `API` made with a base URL that is not https (plain http only to
  `localhost` and `127.0.0.1`) sends nothing, and every call that would send throws `InsecureBaseURL`.
  `URLSessionTransport` follows no redirect (a delegate of the session refuses it): a 3xx is the answer, so a refresh
  token is never sent on to another host.
- **Storage and network are behind protocols:** `LogbookStore` (a JSON file per user in the app; an in-memory store
  for the tests) and `HTTPTransport` (`URLSession` in the app; a fake server in the tests). The note "a logout is
  owed" is a `DeviceFlags` flag (`UserDefaults`).
- **The logbook:** a sync asked after `clear()` runs itself instead of joining the run from before it; an answer of a
  newer server does not block the outbox (an item with an unknown `status` stays pending, a day with an unknown
  `status` is left out). An `AutoSync` that is let go without `stop()` stops listening.
- **The logbook's file store** (`FileLogbookStore`, in the package and tested on Linux against the same store
  contract as the in-memory store): one JSON file per user with a `version`, written whole and atomically; a failed
  write changes nothing; the sequence never goes back; a file of an older build still opens; an unreadable file is
  moved aside as `.corrupt`, kept, reported once, and the logbook starts empty. File protection
  `completeUntilFirstUserAuthentication` (not `complete`), so that a background sync can read it while the phone is
  locked; the directory is excluded from backups.
- **Logs of an account whose session ended elsewhere** (a refused renewal: the password was changed, the account
  signed out everywhere) stay in that account's logbook on the device. They are never sent with another account's
  token; they go out when that account signs in here again, and are deleted when it logs out here.
- **No tabs:** nothing across tabs. One logbook per user per process, so the foreground and a background refresh
  (`BGAppRefreshTask`) take turns. Log ids are UUIDv7.
- The calls are typed by hand (`Endpoint`) for now, not generated with `swift-openapi-generator` (§6): the core is
  meant to have no dependencies.
- **Shared state behind locks, not actors**, because `Session.status`, `Session.end()` and
  `Services.logbook(for:)` answer synchronously. A request that hangs is given up after its time limit without
  waiting for the transport (a task of its own, raced against a timer).

**The screens (second part of step 9), slice 1: the models are built.** Everything a screen does lives in the
package, in a second library `SmokeDetectorScreens` (Swift, Foundation and `Observation`; builds and is tested on
Linux): one `@MainActor @Observable` screen model per screen, with its state as plain values, its actions, the checks
of its form, the mapping of errors to words (the rules of §6.2 "Rules for every screen"), and where the app goes next
as a `Route` value (the web's addresses). `AppModel` is the shell and the account gate: it restores the session,
loads the account, chooses the route (loading, cannot start, offline start, login, registration, forgot password,
onboarding, home), follows the session (a session that ends leads to the login and the device forgets the account
last signed in), applies the guards, logs out (empties the account's logbook, forgets what the device keeps for it,
ends the session) and sends the logs made without a connection when the home screen of their account opens. The
other models: `LoginModel`, `RegisterModel`, `ForgotPasswordModel`, `OnboardingModel`, `OfflineStartModel`. The words
are keys of one string catalog (`ios/App/Resources/Localizable.xcstrings`, English and German) with their arguments,
never built sentences; the keys and words are the web's wherever the web has the same sentence, and a test compares
them. All 87 tests of slice 1 (ported from the web's) pass; three were corrected by their authors to answer a session
the server ended with the contract's `401 invalid_refresh_token`. Where the app differs from the web screens: the mail
links open the web page (the app handles no link in this step); outdated consent texts ask for an update of the app
instead of a reload (LEG-03); the onboarding shows the health disclaimer of LEG-04, which the web's onboarding lacks;
the account gate sends the logs made without a connection when it opens the home screen (and the dashboard does too:
the logbook makes the two one run).

**The app side (slice 1): built.** `ios/App/Sources` holds the SwiftUI views (thin: a root view that switches
on `Route`, one view per screen model, the words of a `Phrase` looked up in the app's language), the Keychain
`TokenStore` (after first unlock, this device only), the `UserDefaults` notes, the connection watch (`NWPathMonitor`
→ the offline start tries again) and the logbook store. **The logbook is a JSON file per user, not SwiftData**
(decided in this step): written whole and atomically by an actor after every change, so each call is one step, a
failed write changes nothing, and `seq` is never given twice; the outbox of one user is small. On the first launch
after an install (a marker in `UserDefaults` is missing) the app's Keychain item is removed before anything reads it,
because the Keychain outlives a reinstall and `UserDefaults` (with the note "a logout is owed") does not; when it
cannot be removed, the logout is noted as owed instead. It runs in the root view's task, right before
`AppModel.start()`: in `App.init()`, where it was first, iOS does not say yet that the protected data is available, so
it never did anything (found on the first build on a Mac). Never before the first unlock: iOS may launch the app then,
when `UserDefaults` can read as empty and the Keychain answers `errSecInteractionNotAllowed`; the marker does nothing
while the protected data is unavailable and takes that answer as "cannot tell", so it never wipes or logs out a valid
session. It is also written when somebody signs in (`Session.onLogin`): otherwise the first start after such an early
launch would take the token of that login for a leftover.

**The screens, slice 2 (the dashboard): built.** `DashboardModel` follows §6.2 "The
dashboard: counting", "The check-in", "Nudges on the dashboard", "The progress" and "Logging out with logs waiting";
its 74 tests are the web's (69, ported or adapted) and 5 of the app's own (`ios/README.md`, "Slice 2"). Where it differs
from the web: the app's events (`AppEvent`: connection back, app in front) stand for `online` and `visibilitychange`;
on `significantTimeChangeNotification` (the device's midnight, another zone) the dashboard asks for the server's day
again, so a dashboard left open over midnight does not show the day before (the web's known limit), while "today",
"yesterday" and the earlier days still come only from the server's date string; the product logged last is kept per
account behind `LastProductStore` and forgotten at logout; the account gate keeps sending the logs of the offline
start when it opens the home screen, and the dashboard sends them too (the logbook makes it one run). Two sentences are
the app's own: `dashboard.notKept` (the device could not keep a log; the web speaks of a browser in private mode) and
`dashboard.streakEndedOn` (the web's sentence names the day twice in English and once in German, which positional
placeholders cannot carry). The catalog is written by `ios/tools/make_catalog.py`. `DashboardModel` is a port of the
web's `useToday` onto the main actor (one sync at a time with one queued behind it, a stamp so that an older answer of
the dashboard does not replace a newer day). Its view gives haptics (a light tap for a saved log, one per event of a
check-in, only the weightiest with Reduce Motion: `Haptics`); sounds wait for the files (OQ-1).

**The second audit (9 December 2026): fixed.** What it found is fixed and tested: a sign-in called off by a newer
login leaves the Keychain as it was; the note of an owed logout is cleared before a login counts as signed in; a
listener that unsubscribed hears nothing more; an account (`GET /me`) or a plan (`PUT /me/plan`) that arrives after
the session ended or changed is dropped (no account, nothing remembered as last signed in, no home screen); the
password leaves `LoginModel` and `RegisterModel` once it is no longer needed (after success, and after a refusal that
means it must be typed again); and the logbook's file store lives in the package. Apple-only, without tests: the
install marker before the first unlock, the views' accessibility work (VoiceOver focus, announcements, a labelled
busy indicator, "Done" above the number pad), "Log out" disabled while the plan is saved, loads that do not reset a
form, words with a count looked up so that the catalog's plural forms apply, and a privacy manifest (no tracking, the
app's own data types, `UserDefaults` and file timestamps with their reasons).

**The screens, slice 3 (friends, duels, leagues): built.** `FriendsModel`, `DuelsModel` and `LeaguesModel` follow
§6.2 "The friends screen", "The invite link", "The duels screen" and "The leagues screen" and the web's `useFriends`,
`useDuels`, `useLeague`; their 132 tests (125 ported or adapted from the web's, 7 new) pass. **Privacy is kept in the
models**: each turns an answer into what its screen shows at once and holds nothing else of another user, so no view
can show it by mistake (the tests look at everything a model holds, by reflection): no time of anything, no longest
streak and no start of a friendship; of a friend in a running duel only the counted days (no percentage, no smoke-free
days, no check-ins); of a friend in a running league neither a rank nor a percentage, even when the server sent one.
One change at a time per screen, and of overlapping loads or league questions only the newest answer is shown. The
main menu is `Route.mainMenu` (a tab bar: Today, Friends, Duels, Leagues, More; "More" holds only "Log out" until the
feed, the progress and the settings come); `AppModel.show(_:)` opens its screens for an account with a plan. The
invite link (`https://<app>/invite#<code>`, or the app's own scheme `smokedetector://invite#<code>`) is handed to
`AppModel.openLink(_:)`: the code is held in memory only and taken once by the friends screen; signed out the login
says why, without a plan the onboarding comes first. Dates of a period are plain dates; the "answer until" of a
challenge is said in the account's time zone, not the device's. Universal links need the server's
`apple-app-site-association` and the app's Associated Domains entitlement: a deployment step, not done. The SwiftUI
views of slice 3 are built.

**The third audit (the dashboard round and slice 3): fixed.** The logbook's storage: a file that cannot be READ is left
alone and opening the logbook fails (its logs may be fine; the next open tries again), only a file that cannot be
DECODED is moved aside, and the dashboard then says once that logs were lost (`dashboard.logsLost`); writes go through
a temporary file of the store renamed over the file; `erase()` deletes the user's file, the files moved aside and
leftover temporary files, and the logout and the account deletion erase (a failure is reported and stops nothing);
settled ids leave `known`; what the app logs about its storage is a fixed line without a file name or an id. The
dashboard: the earlier days are asked again after a failed request, dropped at once when the server's date changes,
and only the two days before the server's today are ever open; an older dashboard answer replaces neither the day nor
the progress; a closed dashboard asks nothing; a new day takes the celebration, "Undo" and the optimistic logs of the
old day away; a failed undo can be tried again; a sync never takes a day for today before a dashboard answer said
which date today is; a sync cut off after some batches settles the items the server took, so a reload counts none
twice. The invite link: it belongs to the session it was opened in and is dropped when that session ends or changes
owner (one opened signed out waits for the next login); a request from a LINK is asked first and sent only after the
user's yes (a typed code is not asked); the same link delivered twice is one question and one request; a link that
arrives while the friends screen is shown is answered then; statuses stay shown until the next action.

**The screens, slice 4 (feed, progress, settings, "More", notifications): built.** `FeedModel` (one sentence per entry
this version can tell, reactions one at a time with what the server stored, no time of anything kept),
`ProgressModel` (the 17 badges with the day each was earned in the account's zone; a badge is new when this device
has not shown it to the account and it was awarded in the last 14 days, the one place the device's clock is read;
the health milestones only as the server says them), `SettingsModel` with seven parts each loaded and saved by itself
(profile, plan, what friends see, notification settings, push on this device, the export, deleting the account),
`MoreModel` and the pages behind "More" (`Route.parent`). Push on the device: the system's permission is asked on the
button only; the owner of a registration (an account id in `UserDefaults`) is remembered right before
`POST /devices {deviceId, platform: "ios", token}`; nobody inherits a registration (another account's or nobody's is
ended at the start and in the settings without a request); the start renews the own registration in the background
once, and a logout removes the device first (`POST /devices/remove`) and ends the registration. A renewal or a "turn
on" still on its way when a logout, a deletion or the end of the session comes sends nothing and writes no owner after
it (the push epoch is checked after every wait); a `POST /devices` already sent cannot be called back and may reach
the server after the logout's remove (see "Known limits"). A tapped notification leads by its `type` alone
(`PushTarget`). The export is kept in memory and
handed to the share sheet, never written to a file. Deleting the account: on 204 the device erases the logbook,
forgets what it keeps for the account and its push registration (no request: the server deleted the devices), and,
while the session is still the account's, the login gets its word in the account's language and the session ends with
`Session.end()` (no logout sent, none owed). The app side of slice 4 (the views, push with `UNUserNotificationCenter`
and an app delegate, the `UserDefaults` stores) is built; push needs the `aps-environment`
entitlement, which only the paid Apple Developer Program can sign (noted in `project.yml`). No server is named in the
code: the API root comes from the build setting `SMOKE_DETECTOR_API_BASE_URL` (`ios/README.md`).

**The final audit (slice 4): fixed.** A logbook that cannot be opened is deleted all the same at a logout and after a
deletion, by its files (`AppModel.eraseLogbookFiles`; `.eraseFailed` only when they stay). A session that ends by itself
ends the device's push registration and forgets the owner, and keeps the logbook. A "turn on" never outlives a logout
and never ends a later account's registration; it gives up after `PushSetup.timeLimit` (30 seconds), and the settings
page waits no longer. At the start a registration of another account or of nobody is ended also for an account
without a plan; the own one whose permission was taken back is ended and the device removed. The settings say "on"
only when this run's registration succeeded, otherwise "off" with `settings.device.notRegistered`: unlike the web
(§6.2, which keeps "on" and says so), because the app cannot show a registration it does not have. A tap on a
notification before the account is known is opened once it is loaded (nothing at the offline start). After a sync
that did not end cleanly the dashboard takes the count from the next dashboard answer and only the changes still in
the outbox on top (`LogbookStore.pendingIds()`), independent of the outbox's order. A held invite is asked as soon as
an open question or an action ends; the alert's own sequence (its binding clears the question, the link comes again,
the button confirms) is one request: the same link asks nothing again while the friends screen stays open.

**Known limits (iOS), accepted for the pilot:**
- After a session that ends by itself, the account's logbook and its per-account keys (the product logged last, the
  badges shown) stay on the device until the next logout there: what waits must go out at the next sign-in, and
  nobody can be asked without a token. The push registration is ended at once.
- A deletion whose answer was lost (the server deleted the account, the app saw no 204) leaves the device's data of it
  (logbook, keys) until the next logout on that device. Its system registration stays until another account starts on
  the device (it is then somebody else's and ended, LEG-03); no push reaches it, because the server deleted the
  account's devices.
- A `POST /devices/remove` that fails at a logout is not repeated: the registration is ended on the device all the
  same, and the server moves the row at the next registration of that device (by its `deviceId`). Likewise a
  `POST /devices` already on its way when the logout comes may arrive after the remove; pushes to that token then fail
  at APNs and the server drops it.
- A log written in the instant between the logbook's erasure and the end of the session (a tap during the logout) can
  be written into a fresh logbook of the account that is leaving; it is erased at the next logout there.
- A link answered with "Do not send" asks nothing again while the friends screen stays open; opened from any other
  screen it asks again.
- A background run whose stored session turns out to belong to another account than the remembered one sends nothing,
  but finding that out renews (rotates) that session's refresh token once.

**Background sync: built.** `BackgroundSend` (in the package, tested) decides, the app only registers the
`BGAppRefreshTask` and asks for it when it goes to the background while logs wait. In this order, and each "no" ends
the run without a request: the account last signed in here; its logbook has something pending; the session is, or can
be restored as, that account's; then one `Logbook.sync()`. It shows nothing, logs the outcome's name only and logs
nobody out. When the system cuts a run off, it ends at once and what was not accepted stays pending. Nothing is
renewed without logs to send, because a renewal that is cut off can cost the login (issue #61).

**The first build on a Mac (16 December 2026).** `ios/App` compiled at the first try. Running it found what Linux
could not show, each with a test now where a test can see it: a tapped notification crashed the app when it was not in front (the `async`
form of `didReceive` ends off the main thread; the form with the completion handler is used); the install marker never
ran (above); lost logs were never said (no view for `storageNotice`); the words at a field vanished when the view
focused the field after a failed check (SwiftUI writes the same text back: only a changed text clears them, in every
form); an invite link answered with "no" was dead when opened from another screen; the keyboard stayed over the
answer to a friend request; the chosen "What friends see" was marked for VoiceOver only. The colours of the text are
now the web's checked tokens (`Resources/Assets.xcassets`, light and dark, NFR-09), problems are neutral and never red
(`docs/BRAND.md`), and every field shows its words above it.

**What was checked where.** The package and its tests build and run on Linux (Docker image `swift:6.1-noble`), on
macOS and in the iOS simulator. The app is tested by UI tests in the simulator against the local development API
(`ios/App/UITests`, `ios/tools/ui_tests.sh`): the account, the dashboard, friends and invite links, duels, leagues,
the settings, the language, taps on notifications, and the system's accessibility audit of every screen. CI runs the
package's tests and builds the app on a macOS runner for changes under `ios/`; the UI tests need the API and stay
local. Only a device can show: push through APNs, the launch before the first unlock, whether and when iOS runs the
background task, haptics, VoiceOver as a person hears it, and universal links (they need the web host's file and the
entitlement). `ios/README.md` has the list.

---

## 7. Cross-cutting concerns
- **Time zones:** every day calculation uses the user's IANA time zone stored on the server. Logs
  carry UTC plus the client's offset. `local_date` is computed server-side. A time zone change applies
  from the next local day onward (to build in step 4: today `PATCH /me` stores the new zone at once and
  nothing records when it changed).
- **Security:** HTTPS + HSTS, Argon2id via `password_hash`, rate limiting in DB (`rate_limits`),
  JWT signed with HS256 using a secret from a config file **outside the document root**, explicit input
  validation in the HTTP layer (the OpenAPI schema is enforced by contract tests, not parsed per request),
  prepared statements only. The API sets its own security headers in middleware (so they are tested); `.htaccess` adds them for the static web app.
- **Privacy:** aggregate-only friend views (FR-FRND-03), generic push payloads, JSON export, immediate
  hard delete, no third-party analytics. Logs are kept indefinitely while the account exists (needed for 6-month
  windows) and are purged on deletion.
- **Errors & observability:** RFC 9457 problem responses. Logs go to a file outside the document root
  with daily rotation done by cron (not built yet; the cron job alone writes one JSON line per run, about
  1,440 a day). `/api/v1/health` checks the DB and reports the cron heartbeat: the end of the last cron run
  in which every step succeeded, kept in the file `cron-heartbeat` next to the application log. It is
  reported, not judged, so a stale heartbeat is still a 200; the deploy smoke test and the monitoring
  compare it with the clock. It also answers which platforms have push credentials (`push: {ios, android,
  web}`, booleans; §4.15 "The senders"), likewise reported, not judged.
- **Configuration:** `config/local.php` (secrets, DB, SMTP, APNs key, FCM service account, VAPID keys)
  stays outside the document root, is never committed, and is uploaded once by hand. The push credentials
  are optional and live only there (§4.15 "The senders"); the template is `backend/config/settings.example.php`.

---

## 8. Deployment (IONOS Webhosting Plus)

Verified on the server on 2026-11-17. Details are in the git-ignored `server.info`.

```
/home/www/                                  (SSH view; SFTP is chrooted, so it sees "/" here)
├── smoke-detector/
│   ├── releases/<sha>/                     # one full build per deploy (backend + web)
│   │   ├── app/                            # src, vendor, migrations, bin/cron (executable)
│   │   └── public/                         # index.html, assets/, api/index.php, .htaccess
│   ├── shared/config/local.php             # secrets (DB, JWT, APNs/FCM/VAPID, SMTP), uploaded once
│   └── shared/logs/                        # application log, cron-start.log, cron-heartbeat,
│                                           # apns-provider-token (0600, written by the application)
└── public/smoke-detector  ──symlink──▶  smoke-detector/releases/<sha>/public
                                            # = document root of smoke-detector.witch13.org
```

- **Domain:** `smoke-detector.witch13.org` → `/home/www/public/smoke-detector` (HTTPS works, Apache +
  PHP-FPM/CGI **8.4.27**). For staging, add a subdomain with its own folder and DB.
- **`.htaccess` (verified):** mod_rewrite works (`/api/*` → `api/index.php`, everything else → `index.html`)
  and mod_headers works (security headers). The `Authorization: Bearer` header reaches PHP without
  workarounds. Code outside the document root is readable (no `open_basedir`).
- **Atomic deploy (verified):** CI builds the artifact (`composer install --no-dev -o`, `vite build`), because
  Composer is not installed on the server. Then: `rsync -az` over SSH into `releases/<sha>` → `php8.4
  releases/<sha>/app/bin/console migrate` → swap the **document root symlink**
  (`ln -sfn … smoke-detector.tmp && mv -T smoke-detector.tmp smoke-detector`) → smoke-test `/api/v1/health` →
  keep the last 3 releases for rollback.
  - The swap causes a **brief HTTP 500 for about 1–5 s** while the web server re-resolves the path. That is
    acceptable, because clients retry and logs are queued offline. Swapping a symlink *inside* a real
    document root kept serving the **old** files, so that variant must not be used.
  - Migrations must be backward compatible with the previous release (expand → migrate → contract),
    because they run before the swap.
- **Cron (IONOS "UnixCron"):** the command field only allows `a-z A-Z 0-9 - _ . /`, which means one path
  with no arguments, spaces or redirects. We therefore ship an executable wrapper
  `app/bin/cron` (`#!/usr/bin/php8.4`, which writes its own log) and register
  `/home/www/smoke-detector/current-cron` as the command. That is a stable symlink to the wrapper of the
  active release, updated during the swap. Schedule: **every minute** (confirmation and reset mails wait
  for this job).
  **Verified:** runs reliably every minute (start jitter < 10 s) under the same UID as SSH, with `/bin/sh`,
  cwd `/home/www` and `PATH=/usr/local/bin:/usr/bin:/bin`, so the wrapper uses absolute paths only.
  The wrapper runs `cron:run` (`mail:send`, `days:finalize`, `competitions:finalize`, `notifications:send`,
  then `housekeeping:purge`, which deletes unconfirmed registrations, old tokens and old rate-limit rows; §5.2). It prints nothing and writes one line per run to the
  application log. `bin/cron` must keep its executable bit in git (mode 100755) and through rsync, and
  `shared/logs` must be writable (log, heartbeat file and `apns-provider-token`, the APNs provider token
  kept for 50 minutes across cron runs, mode 0600; §4.15 "The senders").
- **Verified on the server on 2026-11-21** (temporary probe page, deleted afterwards):
  - `REMOTE_ADDR` is the visitor's own address (IPv4 or IPv6), not a proxy. The rate limits can rely on it.
  - The web PHP runs as `cgi-fcgi` and has **no `fastcgi_finish_request()`**: a request that keeps working
    after its output holds the client for the whole time. Nothing can be done "after the response", so mail
    is never sent inside a web request. It goes into the `mail_outbox` table and cron sends it (§4.5 Mail).
  - `zend.exception_ignore_args` is on, the `Authorization` header reaches PHP, and `DELETE` with a JSON
    body arrives intact.
- **Settings on the server:** neither Apache nor cron has to pass anything. Both entry points find
  `shared/config/local.php` from the release folder they run in (§4.5 Config). If the cron wrapper cannot
  start (settings missing or invalid), it appends one line to `shared/logs/cron-start.log` (UTC time and the class of the
  failure only, because a message could quote the settings file), since the application log is not
  available at that point. Standard error gets the message.
- **Still to verify before the first release:** `SELECT @@innodb_snapshot_isolation` on the production database (the code is correct with it
  on or off, but the local and CI database should match production).
- **The release must ship** `backend/templates/` and `backend/config/rules/` next to `src/`, and
  `shared/config/local.php` needs the consent version keys. It may have the optional `push` section
  (§4.15 "The senders"); a platform without it sends no notifications, which `/health` shows.
- **Server facts:** Debian 12 ARM64. PHP 8.1–8.4 CLI (`php` = 8.3, so always call `php8.4` explicitly) with
  Argon2id, sodium, gmp, bcmath, intl, pdo_mysql, OPcache, APCu and curl with HTTP/2. Web PHP:
  memory_limit 512M, max_execution_time 360 s. rsync, git and the MariaDB 10.11 client are present. Node 18 (EOL)
  is present, but a public, persistent Node server is not viable. The IONOS edge sends
  `x-ws-ratelimit-limit: 1000` (window unknown).
- Mobile apps: TestFlight / Play Internal Testing via Fastlane in CI (requires the developer accounts, OQ-4).

---

## 9. Test strategy (TDD)

**Workflow:** red → green → refactor, one SRS requirement at a time. A test's name (or tag) contains the
FR ID, e.g. `test_FR_COMP_03_missing_checkin_counts_as_baseline`. A CI script produces a
**traceability report** (requirement ID → tests). It counts IDs in test method names only, knows `FR`, `NFR`
and `LEG` IDs, and fails when a test names an ID that is not in the SRS, when the SRS mentions an ID that has no
requirement row the tool can read, or when it found no test name at all. Its own tests
(`tools/test_traceability.py`) run in `make trace` and in CI. "Covered" means at least one test names the
requirement, not that it is complete. Failing on a must-have requirement without a test (`--strict`) is
switched on once all build steps that own must-haves are done.

| Level | What | Tools | Where it runs |
|---|---|---|---|
| Domain unit | Scoring, streaks, XP, plan, duel judge, league ranker, badges — table-driven cases straight from the SRS | PHPUnit | every push |
| Mutation | Do the tests notice when the domain code is deliberately broken? Target: no surviving mutant that isn't provably harmless | Infection (`make mutation`) | before each step is closed |
| Integration | Repositories, use cases, cron jobs against real MariaDB | PHPUnit + MariaDB service container | every push |
| Contract | Every API request and response in the HTTP tests is validated against `openapi.yaml`. The harness also checks that the `status` of a problem body equals the HTTP status and that a 204 has no body. A 401 always carries `WWW-Authenticate: Bearer` and a 429 always `Retry-After` (required in the contract); a 503 carries `Retry-After` only when the server can tell. From step 8 on: generated clients compile | openapi-psr7-validator; codegen in CI from step 8 | every push |
| Client unit | ViewModels, outbox/sync logic, event → celebration mapping | Vitest / Swift Testing / JUnit 5 + Turbine | every push |
| Client UI | Key screens: onboarding, +1, check-in, duel | Testing Library / XCUITest / Compose UI | every push |
| E2E | Register → log offline → sync → duel → finalize (with time travel via test `Clock`) | Playwright against staging | on `main`, nightly |
| Deploy smoke | `/health`, login, sync one log | curl/Playwright script | after each deploy |
| Manual | Sounds/haptics feel, push on real devices, accessibility | checklist in `docs/` | per release |

**Time control:** tests replace the `Clock` in the container (`FrozenClock`), and the console commands use the same
`Clock` (they take no arguments, because the hosting's cron cannot pass any). This lets 7-day duels be tested in seconds. There is no time-travel header in the API.

**Mutation testing** covers `src/Domain` and `src/Application` (the code the Unit suite tests without a
database). Code tested through HTTP or the real database is not mutated. `make mutation` fails below a
score of 99 %; it is run locally before a step is closed, not in CI (it takes several minutes). The threshold is
raised, never lowered.

**CI** runs `composer validate --strict` and `composer audit`, the Unit suite without a reachable database
(so a unit test that touches the database fails there as it does locally), the Integration suite against
MariaDB 11.8, PHPStan and the traceability report. Every job has a 15-minute timeout, read-only
permissions and checks out without stored credentials. Actions are referenced by version tag, not by
commit hash (accepted; revisit before the pilot).

Known surviving mutants, all provably harmless:
- `Level\LevelCalculator::levelFor`, the two correction loops after the square-root guess. The guess is
  never below the true level, so the second loop never runs, and it is at most one too high, so the first
  loop runs at most once. Mutants that turn `while` into `if`, `>` into `>=`, `<=` into `<` or remove the
  second loop change nothing; mutants that make a loop endless end as time-outs.
- `Competition\Reduction` (percentage for display): `$saved < 0` mutated to `<= 0`. With nothing saved the
  rounded value is the integer 0, and minus zero is the same integer.
- `Day\DayFinalizer` (milestone awards): the list cut to its first entry. One day raises the check-in
  streak by at most one, so it reaches at most one milestone and the list never has a second entry.
- `Application\Day\Projection` (a day without a row): the count 0 mutated to 1. Such a day has no check-in,
  so it is a missed day, and the rules ignore the count of a missed day.

- `Application\Competition\DuelSides` (a duel or league day without a row): the count 0 mutated to 1. Such a day has no
  check-in, so it counts as the frozen baseline or as its count when that is more. The baseline is at least
  1.0, and a count of 1 is never more than that.

Mutants that make the loops of `Application\Day\FinalizeDays` and `Projection` endless end as time-outs,
which count as caught. The run needs more memory than PHP's default (`make mutation` sets 512 MB).

---

## 10. Build plan

| Step | Deliverable | Key decision (default) |
|---|---|---|
| 0 | **IONOS spike** (half a day): deploy a hello-world Slim app + migration + cron + outbound HTTP/2 to APNs sandbox + SMTP mail | Confirms the risks in §11 before anything else is built |
| 1 | Monorepo, CI skeleton, OpenAPI v1 draft, traceability script | GitHub Actions; contract-first |
| 2 | Domain core, TDD: plan/limits, day score, streaks + freezes, XP, levels | Rules in versioned config |
| 3 | Auth, consent, email verification, account export/delete | JWT + rotating refresh. **Release conditions:** cron runs `bin/cron` every minute (`mail:send` + `housekeeping:purge`), server checks of §8 done |
| 4 | Logging sync + check-in + finalization cron (§4.6) | Idempotent UUID upsert, 48 h grace. `days:finalize` is the second step of `cron:run`, after `mail:send` |
| 5 | Friends, duels, leagues (week/month/quarter/half-year), XP league. Built in parts: friends (§4.7), duels (§4.8), leagues (§4.9) | Calendar-aligned leagues |
| 6 | Badges, health milestones, feed, reactions, nudges | Server-emitted `events[]` |
| 7 | Notifications outbox + APNs/FCM/Web Push senders | Sent by the same cron job as the mail (every minute) |
| 8 | **Web client** (complete, incl. PWA + Web Push) → staging pilot. The core without screens (§6.1) was built ahead, after step 4 | React + Vite |
| 9 | **iOS client**: built and tested in the simulator and on your own iPhone (free Apple ID). **Pay the Apple Developer Program** before the push test + TestFlight | SwiftUI + SwiftData. APNs code tested against a fake until then |
| 10 | **Android client**: emulator + sideloaded APK on real devices (push via FCM works without a Play account). **Pay Google Play** before store/internal testing | Compose + Room. Free Firebase project for FCM |
| 11 | Legal pages, store listings, pilot with 5–10 friends (SRS §7) | — |

---

## 11. Risks & spikes

| Risk | Impact | Mitigation / spike check |
|---|---|---|
| IONOS cron: single-path command, interval limits | Slow finalization / notifications | **Resolved 2026-11-17**: UnixCron runs every minute (start jitter < 10 s). The command must be one path (→ `bin/cron` wrapper). Fallback: WebCron calling `/api/v1/cron?key=…` |
| IONOS blocks our IP after many SSH connections in a short time (seen 2026-11-17: SSH + web unreachable for ~10–15 min) | Failed deploys | CI deploy uses **one** SSH connection (rsync + migrate + swap in a single session, or SSH ControlMaster), with no polling loops over SSH |
| Developer fees paid only after development (OQ-4) | iOS push, TestFlight and store review can only be verified late | iOS: a free Apple ID allows simulator + own device (7-day signing), but **no APNs push and no TestFlight**. APNs sender is tested with a fake and contract tests, then verified on a device right after paying. Android: FCM + sideloaded APKs work for free, so only the Play listing waits. Plan about 1–2 weeks for the first store reviews |
| Brief 500 during the document root swap | Failed requests for about 5 s per deploy | Clients retry with backoff. Offline outbox. Deploy outside peak hours |
| ~~PHP CLI over SSH limited (no `php` binary, no symlinks)~~ | Migrations / atomic deploy | **Resolved 2026-11-17**: `php8.4` CLI + atomic symlink swap work |
| ~~PHP curl without HTTP/2 → APNs unusable~~ | No iOS push | **Resolved**: PHP curl negotiates HTTP/2 with APNs (403 MissingProviderToken as expected) |
| ~~`minishlink/web-push` needs `gmp`/`openssl` extension~~ | No web push | **Resolved**: gmp, bcmath, openssl 3 present |
| Max execution time / memory for **web** PHP (FPM) | Requests / cron-via-URL cut off | **Open**: CLI has 512M / no limit, but web values need a `phpinfo()` check. Jobs stay batched, resumable and idempotent |
| DB limits & unsafe defaults | Scale ceiling / silent data corruption | **Resolved 2026-11-17**: MariaDB 11.8, `MAX_USER_CONNECTIONS 20` (enough with short-lived PHP requests, no persistent connections). Server defaults are **non-strict, utf8mb3, CET**, so every connection sets `time_zone='+00:00'`, a strict `sql_mode` and `utf8mb4` (verified). Tables are declared `utf8mb4_unicode_ci` explicitly. CI integration tests use a `mariadb:11.8` container with the same session init. Size quota: **2 GB**. Worst case at v1 scale is 1,000 users × 20 logs/day × 1 year ≈ 7.3 M rows, about 0.7 GB of data or 1–1.5 GB with indexes. Mitigation: once days are finalized and older than 12 months, compact raw `smoke_logs` into the existing `day_summaries` (competitions only need ≤ 6 months), and alert in `/health` at 70 % usage |
| Baseline inflation to win competitions | Unfair duels | Baseline is frozen per competition (FR-PLAN-07), weekly increases are capped at +10 % (FR-PLAN-06), and faking extra logs costs under-limit XP and streaks. Re-tune after the pilot |
| Three native clients = 3× UI effort | Schedule | Thin clients, generated API clients, server-driven events. Web first validates the API |
| GDPR Art. 9 health data | Legal exposure | Consent records, minimisation, EU hosting, AV-Vertrag, export/delete from day one |
| Store review (tobacco-related content) | Rejection | Frame as a reduction/quit aid, 18+ rating, no promotion of smoking |
