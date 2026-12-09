# Datenschutzerklärung — Smoke Detector (ENTWURF)

> **Das ist ein Entwurf. Es ist keine Rechtsberatung und er ist nicht geprüft.**
> Geschrieben hat ihn ein KI-Assistent (Claude Code) aus den Entwurfsdokumenten des Projekts
> (`docs/SRS.md`, `docs/HLD.md`), nicht eine Anwältin oder ein Anwalt. Er darf nicht veröffentlicht
> werden, bevor der Owner und eine Anwältin oder ein Anwalt ihn geprüft und geändert haben (Issues #40
> und #56). Nichts hier behauptet, dass er dem Gesetz genügt.
> Diese **deutsche** Fassung ist die, die gelten würde; die englische (`privacy-policy.draft.en.md`) ist
> eine Übersetzung.
>
> `[[…]]` markiert einen Platzhalter: eine Angabe, die der Verfasser nicht kennt, oder eine Entscheidung,
> die nicht getroffen ist. Zeilen mit `> Hinweis:` sind für Owner und Anwältin/Anwalt und werden vor der
> Veröffentlichung entfernt. Der Abschnitt „Offene Punkte für Owner und Anwältin/Anwalt" am Ende gehört
> nicht zur Erklärung.
>
> Hinweis: Die App spricht ihre Nutzer mit „du" an (`docs/BRAND.md`). Ob die Datenschutzerklärung das
> ebenso tun soll, entscheidet der Owner.

**Version:** [[VERSION DIESER ERKLÄRUNG, z. B. 1]] · **Gültig ab:** [[DATUM]]
**Gehört zu den Einwilligungstexten der Version:** [[EINWILLIGUNGSVERSION, heute `draft-2`]]

---

## 1. Wer verantwortlich ist

Verantwortlich für die Verarbeitung deiner Daten (Verantwortlicher, Art. 4 Z 7 DSGVO):

[[NAME DES VERANTWORTLICHEN]]
[[POSTANSCHRIFT DES VERANTWORTLICHEN]]
E-Mail für Datenschutzfragen: [[E-MAIL-ADRESSE FÜR DATENSCHUTZANFRAGEN]]

> Hinweis: Ob eine Datenschutzbeauftragte oder ein Datenschutzbeauftragter zu benennen ist (Art. 37
> DSGVO), entscheidet die Anwältin oder der Anwalt. Falls ja: [[NAME UND KONTAKT DER/DES
> DATENSCHUTZBEAUFTRAGTEN]].

## 2. Das Wichtigste in Kürze

- Smoke Detector ist eine App für Erwachsene (ab 18), die weniger rauchen wollen, allein und gegen Freunde.
- Was du über dein Rauchen einträgst, sind **Gesundheitsdaten**. Wir verarbeiten sie nur, weil du
  ausdrücklich eingewilligt hast, und nur, um die App für dich zu betreiben.
- Deine Freunde sehen **Ergebnisse** (Reduktion in Prozent, Serien, Level, XP, Abzeichen und, soweit
  deine Einstellung es erlaubt, Gesundheits-Meilensteine) und in Liga und Duell manches pro Tag: ob ein
  endgültiger Tag eingecheckt und ob er rauchfrei war. Sie sehen nie deine einzelnen Einträge, die Zahl der
  Rauchpausen eines Tages, dein Tageslimit oder deinen Normalwert. Abschnitt 5 sagt genau, was sie sehen und
  was sie trotzdem herausfinden können.
- Alles wird bei unserem Hosting-Anbieter in Deutschland gespeichert. Es gibt keine Werbung, keine
  Analyse-Werkzeuge und kein Tracking.
- Du kannst in den Einstellungen deine Daten herunterladen und dein Konto löschen. Das Löschen wirkt sofort
  und ist zugleich der Widerruf deiner Einwilligung (Abschnitt 12 nennt die Fälle, in denen es bis zu einer
  Stunde gesperrt sein kann).

## 3. Was die App tut, in einem Absatz

Du trägst jede Rauchpause ein (Zigarette, Selbstgedrehte, Zigarre oder Zigarillo, Pfeife, Shisha, Vape,
Tabakerhitzer oder „anderes"). Die App gibt dir ein Tageslimit, das mit der Zeit sinkt, belohnt Check-ins
mit XP, Serien, Leveln und Abzeichen und zeigt allgemeine Gesundheits-Meilensteine. Freunde fügst du über
einen Einladungscode hinzu; du kannst eine Freundin oder einen Freund zum Duell fordern oder dich in einer
Liga mit allen Freunden vergleichen. Alle Regeln werden auf unserem Server berechnet; die Apps zeigen die
Ergebnisse.

## 4. Was wir verarbeiten, wozu und auf welcher Rechtsgrundlage

### 4.1 Dein Konto

| Daten | Wozu |
|---|---|
| E-Mail-Adresse (in Kleinbuchstaben gespeichert) | Anmeldung, Bestätigung der Adresse, Zurücksetzen des Passworts |
| Passwort | Anmeldung. Wir speichern nur einen Hash (Argon2id), nie das Passwort selbst |
| Anzeigename, Avatar (eines der vorgegebenen Bilder), Sprache, Zeitzone | Für dich und deine Freunde sichtbar (Name und Avatar); Sprache für Texte und Mails; Zeitzone, weil jeder „Tag" der App dein lokaler Tag ist |
| Wann du dich registriert und wann du die Adresse bestätigt hast | Betrieb des Kontos; eine unbestätigte Registrierung verfällt |

**Rechtsgrundlage:** Art. 6 Abs. 1 lit. b DSGVO (Erfüllung des Vertrags: die Nutzung der App).

**Nie bestätigte Registrierung:** Deine Registrierung muss innerhalb von 24 Stunden nach dem neuesten Link
über den Link in der Mail bestätigt werden. Sonst wird sie gelöscht, mit ihren wartenden Mails.

### 4.2 Deine Einwilligungen

Bei der Registrierung bestätigst du (a), dass du mindestens 18 bist, (b) deine ausdrückliche Einwilligung
in die Verarbeitung deiner Rauchdaten (Art. 9 DSGVO) und (c), dass du diese Erklärung gelesen hast. Für
jede speichern wir, welche Einwilligung es war, die **Version des Textes**, der dir gezeigt wurde, und den
Zeitpunkt.

**Rechtsgrundlage:** Art. 6 Abs. 1 lit. c in Verbindung mit Art. 7 Abs. 1 DSGVO (wir müssen nachweisen
können, dass du eingewilligt hast).

> Hinweis: Diese Nachweise werden mit dem Konto gelöscht (Abschnitt 9). Siehe offener Punkt P-4.

### 4.3 Deine Rauchdaten (Gesundheitsdaten)

| Daten | Wozu |
|---|---|
| Jeder Eintrag: Zeitpunkt, Produktart, Anzahl (1 bis 50), wann er gespeichert und zuletzt geändert wurde; ein gelöschter Eintrag bleibt als „gelöscht" gespeichert | Der Kern der App: deine Anzahl, dein Limit, deine Serien und Ergebnisse |
| Deine Tage: Anzahl des Tages, ob und wann du eingecheckt hast; sobald der Tag endgültig ist (48 Stunden nach seinem Ende): Limit, XP und die Ereignisse des Tages | Tageslimit, Check-in, Serien, XP |
| Dein Plan: Startwert pro Tag (1 bis 80), Ziel (weniger rauchen oder aufhören), Zielwert, Tempo, übliches Produkt, Startdatum und, wenn du ihn nennst, der Tag deiner letzten Rauchpause vor dem Start | Dein Tageslimit und die Gesundheits-Meilensteine |
| Verlauf deines Normalwerts (mit den Zahlen, aus denen er berechnet wurde), deines Plans und deiner Zeitzone | Damit jeder vergangene Tag genau nachgerechnet werden kann und sich nachträglich nichts ändert |
| Fortschritt: Serien, Serienschutz, XP (mit einem Verzeichnis jeder Vergabe), Level, Abzeichen (mit dem Zeitpunkt der Vergabe), erreichte Gesundheits-Meilensteine | Spielelemente |
| Ergebnisse von Duellen und Ligen (je Seite: eingefrorener Normalwert, genaue Summen, rauchfreie Tage, Check-ins, XP; Rang in einer Liga) | Wettbewerbe |

Daten über das Rauchen sind Gesundheitsdaten (Art. 9 Abs. 1 DSGVO).

**Rechtsgrundlage:** deine ausdrückliche Einwilligung, Art. 9 Abs. 2 lit. a und Art. 6 Abs. 1 lit. a
DSGVO. Ohne diese Einwilligung kann die App nicht genutzt werden.

**Berichtigungen:** Einen Eintrag kannst du nur ändern oder löschen, solange sein Tag offen ist (48 Stunden
nach der lokalen Mitternacht, mit der der Tag endet). Danach ist der Tag endgültig und kann von niemandem
mehr geändert werden, auch nicht von uns, weil Duelle und Ligen daraus gewertet werden.

### 4.4 Einstellungen

Was Freunde von deinen Gesundheits-Meilensteinen sehen (ab zwei Wochen — die Voreinstellung —, keine oder
alle), ob deine Erfolge im Feed deiner Freunde erscheinen (voreingestellt: ja), und deine
Benachrichtigungseinstellungen (welche Arten, Erinnerungszeit, Ruhezeiten). **Rechtsgrundlage:** Art. 6
Abs. 1 lit. b DSGVO.

### 4.5 Freunde, Duelle, Ligen, Feed, Reaktionen und Anstupser

| Daten | Wozu |
|---|---|
| Dein Einladungscode | Andere können dir damit eine Freundschaftsanfrage schicken. Du kannst ihn jederzeit ersetzen |
| Freundschaften und Anfragen (wer wen gefragt hat, wann, wann angenommen), Sperren, die du gesetzt hast | Freundesliste |
| Duelle (wer wen gefordert hat, Dauer, Status, Daten, Ergebnis) | Duelle |
| Feed-Einträge über dich (Level erreicht, Abzeichen bekommen, Duell gewonnen oder unentschieden, Gesundheits-Meilenstein erreicht) | Aktivitäts-Feed |
| Reaktionen (eine von drei vorgegebenen, wer sie geschickt hat, auf welchen Eintrag, wann) | Reaktionen |
| Anstupser (wer wen an welchem Tag angestupst hat, ob er zugestellt wurde) | Anstupser |
| Liga-Stand gegenüber jeder Freundin und jedem Freund in der Woche (nur, ob sie vorne lagen und ob du benachrichtigt wurdest) | Die Benachrichtigung „in der Liga überholt" |

**Rechtsgrundlage:** Art. 6 Abs. 1 lit. b DSGVO; soweit das Gezeigte aus deinen Rauchdaten berechnet ist
(Ergebnisse, Abzeichen, Gesundheits-Meilensteine), deine ausdrückliche Einwilligung nach Art. 9 Abs. 2
lit. a DSGVO, deren Text nennt, was Freunde sehen.

## 5. Was deine Freunde sehen — und was nicht

**Wer deine Freundin oder dein Freund werden kann.** Wer deinen Einladungscode (oder -link) hat, kann dir
eine Anfrage schicken; du entscheidest, ob du sie annimmst. Es gibt keine öffentlichen Profile und keine
Suche nach Nutzern. Du kannst deinen Code jederzeit ersetzen; der alte gilt dann sofort nicht mehr.

**Wer dir eine offene Freundschaftsanfrage geschickt hat** (oder umgekehrt), sieht deinen Anzeigenamen und
deinen Avatar, sonst nichts.

**Deine Freunde sehen:** Anzeigename, Avatar, Level, XP (auch die XP der laufenden Woche), deine zwei Serien
(aktuelle und längste), seit wann ihr befreundet seid, welche Abzeichen du hast (nicht, wann du sie bekommen
hast), die Gesundheits-Meilensteine, die deine Einstellung erlaubt (welche du irgendwann erreicht hast, ohne
Zeitpunkt), und deine Feed-Einträge, wenn du sie nicht ausgeschaltet hast.

**In einer Liga** sehen deine Freunde für den laufenden Zeitraum: ob du vor ihnen, gleichauf oder hinter
ihnen liegst, und die Zahl deiner rauchfreien Tage, Check-ins und gezählten Tage. Wenn der Zeitraum
endgültig ist: deinen Rang und, für ein Ergebnis über mindestens 7 Tage, deine Reduktion in ganzen Prozent.

**In einem Duell** sieht dein Gegenüber für deine endgültigen Tage: deine rauchfreien Tage, Check-ins und
gezählten Tage und für jeden Tag eine von vier Stufen (rauchfrei, deutlich unter dem Normalwert, darunter,
nicht darunter). Während das Duell läuft: wer vorne liegt. Wenn es entschieden ist: die Reduktion beider
Seiten in ganzen Prozent.

**Reaktionen und Anstupser.** Reagiert eine Freundin oder ein Freund auf einen deiner Feed-Einträge, siehst
du, wer mit welcher Reaktion reagiert hat; sonst niemand. Reagierst du, siehst du deine eigene Reaktion, und
wem der Eintrag gehört, sieht deinen Namen, Avatar und deine Reaktion. Stupst du jemanden an, sieht die
Person deinen Namen und Avatar (bis sie an dem Tag eincheckt), aber nur, wenn sie noch nicht eingecheckt
hatte; dir wird nicht gesagt, ob er zugestellt wurde.

**Niemand sieht** deine einzelnen Einträge, die Zahl der Rauchpausen eines Tages, dein Tageslimit, deinen
Normalwert, deinen Serienschutz, deine Zeitzone oder die Uhrzeit eines Eintrags. Freunde sehen nur Tage,
die endgültig (zwei Tage alt) sind.

**Manche Angaben gelten aber pro Tag.** Ein rauchfreier Tag ist ein Tag ohne Rauchpause; die Angaben oben
sind also nicht nur Summen:

- Eine Liga zeigt deine rauchfreien Tage und Check-ins des laufenden Zeitraums. Wer täglich hinschaut, kann
  für jeden deiner endgültigen Tage sagen, ob du eingecheckt hast und ob er rauchfrei war.
- In einem Duell sieht dein Gegenüber die Stufe jedes deiner endgültigen Tage (siehe oben), auch „rauchfrei".

**Was Freunde trotzdem herausfinden können.** Wir haben die App so gebaut, dass Freunde die Zahl der
Rauchpausen deiner Tage nicht berechnen können. Manches kann aber herausfinden, wer genau und oft hinschaut:

- Ein endgültiger Prozentwert grenzt ein, wie hoch dein Normalwert sein kann, ohne ihn festzulegen.
- „Vorne, gleichauf oder hinten" ist ein Vergleich pro endgültigem Tag. Wer wochenlang erfundene eigene Werte
  einträgt und jeweils zwei Tage auf die Antwort wartet, kann deine Reduktion einer Woche auf etwa eine
  Rauchpause genau eingrenzen.
- Ein Gesundheits-Meilenstein, der neu erscheint, verrät ungefähr, wann du zuletzt geraucht hast (zum
  Beispiel erscheint „2 Wochen" etwa 14 Tage danach). In den Einstellungen kannst du „keine" wählen.
- Einträge im Feed erscheinen etwa zwei Tage nach dem Tag, um den es geht.
- Wenn du eine Reaktion schickst, steigen deine XP sofort um 2; Freunde können sehen, dass du gerade auf
  etwas reagiert hast (nicht worauf).
- Dass du eine Einstellung geändert hast, kann auffallen (zum Beispiel eine Meilensteinliste, die leer wird).

## 6. Benachrichtigungen

Wenn du auf einem Gerät Benachrichtigungen erlaubst (die Erlaubnis des Betriebssystems oder Browsers ist die
Zustimmung), meldet die App dieses Gerät bei unserem Server an. Wir speichern: eine Geräte-Kennung, die die
App erzeugt (sie bezeichnet die Installation, nicht dich), die Plattform (iOS, Android, Web), das Push-Token
oder das Web-Push-Abonnement und wann es angemeldet und aktualisiert wurde. Höchstens 10 Geräte pro Konto.

Ein Gerät wird entfernt, wenn du dich darauf abmeldest oder dort Benachrichtigungen ausschaltest, wenn der
Push-Dienst es als nicht mehr vorhanden meldet, wenn ein 11. Gerät es ersetzt und wenn du dein Konto löschst.
Es wird **nicht** entfernt, wenn eine Sitzung von selbst endet (abgelaufen, oder das Passwort wurde
zurückgesetzt): In der Web-App bleibt es angemeldet, bis ein Push daran scheitert, und der Browser kann
Benachrichtigungen dieses Kontos zeigen, bis die App dort wieder gestartet wird. [[FÜR DIE iPHONE- UND
ANDROID-APP ZU BESTÄTIGEN, sie sind noch nicht gebaut.]]

**Arten von Benachrichtigungen:** tägliche Check-in-Erinnerung, Serie in Gefahr (kein Check-in bis 21:00),
Duell-Einladung, -Start und -Ergebnis, in der Liga überholt, Reaktion erhalten, Anstupser erhalten,
Abzeichen bekommen. Jede Art lässt sich ausschalten; Ruhezeiten (voreingestellt 22:00 bis 08:00) halten
alles außer der Check-in-Erinnerung zurück.

**Was eine Benachrichtigung enthält:** einen kurzen Titel und einen Satz in deiner Sprache, die Art der
Benachrichtigung und, wo nötig, die interne Kennung der Freundin oder des Freundes und des Duells, um das es
geht (damit die App den richtigen Bildschirm öffnet). Der Text kann den Anzeigenamen einer Freundin oder
eines Freundes enthalten („Anna hat dich angefeuert"). Er enthält nie eine Anzahl, ein Limit, die Uhrzeit
eines Eintrags, einen Gesundheits-Meilenstein oder den Namen eines Abzeichens.

**Push-Dienste:** Zugestellt werden Benachrichtigungen über den Push-Dienst der Plattform: Apple Push
Notification service (APNs) für iPhones, Google Firebase Cloud Messaging (FCM) für Android und den
Push-Dienst des Herstellers deines Browsers im Web. Diese Dienste erhalten das Token deines Geräts und die
Benachrichtigung. APNs und FCM können Titel, Text und Kennungen lesen. Eine Web-Push-Nachricht ist für
deinen Browser verschlüsselt; der Push-Dienst des Browsers sieht die Nachricht, aber nicht ihren Inhalt.

> Hinweis: Diese Anbieter verarbeiten Daten möglicherweise außerhalb der EU. Siehe offener Punkt P-6.

**Wartende Benachrichtigungen** liegen in einer Warteschlange, bis sie gesendet sind oder sich nicht mehr
lohnen (spätestens: Ende deines lokalen Tages bei Erinnerungen und Anstupsern; 24 Stunden bei Duell-Start
und -Ergebnis, Liga, Reaktion und Abzeichen; Ende der 72 Stunden bei einer Duell-Einladung). Außerdem
merken wir uns 2 bis 3 Tage lang, welche täglichen Erinnerungen erledigt sind, damit du jede nur einmal am
Tag bekommst.

**Rechtsgrundlage:** Art. 6 Abs. 1 lit. b DSGVO. [[ANWÄLTIN/ANWALT: bestätigen; eventuell Art. 6 Abs. 1
lit. a, da die Erlaubnis des Betriebssystems die Zustimmung ist.]]

## 7. E-Mails

Wir schicken nur drei Arten von Mails: den Bestätigungslink nach der Registrierung, „Du hast schon ein Konto"
(wenn sich jemand noch einmal mit deiner Adresse registriert) und den Link zum Zurücksetzen des Passworts.
Keinen Newsletter und keine Werbung. Eine Mail enthält nie Text, den eine Nutzerin oder ein Nutzer
eingegeben hat.

Eine Mail wird zuerst in eine Warteschlange gelegt (Empfänger, Art der Mail, Sprache, der Link
verschlüsselt) und von einem Hintergrundprozess gesendet, normalerweise innerhalb von ein bis zwei Minuten.
Sie wird gelöscht, sobald der Mailserver sie übernommen hat. Eine Mail, die nicht zugestellt werden kann,
wird erneut versucht, solange ihr Link gilt (24 Stunden für die Bestätigung, 1 Stunde für das Zurücksetzen),
und dann gelöscht; nichts wartet länger als 24 Stunden.

Die Mail geht über den Mailserver unseres Hosting-Anbieters [[BESTÄTIGEN: Mailserver des Hosting-Anbieters,
HLD §2 „IONOS SMTP"]] und dann zum Mail-Anbieter deiner Adresse.

**Rechtsgrundlage:** Art. 6 Abs. 1 lit. b DSGVO.

## 8. Sicherheit, Sitzungen und Server-Protokolle

**Sitzungen.** Wenn du dich anmeldest, entsteht eine Sitzung für dieses Gerät: Wir speichern nur Hashes ihres
Geheimnisses, eine Gerätebezeichnung, wann sie entstand, zuletzt erneuert wurde und wann sie abläuft. Eine
Sitzung läuft 60 Tage nach ihrer letzten Erneuerung ab (die App erneuert sie, während du sie nutzt).
Höchstens 20 Sitzungen pro Konto. Links in Mails (Bestätigung, Zurücksetzen) werden als Hash mit ihrem
Ablauf gespeichert und, bei der Bestätigung, mit der Zahl der damit eingegebenen falschen Passwörter.

**Schutz vor Missbrauch (Begrenzungen).** Um das Erraten von Passwörtern und Mail-Fluten zu verhindern,
zählen wir Versuche pro E-Mail-Adresse, pro Konto und pro Client-Adresse (deine IP-Adresse; bei IPv6 das
/64-Netz). Wir speichern nicht die Adresse selbst, nur einen mit einem Schlüssel gebildeten Hash davon, mit
dem Zeitfenster und der Zahl der Versuche. Das geschieht auch für Adressen, zu denen es kein Konto gibt.
Diese Zähler werden nach 2 Tagen gelöscht. Wenn du dein Konto löschst, werden die Zähler deiner
E-Mail-Adresse und deines Kontos gleich danach gelöscht; scheitert dieser Schritt, entfernt sie die
Bereinigung nach 2 Tagen. Zähler einer Client-Adresse allein (über alle E-Mail-Adressen) gehören nicht dir
allein und bleiben, bis die 2 Tage um sind. Die Zähler sind nicht in deinem Datenexport (Abschnitt 12).

**Server-Protokolle.** Unsere Anwendung schreibt eine Protokolldatei. Die meisten Zeilen sind so gebaut, dass
sie weder Personen noch E-Mail-Adressen noch Links nennen. Eine Ausnahme: Scheitert eine Anfrage an einem
unerwarteten Serverfehler, enthält die Protokollzeile die Fehlermeldung, wie die Software sie erzeugt hat, mit
Methode und Pfad der Anfrage (nie ihre Query-Parameter oder die Argumente der Aufrufe). Eine solche Meldung
kann Daten der Anfrage enthalten, zum Beispiel einen Wert, den die Datenbank abgelehnt hat. Der Webserver unseres Hosting-Anbieters schreibt außerdem
ein Zugriffsprotokoll, das in der Regel die IP-Adresse, den Zeitpunkt und die aufgerufene Adresse enthält;
die Adresse einer Seite, die aus einem Mail-Link geöffnet wird, enthält den Einmal-Code dieses Links.

**Wie lange Protokolle aufbewahrt werden:** [[NICHT ENTSCHIEDEN: Anwendungsprotokoll und
Zugriffsprotokoll des Webservers, siehe offener Punkt P-2]].

**Rechtsgrundlage:** Art. 6 Abs. 1 lit. f DSGVO. Unser berechtigtes Interesse ist die Sicherheit des
Dienstes und deines Kontos.

## 9. Wie lange wir deine Daten speichern

| Daten | Wie lange |
|---|---|
| Konto, Rauchdaten, Plan, Fortschritt, Freunde, Feed, Reaktionen, Anstupser, Einstellungen, Geräte, Einwilligungen | Solange dein Konto besteht. Sofort gelöscht, wenn du das Konto löschst |
| Einträge | Solange dein Konto besteht (nötig für Wettbewerbe bis zu 6 Monaten) [[NICHT ENTSCHIEDEN: geplantes Zusammenfassen von Einträgen, die älter als 12 Monate sind, zu Tagessummen, HLD §11]] |
| Nie bestätigte Registrierung | 24 Stunden nach ihrem neuesten Bestätigungslink |
| Sitzungen (Anmeldung) | Bis zur Abmeldung, zum Ablauf 60 Tage nach der letzten Erneuerung oder bis zum Zurücksetzen des Passworts; beendete Sitzungen löscht eine regelmäßige Bereinigung [[NICHT ENTSCHIEDEN: genaue Frist]] |
| Links in Mails | Bestätigung 24 Stunden, Zurücksetzen 1 Stunde; danach entfernt sie die Bereinigung [[NICHT ENTSCHIEDEN: genaue Frist]] |
| Wartende Mails | Bis der Mailserver sie übernimmt; höchstens 24 Stunden |
| Wartende Benachrichtigungen | Bis zum Senden, höchstens bis zum Ende des lokalen Tages / 24 Stunden / 72 Stunden (Abschnitt 6) |
| Zähler der Begrenzungen | 2 Tage; die deiner E-Mail-Adresse und deines Kontos auch gleich nach einer Löschung (Abschnitt 8) |
| Anmeldung eines Geräts für Benachrichtigungen | Bis du dich auf dem Gerät abmeldest, Benachrichtigungen ausschaltest, der Push-Dienst das Gerät als nicht mehr vorhanden meldet, ein 11. Gerät es ersetzt oder du das Konto löschst (nicht, wenn eine Sitzung von selbst endet, Abschnitt 6) |
| Server-Protokolle | [[NICHT ENTSCHIEDEN]] |
| Sicherungen der Datenbank beim Hosting-Anbieter | [[UNBEKANNT — siehe offener Punkt P-1]] |

**Wenn du dein Konto löschst,** wird alles, was über dich gespeichert ist, sofort in einem Schritt gelöscht,
und alle deine Sitzungen enden. Was bei anderen bleibt: Wer gegen dich Duelle hatte, behält sie in der
Liste (ein laufendes endet als „aufgegeben", ohne Sieger), ohne deinen Namen und ohne deine Zahlen;
vorgeschlagene Duelle werden gelöscht; der Liga-Rang einer Freundin oder eines
Freundes aus einem vergangenen Zeitraum wird nicht neu berechnet.

## 10. Was auf deinem Gerät gespeichert wird

**Web-App** (im Browser):

| Was | Wo | Wozu | Wann es verschwindet |
|---|---|---|---|
| Anmeldesitzung (Erneuerungs-Token) | Cookie, `HttpOnly`, `Secure`, `SameSite=Strict`, nur für den Anmeldepfad | Angemeldet bleiben | Abmeldung, oder 60 Tage nach der letzten Erneuerung |
| Zugriffs-Token | Nur im Speicher der Seite | Anfragen an den Server | Beim Schließen der Seite; 15 Minuten gültig |
| Dein Logbuch: noch nicht gesendete Einträge, vom Server abgelehnte Einträge (mit Grund), die Kennungen gesendeter Einträge | IndexedDB, eine Datenbank pro Konto | Eintragen ohne Verbindung | Abmeldung hier, Kontolöschung hier |
| Kennung des Kontos, das hier zuletzt angemeldet war | `localStorage` (`smoke-detector.last-account`) | Eintragen, wenn die App ohne Verbindung startet | Wenn die Sitzung hier endet |
| Zuletzt eingetragenes Produkt | `localStorage` (ein Schlüssel pro Konto) | Die „+1"-Taste | Abmeldung hier, Kontolöschung hier |
| Auf diesem Gerät schon gefeierte Abzeichen | `localStorage` (ein Schlüssel pro Konto) | Jedes Abzeichen einmal feiern | Abmeldung hier, Kontolöschung hier |
| Vermerk, dass eine Abmeldung dem Server noch mitgeteilt werden muss | `localStorage` (ein Merker, kein Token) | Eine Abmeldung ohne Verbindung zu Ende bringen | Beim nächsten Start |
| Geräte-Kennung für Benachrichtigungen | `localStorage` (`smoke-detector.device-id`) | Diese Installation bezeichnen | Bleibt, bis du die Browserdaten löschst |
| Wessen Benachrichtigungs-Erlaubnis dieser Browser hat | `localStorage` (eine Kontokennung) | Niemand erbt die Benachrichtigungen eines anderen | Beim Ausschalten der Benachrichtigungen, bei der Abmeldung, bei der Löschung |
| Push-Abonnement | Der Browser und sein Push-Dienst | Benachrichtigungen | Wenn du Benachrichtigungen ausschaltest oder dich abmeldest |
| Dateien der App (keine personenbezogenen Daten) | Service-Worker-Cache | Die App ohne Verbindung öffnen | Ersetzt durch die nächste Version |

Es gibt außer dem Sitzungs-Cookie keine Cookies, und die Web-App lädt nichts von fremden Servern (keine
Schriften, Skripte oder Bilder von anderswo).

Was auf dem Gerät bleiben kann: Einträge, die ohne Verbindung gemacht wurden, bleiben in diesem Browser, bis
sich dieses Konto hier wieder anmeldet, wenn die Sitzung von selbst endete oder das Konto auf einem anderen
Gerät gelöscht wurde; ein zweiter offener Tab eines gelöschten Kontos kann ein Logbuch zurücklassen. Das
Löschen der Browserdaten entfernt alles.

**iPhone- und Android-App** [[NOCH NICHT GEBAUT — zu ergänzen, wenn es die Apps gibt]]: Laut Entwurf liegen
die Anmelde-Tokens im Schlüsselbund (iOS) bzw. in verschlüsseltem Speicher (Android) und noch nicht
gesendete Einträge in einer lokalen Datenbank der App.

> Hinweis: Ob diese Speicherung als „unbedingt erforderlich" keine Einwilligung braucht (§ 165 Abs. 3 TKG
> 2021), bestätigt die Anwältin oder der Anwalt.

## 11. Wer deine Daten erhält

- **Unser Hosting-Anbieter** [[BESTÄTIGEN: IONOS, Deutschland]] betreibt für uns Server, Datenbank und
  Mailserver, als Auftragsverarbeiter mit einem Auftragsverarbeitungsvertrag (Art. 28 DSGVO) [[STAND DES
  VERTRAGS, LEG-02]].
- **Apple, Google und der Hersteller deines Browsers** als Push-Dienste für Benachrichtigungen (Abschnitt 6).
- **Dein Mail-Anbieter** erhält die Mails, die wir dir schicken (Abschnitt 7).
- **Deine Freunde** sehen, was Abschnitt 5 beschreibt.
- **Sonst niemand.** Wir verkaufen keine Daten. Es gibt keine Werbung, keine Analyse-Werkzeuge, keine
  Tracker von Dritten, keinen Zugriff auf deinen Standort und keinen Zugriff auf deine Kontakte.

**Wo:** Alles, was wir speichern, wird in der EU gespeichert, in Deutschland. Außerhalb unseres Speichers:
die Push-Dienste (Abschnitt 6) und die Mail auf dem Weg zu deinem Mail-Anbieter.

## 12. Deine Rechte und wie du sie nutzt

| Recht | Wie |
|---|---|
| Auskunft und Kopie (Art. 15 DSGVO), Datenübertragbarkeit (Art. 20 DSGVO) | In der Web-App: Mehr → Einstellungen → „Deine Daten" → „Meine Daten herunterladen". Du bekommst deine Daten als eine JSON-Datei. Nicht darin: Passwort- und Token-Hashes, Push-Tokens und die Zähler der Begrenzungen (Abschnitt 8), die Hashes mit Schlüssel sind und nicht unter deinem Konto gespeichert werden [[OWNER/ANWÄLTIN/ANWALT: offener Punkt P-21]]. Höchstens 5 Downloads pro Stunde |
| Berichtigung (Art. 16 DSGVO) | In den Einstellungen: Name, Avatar, Sprache, Zeitzone. Einträge: solange ihr Tag offen ist (48 Stunden). Die E-Mail-Adresse lässt sich in der App nicht ändern: schreib an [[KONTAKT]] |
| Löschung (Art. 17 DSGVO) | In der Web-App: Mehr → Einstellungen → „Konto löschen", mit deinem Passwort. Sofort und endgültig. Ein falsches Passwort zählt als fehlgeschlagene Anmeldung: Nach vielen falschen Passwörtern für deine Adresse von einigen verschiedenen Client-Adressen (auch von jemand anderem) sind Löschen und Anmelden bis zu einer Stunde gesperrt; dann schreib an [[KONTAKT]] oder versuch es später |
| Widerruf der Einwilligung (Art. 7 Abs. 3 DSGVO) | Ohne deine Einwilligung in die Verarbeitung der Rauchdaten kann die App nicht arbeiten; der Widerruf ist deshalb die Löschung deines Kontos (wie oben). Die Verarbeitung bis dahin bleibt rechtmäßig |
| Einschränkung (Art. 18 DSGVO), Widerspruch (Art. 21 DSGVO, gegen die Verarbeitung aufgrund unseres berechtigten Interesses, Abschnitt 8) | Schreib an [[KONTAKT]] |
| Beschwerde | Du kannst dich bei einer Datenschutzbehörde beschweren: [[ZUSTÄNDIGE AUFSICHTSBEHÖRDE, NAME UND ANSCHRIFT]] |

Wenn du dein Passwort nicht mehr weißt: Setz es zuerst über „Passwort vergessen" zurück und lösche dann das
Konto, oder schreib an [[KONTAKT]].

XP, Serien, Level und Ränge werden automatisch berechnet. [[ANWÄLTIN/ANWALT: bestätigen, dass das keine
automatisierte Entscheidung mit rechtlicher oder ähnlich erheblicher Wirkung nach Art. 22 DSGVO ist.]]

## 13. Nur für Erwachsene

Die App ist für Menschen ab 18. Bei der Registrierung bestätigst du, dass du mindestens 18 bist; weiter
prüfen wir das nicht. [[WAS GESCHIEHT, wenn wir erfahren, dass jemand unter 18 ist: entscheidet der Owner.]]

## 14. Keine medizinische Beratung

Die Gesundheits-Meilensteine sind allgemeine Informationen aus veröffentlichten Quellen
(Weltgesundheitsorganisation, US Centers for Disease Control and Prevention). Sie sagen nichts über deine
eigene Gesundheit. Die App ist kein Medizinprodukt und gibt keine medizinische Beratung, Diagnose oder
Therapie.

## 15. Änderungen dieser Erklärung

Jeder Einwilligungstext in der App hat eine Version. Bei der Registrierung schickt die App zu jeder
Einwilligung die Version des Textes, den sie dir gezeigt hat; unser Server nimmt nur die gültige Version an
und speichert sie mit dem Zeitpunkt. Wenn wir diese Erklärung ändern, ändern wir oben Datum und Version.
[[NICHT ENTSCHIEDEN: wie bestehende Nutzerinnen und Nutzer informiert und, wo nötig, erneut gefragt werden,
wenn sich ein Text ändert (SRS OQ-13).]]

## 16. Kontakt

[[NAME DES VERANTWORTLICHEN]], [[E-MAIL-ADRESSE FÜR DATENSCHUTZANFRAGEN]]

---

## Offene Punkte für Owner und Anwältin/Anwalt

*Nicht Teil der Erklärung. Jeder Punkt sagt, was fehlt oder wo das System womöglich nicht hält, was eine
Datenschutzerklärung versprechen sollte, mit dem Abschnitt des Entwurfs, aus dem er stammt.*

### Auszufüllende Platzhalter

- Verantwortlicher: Name, Postanschrift, E-Mail für Datenschutzanfragen; ob eine/ein Datenschutzbeauftragte/r nötig ist (Art. 37).
- Version und Datum der Erklärung; die Einwilligungsversion, zu der sie gehört (heute `draft-2`, `web/src/app/consents.ts`).
- Hosting-Anbieter und Mailserver: Namen bestätigen (SRS §2.3 und HLD §2 nennen IONOS und „IONOS SMTP").
- Stand des Auftragsverarbeitungsvertrags mit dem Hosting-Anbieter (SRS LEG-02).
- Die zuständige Aufsichtsbehörde.
- Der Kontakt für die Berichtigung der E-Mail-Adresse, Einschränkung und Widerspruch.
- Was mit dem Konto einer Person unter 18 geschieht.
- Aufbewahrung der Server-Protokolle, beendeter Sitzungen und benutzter Links (genaue Fristen) und der Sicherungen.
- Rechtsgrundlage für Benachrichtigungen und für die Speicherung auf dem Gerät (Art. 6 Abs. 1 lit. a oder b; § 165 Abs. 3 TKG 2021).
- Übermittlung an Push-Dienste außerhalb der EU: Rechtsgrundlage (Art. 44 ff.) und wie sie beschrieben wird.
- iPhone- und Android-App sind nicht gebaut: Abschnitt 10 sagt nur, was der Entwurf plant (Tabelle in HLD §6).

### Wo das System womöglich nicht hält, was eine Erklärung versprechen sollte

- **P-1. „Sofort gelöscht, nichts bleibt" gegenüber Sicherungen.** HLD §4.5 löscht alles in einer Transaktion,
  HLD §7 sagt „immediate hard delete". AD-2 (HLD §1) sagt aber, die Datenbank werde vom Hosting „managed and
  backed up". Kein Dokument sagt, wie lange Sicherungen aufbewahrt werden oder wie ein gelöschtes Konto darin
  behandelt wird. Die Erklärung kann nicht versprechen, dass nichts bleibt, solange das nicht bekannt ist.
- **P-2. Server-Protokolle.** Das Anwendungsprotokoll hat noch keine Rotation („not built yet", HLD §7), also
  keine Frist. Das Zugriffsprotokoll des Webservers gehört dem Hosting; Inhalt und Frist stehen in keinem
  Dokument. Es kann den Einmal-Code eines Mail-Links enthalten (HLD §4.5 „Mail", §6.2 „Mail links") und jede
  IP-Adresse. Das Anwendungsprotokoll ist so entworfen, dass es keinen Nutzer, keine Adresse und keinen Link
  nennt (das gilt für die Zeilen der Cron-Schritte und der Sender, HLD §4.5 „Mail", §4.6, §4.15), aber es gibt
  keine schriftliche Regel, die jede Protokollzeile erfasst; siehe auch P-22.
- **P-3. Was Freunde herausfinden können.** Der Einwilligungstext (`draft-2`) sagt, Freunde sehen „nie einzelne
  Einträge, Anzahlen". Für Anzahlen stimmt das, aber HLD §4.9 „Known limits" sagt, dass eine Liga, täglich
  angesehen, für jeden Tag verrät, ob eingecheckt wurde und ob er **rauchfrei** war (eine Anzahl von null);
  HLD §4.8 zeigt dem Gegenüber eine Stufe je endgültigem Tag; HLD §4.8 und §4.9 „Known limits" sagen, dass
  endgültige Prozentwerte den Normalwert eingrenzen und dass jemand, der wochenlang erfundene Werte einträgt,
  die Wochenreduktion einer Freundin oder eines Freundes auf etwa eine Rauchpause genau eingrenzen kann;
  HLD §4.11 sagt, dass ein neuer Meilenstein ungefähr verrät, wann jemand aufgehört hat. Abschnitt 5 dieses
  Entwurfs sagt das offen. Zu prüfen ist, ob der Einwilligungstext es auch sagen muss.
- **P-4. Einwilligungsnachweise werden mit dem Konto gelöscht.** HLD §4.5 löscht alle Zeilen, auch
  `consents`. Nach einer Löschung belegt nichts mehr die Einwilligung, auf der die Verarbeitung beruhte. Zu
  entscheiden: ob ein minimaler Nachweis bleiben muss (und auf welcher Grundlage) oder ob die Löschung richtig ist.
- **P-5. Widerruf = Löschung (LEG-03).** Der Widerruf der Art.-9-Einwilligung löscht das ganze Konto, auch die
  Daten, die diese Einwilligung nicht brauchen. Der Widerruf braucht zudem das Passwort, und nach SRS OQ-15 /
  HLD §4.5 können wenige Client-Adressen die Passwortprüfung (Anmeldung und Löschung) einer Adresse eine
  Stunde lang sperren. Zu prüfen gegen Art. 7 Abs. 3 („so einfach wie die Erteilung").
- **P-6. Push-Dienste.** NFR-08 sagt, Push-Anbieter erhalten „only device tokens and non-health text". Tatsächlich
  erhalten sie auch den Anzeigenamen einer Freundin oder eines Freundes im Text und interne Kennungen (HLD §4.15
  „Payloads"), und die Art der Benachrichtigung („Serie in Gefahr", „Check-in-Erinnerung") zeigt, dass die
  Person eine App zum Weniger-Rauchen nutzt. Ob das Gesundheitsdaten im Sinn von Art. 9 sind, und die
  Übermittlung an die US-Unternehmen hinter APNs, FCM und den Push-Diensten der Browser, braucht eine
  Entscheidung. Web-Push-Inhalte sind verschlüsselt (HLD §4.15 „The senders"); APNs- und FCM-Inhalte nicht.
- **P-7. Geräteeinträge, die eine Sitzung überdauern.** HLD §6.2 „Notifications in this browser", „Known
  limits": Endet eine Sitzung von selbst (Ablauf, Passwort in einem anderen Tab zurückgesetzt), bleibt das
  Gerät auf dem Server angemeldet, bis ein Push daran scheitert, und der Browser kann bis zum nächsten Start
  noch Benachrichtigungen dieses Kontos zeigen.
- **P-8. Daten, die auf dem Gerät bleiben.** HLD §6.2 „Starting without a connection" und „Deleting the
  account", „Known limits": Offline-Einträge eines gelöschten Kontos können für immer in einem Browser bleiben;
  ein anderer Tab kann nach der Löschung ein Logbuch zurücklassen; die Geräte-Kennung wird nie entfernt. Außerdem:
  Wer den Browser ohne Verbindung öffnet, kann dem zuletzt angemeldeten Konto einen Eintrag hinzufügen
  (HLD §6.2 „Starting without a connection").
- **P-9. Berichtigung endgültiger Tage.** Ein Tag ist 48 Stunden nach seinem Ende endgültig und lässt sich nie
  mehr ändern (SRS FR-LOG-03, NFR-04). Die E-Mail-Adresse lässt sich in der App nicht ändern (HLD §6.2
  Einstellungen). Der Normalwert lässt sich einmal setzen (HLD §4.5). Zu prüfen, wie Anfragen nach Art. 16
  behandelt werden.
- **P-10. Speicherung ohne Ende, solange das Konto besteht.** Einträge werden unbegrenzt aufbewahrt (HLD §7);
  Feed-Einträge und Anstupser werden „kept for good" (HLD §4.12, §4.14); abgelehnte und verfallene Duelle
  bleiben (HLD §4.8); `league_overtakes`-Zeilen vergangener Wochen bleiben (HLD §4.15 „Part 3c"). Zu
  entscheiden, ob das nötig ist (Art. 5 Abs. 1 lit. e) oder ob Löschfristen nötig sind. Das geplante
  Zusammenfassen von Einträgen über 12 Monate (HLD §11) ist nicht gebaut.
- **P-11. Ein inaktives Konto** wird nie automatisch gelöscht. Kein Dokument hat dafür eine Regel.
- **P-12. Begrenzungsdaten von Menschen ohne Konto.** Mit einem Schlüssel gebildete Hashes ihrer E-Mail- und
  IP-Adresse werden 2 Tage gespeichert (HLD §4.3 `rate_limits`, §4.5). Die Erklärung sollte also auch Menschen
  erreichen, die sich nie registriert haben (sie sehen die Registrierungs- und Anmeldeseiten).
- **P-13. Mail „Du hast schon ein Konto".** Wer deine Adresse bei der Registrierung eingibt, löst eine Mail an
  dich aus (HLD §4.5 Schritt 3); bis zu 10 pro Stunde und Adresse (NFR-05). Erwähnt; zu prüfen.
- **P-14. Zeitzone.** NFR-07 sagt „no location". Die Zeitzone (bei der Registrierung vom Browser geschickt,
  HLD §6.2 Registrierung) ist ein grober Hinweis darauf, wo jemand lebt. Die Erklärung nennt sie; zu prüfen,
  ob sie als Standortdatum zu bezeichnen ist.
- **P-15. Altersprüfung** ist nur eine Selbstauskunft (SRS FR-ACC-02).
- **P-16. Einwilligungsversionen nach einer Änderung** (SRS OQ-13): nicht entschieden, wie bestehende Nutzer
  erneut einwilligen.
- **P-17. Der Export listet nicht zugestellte Anstupser** beim Empfänger (HLD §4.14 „Known limits") — für
  Art. 15 in Ordnung, nur vermerkt.
- **P-18. Die Kennung eines gelöschten Nutzers** wird aus den Daten anderer entfernt (HLD §4.8, §4.12, §4.15),
  aber die gespeicherte Teilnehmerzahl einer Liga kann ihn mitzählen (HLD §4.9 „Known limits"). Vermutlich kein
  personenbezogenes Datum; zu bestätigen.
- **P-19. Push-Zugangsdaten und das APNs-Provider-Token** liegen auf dem Server (HLD §4.15); keine
  personenbezogenen Daten der Nutzer, der Vollständigkeit halber erwähnt.
- **P-20. Firebase-Projekt:** FCM braucht ein Google-Firebase-Projekt (HLD §4.15 `push.fcm`). Zu prüfen, ob
  Google dabei Auftragsverarbeiter ist und ob ein weiterer Vertrag nötig ist.
- **P-21. Die Zähler der Begrenzungen sind nicht im Export.** `rate_limits` ist in
  `backend/src/Infrastructure/Privacy/UserDataTables.php` nicht registriert, und HLD §4.5 nennt es im Export
  nirgends. Die Schlüssel sind Hashes mit Schlüssel (HMAC) der E-Mail-Adresse, der Nutzerkennung oder der
  Client-Adresse (HLD §4.3), 2 Tage gespeichert, und HLD §4.3 behandelt einen Schlüssel schon „as personal
  data". Zu entscheiden: ob Art. 15 sie erfasst und ob der Export (oder die Erklärung) mehr sagen muss. Der
  Entwurf sagt jetzt, dass sie nicht im Export sind.
- **P-22. Fehlermeldungen im Anwendungsprotokoll.** `backend/src/Http/Error/ErrorHandler.php` protokolliert bei
  jedem 5xx `exception::class: getMessage()` der Ausnahme und jeder vorangehenden, ungekürzt, mit Methode und
  Pfad (ohne Query-String, ohne Aufrufargumente). Die Meldung einer Datenbank-Ausnahme kann einen Wert der
  Anfrage zitieren (z. B. einen doppelten Schlüssel). „Das Protokoll nennt niemanden" lässt sich also nicht
  versprechen; der Entwurf sagt „so gebaut" und nennt die Ausnahme. Zu entscheiden: Meldungen schwärzen, oder es
  sagen und eine Frist setzen (P-2).
- **P-23. Das Löschen der Zähler nach einer Kontolöschung ist „so gut es geht".**
  `backend/src/Application/Privacy/DeleteAccount.php` löscht die Zähler der E-Mail-Adresse und der
  Nutzerkennung nach dem Commit, jeden Schritt für sich; ein Fehler wird dem Nutzer nicht gemeldet, und die
  Bereinigung nach 2 Tagen entfernt den Rest. Zähler einer Client-Adresse allein bleiben. Der Entwurf sagt das in
  Abschnitt 8.
