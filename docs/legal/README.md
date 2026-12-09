# docs/legal — drafts of the legal texts / Entwürfe der Rechtstexte

> **Nothing in this folder is reviewed. Nothing here is legal advice.**
> Every file was drafted by an AI assistant (Claude Code) from the project's design documents. None of it may
> be published, linked from the app or submitted to a store before the owner and a lawyer have reviewed and
> changed it.
>
> **Nichts in diesem Ordner ist geprüft. Nichts hier ist Rechtsberatung.**
> Jede Datei hat ein KI-Assistent (Claude Code) aus den Entwurfsdokumenten des Projekts geschrieben. Nichts
> davon darf veröffentlicht, aus der App verlinkt oder bei einem Store eingereicht werden, bevor Owner und
> Anwältin/Anwalt es geprüft und geändert haben.

## What is here / Was hier liegt

Each text exists in German (`.de.md`) and English (`.en.md`). **The German text is the one that would
count**; the English one is a translation, for the English app and store pages.
Jeder Text liegt auf Deutsch (`.de.md`) und Englisch (`.en.md`) vor. **Der deutsche Text ist der, der gelten
würde**; der englische ist eine Übersetzung, für die englische App und Store-Seite.

| File / Datei | What it is / Was es ist |
|---|---|
| `privacy-policy.draft.de.md`, `.en.md` | Privacy policy, written from what the system really does (SRS, HLD). Ends with "Open points for the owner and the lawyer" (P-1 to P-23): placeholders, assumptions, and where the system may not match what a policy should promise / Datenschutzerklärung, aus dem, was das System wirklich tut; am Ende „Offene Punkte" |
| `impressum.draft.de.md`, `.en.md` | Skeleton of the legal notice for a private person in Austria: placeholders only, and which provisions are typically checked / Gerüst des Impressums: nur Platzhalter, und welche Vorschriften üblicherweise geprüft werden |
| `store-listing.draft.de.md`, `.en.md` | App Store and Google Play texts, age-rating reasoning, health disclaimer, screenshot list, answers for the privacy questionnaires / Store-Texte, Altersfreigabe, Gesundheitshinweis, Screenshots, Datenschutz-Fragebögen |

Placeholders look like `[[NAME OF THE CONTROLLER]]`. No real name, address, e-mail address or host name is
written in these files, and none may be added to the repository: the filled-in texts belong to the published
pages. [[OWNER: decide where the final texts live]]
Platzhalter sehen so aus: `[[NAME DES VERANTWORTLICHEN]]`.

## Before a release / Vor einer Veröffentlichung

1. **Review** of all texts by the owner and a lawyer — the consent texts in the app as well
   (`web/src/i18n/{de,en}.ts`, block `consent`, version `draft-2`). Issue **#40** (text reviews).
2. **Legal step** (HLD §10, step 11): decide which provisions apply, fill every placeholder, decide every open
   point P-1 to P-23 of the privacy policy. Issue **#56**.
3. **Data processing agreement** with the hosting provider (SRS LEG-02).
4. **Consent versions.** When the reviewed consent texts differ from `draft-2`, they need a new version in
   `web/src/app/consents.ts`, in both languages, in the server's settings, and new fingerprints in
   `consents.test.ts` (HLD §6.2 "Open points"). Decide how existing users consent again after a change
   (SRS OQ-13).
5. **Publish** the privacy policy and the Impressum at stable addresses [[URL OF THE PRIVACY POLICY]],
   [[URL OF THE IMPRESSUM]], and link them as below.
6. **Stores:** fill in the privacy questionnaires, the age rating and the health declarations from
   `store-listing.draft.*.md`, checked against the native apps as released.

## Where the app must link / Wo die App verlinken muss

SRS **LEG-01**: Impressum and privacy policy are reachable from the web and in the app.

| Place / Ort | What / Was | State today / Stand heute |
|---|---|---|
| Web app, registration screen (`/register`), next to the consent "I have read the privacy policy and I accept it" | Link to the privacy policy | The screen says "The privacy policy will be linked here before the app opens to everyone." (`register.privacyPending` in `web/src/i18n/en.ts`, „Die Datenschutzerklärung wird hier verlinkt, bevor die App für alle öffnet." in `de.ts`; HLD §6.2 "Open points") |
| Web app, every screen before signing in (login, registration, password reset) | Links to the privacy policy and the Impressum | Not built [[OWNER: e.g. a footer]] |
| Web app, signed in (e.g. "More" or the settings) | Links to the privacy policy and the Impressum | Not built |
| iPhone and Android apps: registration and settings | Links to the privacy policy and the Impressum | Apps not built (HLD §10, steps 9 and 10) |
| App Store and Google Play | Privacy policy URL (required by both stores) | See `store-listing.draft.*.md` |
| Onboarding and the milestone screen | Health disclaimer (LEG-04) | Milestone screen of the web app has it (HLD §6.2 "Health milestones"); the web app's onboarding has no disclaimer text in `web/src/i18n/en.ts` / `de.ts` today: to be added (a code change) |

Linking is a code change and is not part of these drafts.
Das Verlinken ist eine Codeänderung und gehört nicht zu diesen Entwürfen.
