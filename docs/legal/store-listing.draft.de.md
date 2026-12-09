# Store-Eintrag — Smoke Detector (ENTWURF, Deutsch)

> **Das ist ein Entwurf. Es ist keine Rechtsberatung und er ist nicht geprüft.**
> Geschrieben hat ihn ein KI-Assistent (Claude Code) aus den Projektdokumenten (`docs/SRS.md`,
> `docs/HLD.md`, `docs/BRAND.md`), nicht eine Anwältin, ein Anwalt oder eine Store-Fachperson. Owner und
> Anwältin/Anwalt prüfen ihn, bevor etwas eingereicht wird (Issues #40 und #56). Für die deutsche
> Store-Seite gilt diese Fassung; die englische (`store-listing.draft.en.md`) ist für die englische Seite,
> und wo beide das System beschreiben, müssen sie dasselbe sagen.
>
> Die iPhone- und die Android-App sind **noch nicht gebaut** (HLD §10, Schritte 9 und 10). Jeder Satz unten
> muss gegen die Apps, wie sie erscheinen, noch einmal geprüft werden. Die genannten Zeichengrenzen sind die,
> die der Verfasser kennt; in App Store Connect und der Play Console nachprüfen.
>
> `[[…]]` markiert einen Platzhalter oder eine offene Entscheidung.

---

## 1. Name und kurze Texte

| Feld | Text | Hinweise |
|---|---|---|
| App-Name (App Store, max. 30) | **Smoke Detector** | `BRAND.md` schlägt „Smoke Detector – Gemeinsam weniger rauchen" als Store-Titel vor; das sind 42 Zeichen, also kommt im App Store die zweite Hälfte in den Untertitel. Markenprüfung offen (SRS OQ-1) |
| Untertitel (App Store, max. 30) | **Gemeinsam weniger rauchen** | |
| Titel (Google Play, max. 30) | **Smoke Detector** | „Smoke Detector: weniger rauchen" wäre 31 Zeichen, eins zu viel. [[OWNER: andere Ergänzung bis 30 Zeichen?]] |
| Kurzbeschreibung (Google Play, max. 80) | **Weniger rauchen mit Freunden: faire Duelle, Ligen, Serien. Ohne Werbung.** | |
| Werbetext (App Store, max. 170) | **Weniger rauchen mit deinen Freunden: faire Duelle und Ligen, Serien und Abzeichen. Freunde sehen deine Ergebnisse, nie deine Einträge. Ohne Werbung, ohne Tracking.** | |
| Stichwörter (App Store, max. 100, mit Komma) | `rauchen aufhören,rauchstopp,zigaretten,vape,nichtraucher,freunde,challenge,duell,liga,serie` | 91 Zeichen. Name und Untertitel werden schon durchsucht und sind nicht wiederholt |
| Kategorie | Primär: Gesundheit und Fitness. [[OWNER: sekundär, z. B. Lifestyle]] | Siehe Abschnitt 4 zu den Regeln für Gesundheits-Apps |

## 2. Beschreibung (max. 4000)

> Weniger rauchen. Gemeinsam.
>
> Das ist Dex: ein Rauchmelder, der aufgehört hat zu nerven und angefangen hat anzufeuern. Jedes Mal, wenn
> du vorankommst, piept Dex vor Freude.
>
> **So geht's**
> • Eine Rauchpause mit zweimal Tippen eintragen: Zigarette, Selbstgedrehte, Zigarre, Pfeife, Shisha, Vape
>   oder Tabakerhitzer. Klappt auch ohne Verbindung.
> • Du bekommst ein Tageslimit, das mit dir sinkt. Weniger rauchen oder ganz aufhören: Ziel und Tempo
>   wählst du.
> • Am Ende des Tages checkst du ein. Ehrlich währt am längsten: Über dem Limit zu sein, bricht deine
>   Check-in-Serie nie.
> • Sammle XP, Level, Serien und Abzeichen.
>
> **Mit Freunden macht's mehr Spaß**
> • Füge Freunde mit deinem Einladungscode hinzu: Du entscheidest, wessen Anfrage du annimmst. Keine
>   öffentlichen Profile, keine Suche nach Fremden.
> • Fordere eine Freundin oder einen Freund zum Duell: eine Woche, einen Monat, 3 oder 6 Monate.
> • Oder tritt gegen alle deine Freunde in Wochen-, Monats-, Quartals- und Halbjahresligen an.
> • Fair für alle: Jede und jeder wird am eigenen Startwert gemessen. Es geht darum, wer am meisten
>   reduziert, nicht darum, wer von Anfang an am wenigsten raucht.
> • Feuere deine Freunde an oder stups sie zum Check-in an.
>
> **Deine Daten bleiben deine**
> • Freunde sehen Ergebnisse wie deine Reduktion in Prozent, deine Serien und Abzeichen, und in Ligen
>   und Duellen, welche deiner Tage eingecheckt und rauchfrei waren. Nie deine einzelnen Einträge, wie
>   viel du an einem Tag geraucht hast, oder dein Limit.
> • Keine Werbung. Keine Analyse-Werkzeuge. Kein Tracking. Deine Daten liegen in Deutschland.
> • Lade alle deine Daten herunter oder lösche sie, jederzeit in den Einstellungen.
>
> **Gesundheits-Meilensteine**
> Sieh, was Studien bei Menschen gefunden haben, die mit dem Rauchen aufgehört haben, von 20 Minuten bis
> 15 Jahre. Allgemeine Informationen, keine medizinische Beratung.
>
> Für Erwachsene (ab 18), die rauchen und weniger rauchen oder aufhören wollen.
>
> Smoke Detector ist kein Medizinprodukt. Die App gibt keine medizinische Beratung, Diagnose oder Therapie.
> [[OWNER: „Wenn du Hilfe beim Aufhören möchtest, sprich mit deiner Ärztin oder deinem Arzt." ergänzen —
> ein Vorschlag des Verfassers, nicht aus den Dokumenten]]

Quellen in den Dokumenten: zweimal Tippen und offline (SRS FR-LOG-01/02); Ziel und Tempo (FR-ACC-06,
FR-PLAN-01); Serie bricht nicht durch Überschreiten (FR-GAME-02); Duelle und Ligen (FR-COMP-01/06); am
eigenen Normalwert gemessen (SRS §1.3); Einladungscode, Annehmen, keine öffentlichen Profile oder Suche (FR-FRND-01, SRS §2.2, HLD §4.7); was Freunde
sehen (FR-FRND-03); keine Analyse, keine Tracker (NFR-07); Speicherung in Deutschland (NFR-08); Export und
Löschung (FR-ACC-07/08); Meilensteine (FR-GAME-09, Anhang C); nicht medizinisch (LEG-04).

> Hinweis: Der Punkt zu Freunden folgt dem Entwurf der Datenschutzerklärung, Abschnitt 5 (HLD §4.8, §4.9
> „Known limits"): Ligen zeigen rauchfreie Tage und Check-ins, die täglich angesehen jeden endgültigen Tag
> verraten; ein Duell zeigt eine Stufe je endgültigem Tag. Der Store-Text darf nicht mehr versprechen als die
> Datenschutzerklärung.

## 3. Neuigkeiten (erste Version)

> Erste Version. Dex ist bereit zum Anfeuern. 🎉

## 4. Altersfreigabe, Regeln für Gesundheits-Apps und der Hinweis

**Ziel: ab 18** (SRS LEG-05, §2.2: Minderjährige sind keine Nutzergruppe).

Begründung für die Fragebögen:

- Die ganze App dreht sich um Tabak- und Nikotinkonsum: Sie zeichnet Rauchen und Dampfen auf. Sie bewirbt
  das Rauchen nicht; sie hilft Erwachsenen, weniger zu rauchen (HLD §11, „Store review": „Frame as a
  reduction/quit aid, 18+ rating, no promotion of smoking").
- Fragen nach **Tabak-, Alkohol- oder Drogenkonsum oder Bezügen darauf** werden mit **ja** beantwortet
  (Bezüge auf Tabakkonsum, häufig). [[OWNER: die genaue Option im jeweiligen Fragebogen wählen]]
- Fragen nach **medizinischen oder Behandlungsinformationen**: Die App zeigt allgemeine
  Gesundheitsinformationen (Meilensteine, Quellen WHO und CDC) und keine Behandlungsratschläge.
  [[OWNER: Option wählen]]
- Kein Text von Nutzern, kein Chat, keine Freitext-Nachrichten (SRS §6: Chat außerhalb des Umfangs;
  FR-SOC-02 nur vorgegebene Reaktionen), keine öffentlichen Profile, keine Suche nach Fremden (Freunde nur über Einladungscode und Annehmen).
- Keine Käufe, keine Werbung, kein Glücksspiel (SRS §6: Bezahlung außerhalb des Umfangs).
- Wo der Fragebogen eine niedrigere Freigabe als 18 ergibt, das höhere Alter setzen, wo der Store es
  erlaubt (Google Play: Zielgruppe nur „18 und älter"). [[OWNER: in beiden Konsolen bestätigen]]

**Regeln für Gesundheits-Apps (LEG-05).** Google Play verlangt eine Erklärung für Gesundheits-Apps, und der App
Store prüft Gesundheitsaussagen. Die App macht **keine** medizinischen Aussagen: keine Diagnose, keine
Therapie, kein versprochenes Ergebnis. [[OWNER/ANWÄLTIN/ANWALT: die Erklärungen ausfüllen, wenn es die Apps
gibt]]

**Gesundheitshinweis (LEG-04)** — in der Beschreibung (oben) und auf dem Meilenstein-Bildschirm der App.
LEG-04 verlangt ihn auch im Onboarding: Das Onboarding der Web-App hat noch keinen; er wird vor der
Veröffentlichung ergänzt (eine Codeänderung), und die Apps brauchen ihn dort ebenso. Bis dahin nicht
behaupten, dass er im Onboarding steht.

> Das sind allgemeine Informationen, kein medizinischer Rat. Sie sagen nichts über deine eigene
> Gesundheit. Smoke Detector ist kein Medizinprodukt.

(Die ersten zwei Sätze sind der Text des Meilenstein-Bildschirms der Web-App, `web/src/i18n/de.ts`, `disclaimer`;
HLD §6.2 „Health milestones".)

## 5. Screenshots, die zu machen sind

Mit Demo-Konten und erfundenen Namen, nie mit echten Menschen. Keine Zigaretten, Aschenbecher oder Rauch in
den Bildern (`BRAND.md`). Es gibt noch keine Grafik für Dex (HLD §6.2 „Open points"): Die Screenshots warten
darauf. [[OWNER: Größen je Geräteklasse in jedem Store]]

| # | Bildschirm (Route in der Web-App, HLD §6.2) | Was er zeigen soll |
|---|---|---|
| 1 | Übersicht (`/`) | Das große „+1", die heutige Anzahl gegen das Limit, was übrig ist |
| 2 | Übersicht nach einem Check-in | Die Feier: „Fertig für heute", Serie verlängert |
| 3 | Onboarding (`/onboarding`) | Ziel (weniger rauchen / aufhören) und Tempo |
| 4 | Freunde (`/friends`) | Freundesliste mit Leveln, Serien, Abzeichen — keine Anzahlen |
| 5 | Duell (`/duels`) | Ein laufendes Duell: wer vorne liegt, die Tage als Stufen |
| 6 | Ligen (`/leagues`) | Die Wochenliga, vorne / hinten |
| 7 | Fortschritt: Abzeichen | Bekommene und noch offene Abzeichen |
| 8 | Fortschritt: Gesundheits-Meilensteine | Meilensteine **mit sichtbarem Hinweis und Quellen** |
| 9 | Feed | Erfolge der Freunde mit Reaktionen |
| 10 | Einstellungen | „Was Freunde sehen" und „Deine Daten" (herunterladen, löschen) |

## 6. Datenschutz-Fragebögen (App Store „App-Datenschutz", Google Play „Datensicherheit")

Abgeleitet aus dem Entwurf der Datenschutzerklärung (`privacy-policy.draft.de.md`). Die Antworten sind gegen die
erschienenen Apps zu prüfen; vor allem ändert ein Absturzbericht-Werkzeug oder ein später hinzugefügtes SDK sie.

**Allgemein:**

| Frage | Antwort | Quelle |
|---|---|---|
| Werden Daten zum Tracking genutzt (über Apps oder Websites anderer Firmen hinweg)? | **Nein** | NFR-07 |
| Werden Daten verkauft oder für Werbung genutzt? | **Nein** | NFR-07, SRS §6 |
| Analyse? | **Nein** | NFR-07 |
| Werden Daten bei der Übertragung verschlüsselt? | **Ja** (nur HTTPS) | NFR-05 |
| Können Nutzer die Löschung verlangen? | **Ja**, in der App (Einstellungen → Konto löschen), sofort | FR-ACC-08 |
| Web-Adresse für Löschanfragen (Google Play verlangt eine) | [[URL: z. B. die Einstellungsseite der Web-App oder eine Seite, die es erklärt]] | — |
| Adresse der Datenschutzerklärung | [[URL DER DATENSCHUTZERKLÄRUNG]] | LEG-01 |

**Erhobene Datenarten** (alle mit dem Konto verknüpft, keine zum Tracking):

| Daten | App-Store-Kategorie | Google-Play-Kategorie | Zweck | Pflicht? |
|---|---|---|---|---|
| E-Mail-Adresse | Kontaktinformationen → E-Mail-Adresse | Personenbezogene Daten → E-Mail-Adresse | App-Funktionalität, Kontoverwaltung; Sicherheit (Begrenzungen) | Pflicht |
| Anzeigename | Kontaktinformationen → Name [[oder „Andere Nutzerinhalte": es ist ein Spitzname, entscheiden]] | Personenbezogene Daten → Name | App-Funktionalität (für Freunde sichtbar) | Pflicht |
| Kontokennung | Kennungen → Nutzer-ID | Personenbezogene Daten → Nutzer-IDs | App-Funktionalität | Pflicht |
| Einträge, Plan, Normalwert, Fortschritt, Gesundheits-Meilensteine | Gesundheit und Fitness → Gesundheit | Gesundheit und Fitness → Gesundheitsinformationen | App-Funktionalität | Pflicht (Zweck der App) |
| Freunde, Reaktionen, Anstupser, Duelle | Nutzerinhalte → Andere Nutzerinhalte [[entscheiden]] | App-Aktivitäten → Andere von Nutzern erstellte Inhalte / Andere Aktionen [[entscheiden]] | App-Funktionalität | Freiwillig (die App geht ohne Freunde) |
| Push-Token, Geräte-Kennung der App | Kennungen → Geräte-ID [[entscheiden: keine Werbekennungen]] | Geräte- oder andere IDs | App-Funktionalität (Benachrichtigungen) | Freiwillig (nur mit Benachrichtigungen) |
| Zeitzone | [[entscheiden: nach Lesart des Verfassers kein Standort; siehe Datenschutzerklärung, offener Punkt P-14]] | [[entscheiden]] | App-Funktionalität (lokale Tage) | Pflicht |
| IP-Adresse (nur als Hash mit Schlüssel in Begrenzungszählern, 2 Tage) | [[entscheiden]] | [[entscheiden: Betrugsprävention, Sicherheit]] | Sicherheit | — |
| Absturz- oder Diagnosedaten | **Nicht erhoben** [[für die Apps erneut prüfen]] | **Nicht erhoben** [[erneut prüfen]] | — | — |
| Standort, Kontakte, Fotos, Browserverlauf, Käufe | **Nicht erhoben** | **Nicht erhoben** | — | — |

**Weitergabe an Dritte (im Sinn von Google Play):** Die Push-Dienste (Apple, Google, Browser-Hersteller)
stellen Benachrichtigungen in unserem Auftrag zu; der Hosting-Anbieter speichert die Daten als
Auftragsverarbeiter. Nach Lesart des Verfassers sind das Dienstleister, keine „Weitergabe".
[[ANWÄLTIN/ANWALT/OWNER: nach den Definitionen jedes Stores bestätigen]]

> Hinweis: Freunde sehen Zusammenfassungen der Gesundheitsdaten (FR-FRND-03). Ob ein Store das als
> „Weitergabe" zählt (es geschieht auf eigenen Wunsch, durch das Hinzufügen von Freunden), ist zu entscheiden.

## 7. Weitere Anforderungen der Stores

- **Angaben zum Entwickler / Anbieter** im Store: [[NAME]], [[KONTAKT-E-MAIL]], [[ANSCHRIFT, falls Händler]].
  Beide Stores fragen, ob der Anbieter **Händler** („Trader") nach dem Digital Services Act der EU ist; bei
  einem Händler werden Anschrift, Telefon und E-Mail öffentlich gezeigt. [[ENTSCHEIDUNG mit der
  Anwältin/dem Anwalt — siehe `impressum.draft.de.md`]]
- **Support-URL** (App Store): [[URL]]. **Marketing-URL** (freiwillig): [[URL]].
- **Mit Apple anmelden** ist nicht nötig, solange es keine Anmeldung über soziale Konten gibt (SRS §6).
- **Prüfkonto** für die App-Prüfung: [[Demo-Konto mit Plan, Freunden und laufendem Duell; nie echte Daten]].
- **Entwicklerkonten** werden erst nach der Entwicklung bezahlt (SRS OQ-4, HLD §11).
