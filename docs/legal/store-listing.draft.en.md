# Store listing — Smoke Detector (DRAFT, English)

> **This is a draft. It is not legal advice and it has not been reviewed.**
> It was written by an AI assistant (Claude Code) from the project's documents (`docs/SRS.md`,
> `docs/HLD.md`, `docs/BRAND.md`), not by a lawyer or a store expert. The owner and a lawyer review it
> before anything is submitted (issues #40 and #56). For the German store page, the German version
> (`store-listing.draft.de.md`) is used; this English text is for the English store page, and where the two
> describe the system they must say the same.
>
> The iPhone and Android apps are **not built yet** (HLD §10, steps 9 and 10). Every sentence below must be
> checked again against the apps as they are released. Character limits named here are the ones the drafter
> knows; check them in App Store Connect and the Play Console.
>
> `[[…]]` marks a placeholder or an open decision.

---

## 1. Name and short texts

| Field | Text | Notes |
|---|---|---|
| App name (App Store, max. 30) | **Smoke Detector** | `BRAND.md` proposes "Smoke Detector – Smoke Less Together" as the store title; that is 36 characters, so on the App Store the second half goes into the subtitle. Trademark check pending (SRS OQ-1) |
| Subtitle (App Store, max. 30) | **Smoke less together** | |
| Title (Google Play, max. 30) | **Smoke Detector: Smoke Less** | [[OWNER: or "Smoke Detector" alone]] |
| Short description (Google Play, max. 80) | **Smoke less with friends: fair duels, leagues, streaks. No ads, no tracking.** | |
| Promotional text (App Store, max. 170) | **Smoke less with your friends: fair duels and leagues, streaks and badges. Friends see your results, never your entries. No ads, no tracking.** | |
| Keywords (App Store, max. 100, comma-separated) | `quit smoking,smoke less,cigarettes,vape,habit tracker,friends,challenge,duel,league,streak` | 90 characters. The name and subtitle are indexed already, so they are not repeated |
| Category | Primary: Health & Fitness. [[OWNER: secondary, e.g. Lifestyle]] | See section 4 on health-app rules |

## 2. Full description (max. 4000)

> Smoke less. Together.
>
> Meet Dex: a smoke detector that stopped nagging and started cheering. Every time you make progress,
> Dex chirps.
>
> **How it works**
> • Log a smoke in two taps: cigarette, rolled, cigar, pipe, shisha, vape or heated tobacco. Works
>   without a connection too.
> • Get a daily limit that goes down as you do. Smoke less or quit completely: you choose the goal and
>   the pace.
> • Check in at the end of the day. Honesty counts: going over your limit never breaks your check-in
>   streak.
> • Earn XP, levels, streaks and badges.
>
> **Better with friends**
> • Add friends with your invite code: you decide whose request you accept. No public profiles, no
>   search for strangers.
> • Challenge one friend to a duel: a week, a month, 3 or 6 months.
> • Or take on all your friends in weekly, monthly, quarterly and half-year leagues.
> • Fair for everybody: each of you is measured against your own starting point, so it's about who cuts
>   down the most, not who smokes the least to begin with.
> • Cheer your friends on, or give them a nudge to check in.
>
> **Your data stays yours**
> • Friends see results like your reduction in percent, your streaks and badges, and in leagues and
>   duels which of your days were checked in and smoke-free. Never your single entries, how much you
>   smoked on a day, or your limit.
> • No ads. No analytics. No tracking. Your data is stored in Germany.
> • Download or delete all your data in the settings, any time.
>
> **Health milestones**
> See what studies found for people who stopped smoking, from 20 minutes to 15 years. General
> information, not medical advice.
>
> For adults (18+) who smoke and want to cut down or quit.
>
> Smoke Detector is not a medical device. It gives no medical advice, diagnosis or therapy.
> [[OWNER: add "If you want help to quit, talk to your doctor." — a suggestion of the drafter, not from
> the documents]]

Sources in the documents: two taps and offline (SRS FR-LOG-01/02); goal and pace (FR-ACC-06, FR-PLAN-01);
streak not broken by going over (FR-GAME-02); duels and leagues (FR-COMP-01/06); measured against the own
baseline (SRS §1.3); invite code, accepting, no public profiles or discovery (FR-FRND-01, SRS §2.2, HLD §4.7); what friends see (FR-FRND-03); no
analytics, no trackers (NFR-07); stored in Germany (NFR-08); export and deletion (FR-ACC-07/08); milestones
(FR-GAME-09, Appendix C); not medical (LEG-04).

> Note: the friends bullet follows the privacy policy draft, section 5 (HLD §4.8, §4.9 "Known limits"):
> leagues show smoke-free days and check-ins, which watched daily tell each final day; a duel shows a level
> per final day. The store text must not promise more than the privacy policy.

## 3. What's new (first release)

> First version. Dex is ready to cheer. 🎉

## 4. Age rating, health policies and the disclaimer

**Target: 18+** (SRS LEG-05, §2.2: minors are not a user group).

Reasoning to give in the questionnaires:

- The whole app is about tobacco and nicotine use: it records smoking and vaping. It does not promote
  smoking; it helps adults to smoke less (HLD §11, "Store review": "Frame as a reduction/quit aid, 18+
  rating, no promotion of smoking").
- Questions about **tobacco, alcohol or drug use or references** are answered **yes** (references to
  tobacco use, frequent). [[OWNER: choose the exact option in each questionnaire]]
- Questions about **medical or treatment information**: the app shows general health information
  (milestones, sources WHO and CDC) and no treatment advice. [[OWNER: choose the option]]
- No user-generated text, no chat, no free-text messages (SRS §6 "Free-text chat / DMs" out of scope;
  FR-SOC-02 preset reactions only), no public profiles, no search for strangers (friends only by invite code and acceptance).
- No purchases, no ads, no gambling (SRS §6: payments out of scope).
- Where the questionnaire gives a lower rating than 18+, set the higher age where the store allows it
  (Google Play: target audience "18 and over" only). [[OWNER: confirm in both consoles]]

**Health-app rules (LEG-05).** Google Play asks for a health apps declaration and the App Store reviews health
claims. The app makes **no** medical claims: no diagnosis, no therapy, no promise of a result.
[[OWNER/LAWYER: fill in the declarations when the apps exist]]

**Health disclaimer (LEG-04)** — in the description (above) and on the milestone screen of the app. LEG-04
also requires it in onboarding: the web onboarding has no disclaimer yet; it will be added (a code change)
before release, and the native apps must have it there too. Until then, do not claim it is in onboarding.

> This is general information, not medical advice. It says nothing about your own health. Smoke Detector is
> not a medical device.

(The first two sentences are the web app's milestone screen text, HLD §6.2 "Health milestones".)

## 5. Screenshots to make

Made with demo accounts and invented names, never real people. No cigarettes, ashtrays or smoke in the
pictures (`BRAND.md`). Dex artwork does not exist yet (HLD §6.2 "Open points"): the screenshots wait for it.
[[OWNER: sizes per device class in each store]]

| # | Screen (route in the web app, HLD §6.2) | What it should show |
|---|---|---|
| 1 | Dashboard (`/`) | The big "+1", today's count against the limit, what is left |
| 2 | Dashboard after a check-in | The celebration: "Done for today", streak extended |
| 3 | Onboarding (`/onboarding`) | Goal (smoke less / quit) and pace |
| 4 | Friends (`/friends`) | Friend list with levels, streaks, badges — no counts |
| 5 | Duel (`/duels`) | A running duel: who is ahead, the days as levels |
| 6 | Leagues (`/leagues`) | The week's league, ahead / behind |
| 7 | Progress: badges | Badges earned and still to earn |
| 8 | Progress: health milestones | Milestones **with the disclaimer and sources visible** |
| 9 | Feed | Friends' achievements with reactions |
| 10 | Settings | "What friends see" and "Your data" (download, delete) |

## 6. Privacy questionnaires (App Store "App Privacy", Google Play "Data safety")

Derived from the privacy policy draft (`privacy-policy.draft.en.md`). The answers must be checked against the
released native apps; in particular, a crash reporter or any SDK added later changes them.

**Overall:**

| Question | Answer | Source |
|---|---|---|
| Is data used to track users (across apps or websites of other companies)? | **No** | NFR-07 |
| Is data sold or used for advertising? | **No** | NFR-07, SRS §6 |
| Analytics? | **No** | NFR-07 |
| Is data encrypted in transit? | **Yes** (HTTPS only) | NFR-05 |
| Can users ask for deletion? | **Yes**, in the app (Settings → Delete account), immediate | FR-ACC-08 |
| Web address for deletion requests (Google Play asks for one) | [[URL: e.g. the web app's settings page, or a page explaining it]] | — |
| Privacy policy address | [[URL OF THE PRIVACY POLICY]] | LEG-01 |

**Data types collected** (all linked to the user's account, none used for tracking):

| Data | App Store category | Google Play category | Purpose | Required? |
|---|---|---|---|---|
| E-mail address | Contact Info → Email Address | Personal info → Email address | App functionality, account management; security (rate limits) | Required |
| Display name | Contact Info → Name [[or "Other User Content": it is a nickname, decide]] | Personal info → Name | App functionality (shown to friends) | Required |
| Account id | Identifiers → User ID | Personal info → User IDs | App functionality | Required |
| Smoking logs, plan, baseline, progress, health milestones | Health & Fitness → Health | Health and fitness → Health info | App functionality | Required (the app's purpose) |
| Friends, reactions, nudges, duels | User Content → Other User Content [[decide]] | App activity → Other user-generated content / Other actions [[decide]] | App functionality | Optional (the app works without friends) |
| Push token, app-made device id | Identifiers → Device ID [[decide: they are not advertising ids]] | Device or other IDs | App functionality (notifications) | Optional (only with notifications on) |
| Time zone | [[decide: not declared as location in the drafter's reading; see privacy policy open point P-14]] | [[decide]] | App functionality (local days) | Required |
| IP address (only as a keyed hash in rate-limit counters, 2 days) | [[decide]] | [[decide: Fraud prevention, security]] | Security | — |
| Crash or diagnostic data | **Not collected** [[re-check for the native apps]] | **Not collected** [[re-check]] | — | — |
| Location, contacts, photos, browsing history, purchases | **Not collected** | **Not collected** | — | — |

**Shared with third parties (Google Play's sense):** the push services (Apple, Google, browser vendors)
deliver notifications on our behalf; the hosting provider stores the data as a processor. In the drafter's
reading these are service providers, not "sharing". [[LAWYER/OWNER: confirm under each store's definitions]]

> Note: Friends see aggregates of the user's health data (FR-FRND-03). Whether a store counts this as
> "shared" (it happens at the user's own choice, by adding friends) is to be decided.

## 7. Other store requirements

- **Developer / provider details** shown in the store: [[NAME]], [[CONTACT E-MAIL]], [[ADDRESS if trader]].
  Both stores ask whether the provider is a **trader** under the EU Digital Services Act; for a trader the
  address, phone and e-mail are shown publicly. [[DECISION with the lawyer — see `impressum.draft.en.md`]]
- **Support URL** (App Store): [[URL]]. **Marketing URL** (optional): [[URL]].
- **Sign in with Apple** is not required as long as there is no social login (SRS §6).
- **Review account** for App Review: [[demo account with a plan, friends and a running duel; never real
  data]].
- **Developer accounts** are paid only after development (SRS OQ-4, HLD §11).
